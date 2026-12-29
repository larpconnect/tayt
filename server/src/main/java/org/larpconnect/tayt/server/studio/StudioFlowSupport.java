package org.larpconnect.tayt.server.studio;

import static com.google.common.collect.ImmutableList.toImmutableList;

import com.google.errorprone.annotations.Immutable;
import java.time.Instant;
import java.util.Optional;
import java.util.function.Function;
import org.larpconnect.tayt.api.auth.StudioRegistrationMode;
import org.larpconnect.tayt.api.studio.CreateStudioResult;
import org.larpconnect.tayt.api.studio.GetStudioResult;
import org.larpconnect.tayt.api.studio.ListStudiosResponse;
import org.larpconnect.tayt.api.studio.ListStudiosResult;
import org.larpconnect.tayt.api.studio.StudioResourceTarget;
import org.larpconnect.tayt.api.studio.StudioResponse;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.studio.CreateStudioCommand;
import org.larpconnect.tayt.database.studio.CreateStudioOutcome;
import org.larpconnect.tayt.database.studio.StudioPageResult;
import org.larpconnect.tayt.database.studio.StudioRecord;
import org.larpconnect.tayt.server.config.StudioRegistrationSettings;

/**
 * Pure logic operations supporting {@link DefaultStudioService} command building, target routing,
 * outcome translation, and DTO projection without I/O.
 */
final class StudioFlowSupport {
  private static final String AUTH_REQUIRED_DETAIL = "Authentication is required";
  private static final String OWNER_EMAIL_FORBIDDEN_DETAIL =
      "Only Instance Admins may assign an initial ownerEmail";
  private static final String ONBOARDING_REQUIRED_DETAIL =
      "Complete User onboarding before creating a Studio";
  private static final String REGISTRATION_RESTRICTED_DETAIL =
      "Studio creation is restricted to Instance Admins";
  private static final String OWNER_EMAIL_NOT_FOUND_DETAIL =
      "No verified User account matches the requested ownerEmail";
  private static final String ALIAS_ALREADY_EXISTS_DETAIL =
      "A Studio with that alias already exists";
  private static final String INVALID_PAGE_TOKEN_DETAIL = "Invalid pageToken";
  private static final String STUDIO_NOT_FOUND_DETAIL = "Studio not found";

  private StudioFlowSupport() {}

  /** Mapped {@link CreateStudioResult} paired with a structured, PII-free audit log message. */
  @Immutable
  record MappedCreateOutcome(CreateStudioResult result, boolean succeeded, String logMessage) {}

  /** Builds a validated {@code :database} {@link CreateStudioCommand} with policy settings. */
  static CreateStudioCommand toDatabaseCreateCommand(
      UserId actorUserId,
      StudioId studioId,
      PublicStudioId publicStudioId,
      String displayName,
      StudioAlias alias,
      Optional<String> description,
      Optional<String> ownerEmail,
      StudioRegistrationSettings settings,
      Instant now) {
    return new CreateStudioCommand(
        actorUserId,
        studioId,
        publicStudioId,
        displayName,
        alias,
        description,
        ownerEmail,
        settings.allowSelfServe(),
        settings.maxOwnedStudiosPerUser(),
        now);
  }

  /** Exhaustively maps a {@code :database} {@link CreateStudioOutcome} to an API result and log. */
  static MappedCreateOutcome mapCreateOutcome(
      CreateStudioOutcome outcome,
      PublicUserId actorPublicId,
      boolean delegated,
      StudioRegistrationMode mode) {
    return switch (outcome) {
      case CreateStudioOutcome.Created(var studio) ->
          new MappedCreateOutcome(
              new CreateStudioResult.Created(toStudioResponse(studio)),
              true,
              formatCreateSuccessLog(actorPublicId, studio.publicId(), delegated, mode));
      case CreateStudioOutcome.ActorNotFound ignored ->
          new MappedCreateOutcome(
              new CreateStudioResult.Unauthorized(AUTH_REQUIRED_DETAIL, true),
              false,
              "event=studio.create.unauthorized reason=missing_account");
      case CreateStudioOutcome.OwnerEmailForbidden ignored ->
          new MappedCreateOutcome(
              new CreateStudioResult.Forbidden(OWNER_EMAIL_FORBIDDEN_DETAIL),
              false,
              "event=studio.create.forbidden reason=owner_email_forbidden");
      case CreateStudioOutcome.OnboardingRequired ignored ->
          new MappedCreateOutcome(
              new CreateStudioResult.Forbidden(ONBOARDING_REQUIRED_DETAIL),
              false,
              "event=studio.create.forbidden reason=onboarding_required");
      case CreateStudioOutcome.RegistrationRestricted ignored ->
          new MappedCreateOutcome(
              new CreateStudioResult.Forbidden(REGISTRATION_RESTRICTED_DETAIL),
              false,
              "event=studio.create.forbidden reason=registration_restricted");
      case CreateStudioOutcome.OwnerEmailNotFound ignored ->
          new MappedCreateOutcome(
              new CreateStudioResult.NotFound(OWNER_EMAIL_NOT_FOUND_DETAIL),
              false,
              "event=studio.create.not_found reason=owner_email_not_found");
      case CreateStudioOutcome.QuotaExceeded(var owned, var max) ->
          new MappedCreateOutcome(
              new CreateStudioResult.Conflict(
                  "Studio ownership limit reached (" + owned + " of " + max + ")"),
              false,
              "event=studio.create.conflict reason=quota_exceeded owned=" + owned + " max=" + max);
      case CreateStudioOutcome.AliasAlreadyExists ignored ->
          new MappedCreateOutcome(
              new CreateStudioResult.Conflict(ALIAS_ALREADY_EXISTS_DETAIL),
              false,
              "event=studio.create.conflict reason=alias_already_exists");
    };
  }

  private static String formatCreateSuccessLog(
      PublicUserId actorPublicId,
      PublicStudioId studioPublicId,
      boolean delegated,
      StudioRegistrationMode mode) {
    return "event=studio.create.succeeded actor_public_id="
        + actorPublicId.value()
        + " studio_public_id="
        + studioPublicId.value()
        + " delegated="
        + delegated
        + " mode="
        + mode;
  }

  /** Maps a {@code :database} {@link StudioPageResult} to an API {@link ListStudiosResult}. */
  static ListStudiosResult toListStudiosResult(StudioPageResult pageResult) {
    return switch (pageResult) {
      case StudioPageResult.Page(var studios, var nextPageToken) -> {
        var responses =
            studios.stream().map(StudioFlowSupport::toStudioResponse).collect(toImmutableList());
        yield new ListStudiosResult.Success(
            new ListStudiosResponse(responses, nextPageToken.orElse("")));
      }
      case StudioPageResult.InvalidPageToken ignored ->
          new ListStudiosResult.BadRequest(INVALID_PAGE_TOKEN_DETAIL);
    };
  }

  /** Routes a {@link StudioResourceTarget} to either a UUIDv4 or alias lookup continuation. */
  static <R> R routeStudioTarget(
      StudioResourceTarget target,
      Function<PublicStudioId, R> onPublicId,
      Function<StudioAlias, R> onAlias) {
    return switch (target) {
      case StudioResourceTarget.ByPublicId(var publicStudioId) -> onPublicId.apply(publicStudioId);
      case StudioResourceTarget.ByAlias(var alias) -> onAlias.apply(alias);
    };
  }

  /** Maps an optional {@link StudioRecord} to a {@link GetStudioResult}. */
  static GetStudioResult toGetStudioResult(Optional<StudioRecord> found) {
    return found
        .<GetStudioResult>map(record -> new GetStudioResult.Found(toStudioResponse(record)))
        .orElseGet(() -> new GetStudioResult.NotFound(STUDIO_NOT_FOUND_DETAIL));
  }

  /** Projects a persisted {@link StudioRecord} into a canonical AIP-122 {@link StudioResponse}. */
  static StudioResponse toStudioResponse(StudioRecord record) {
    return new StudioResponse(
        StudioResponse.canonicalName(record.publicId()),
        record.alias(),
        record.displayName(),
        record.description().orElse(null),
        record.viewerIsStudioAdmin(),
        record.createTime(),
        record.updateTime());
  }
}
