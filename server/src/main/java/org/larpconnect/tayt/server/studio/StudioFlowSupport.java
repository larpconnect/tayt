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
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioId;
import org.larpconnect.tayt.common.id.StudioInviteId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.studio.CreateStudioCommand;
import org.larpconnect.tayt.database.studio.CreateStudioOutcome;
import org.larpconnect.tayt.database.studio.StudioCreationMode;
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
  private static final String REGISTRATION_INVITE_REQUIRED_DETAIL =
      "Studio creation currently requires an invitation.";
  private static final String APPROVAL_REQUIRED_DETAIL =
      "Direct Studio creation is disabled; submit a Studio approval request instead.";
  private static final String OWNER_EMAIL_NOT_FOUND_DETAIL =
      "No verified User account matches the requested ownerEmail";
  private static final String ALIAS_ALREADY_EXISTS_DETAIL =
      "A Studio with that alias already exists";
  private static final String INVITE_NOT_FOUND_DETAIL = "Studio invite was not found.";
  private static final String INVITE_ALREADY_REDEEMED_DETAIL =
      "This Studio invite has already been redeemed.";
  private static final String INVITE_REVOKED_DETAIL = "This Studio invite has been revoked.";
  private static final String INVITE_EXPIRED_DETAIL = "This Studio invite has expired.";
  private static final String INVITE_EMAIL_MISMATCH_DETAIL =
      "This Studio invite is restricted to a different verified email address.";
  private static final String INVALID_PAGE_TOKEN_DETAIL = "Invalid pageToken";
  private static final String STUDIO_NOT_FOUND_DETAIL = "Studio not found";

  private StudioFlowSupport() {}

  /** Mapped {@link CreateStudioResult} paired with a structured, PII-free audit log message. */
  @Immutable
  record MappedCreateOutcome(CreateStudioResult result, boolean succeeded, String logMessage) {}

  /** Converts an API {@link StudioRegistrationMode} to a database {@link StudioCreationMode}. */
  static StudioCreationMode toDatabaseCreationMode(StudioRegistrationMode mode) {
    return switch (mode) {
      case ADMIN_ONLY -> StudioCreationMode.ADMIN_ONLY;
      case INVITE_ONLY -> StudioCreationMode.INVITE_ONLY;
      case ADMIN_APPROVAL -> StudioCreationMode.ADMIN_APPROVAL;
      case SELF_SERVE -> StudioCreationMode.SELF_SERVE;
    };
  }

  /** Builds a validated {@code :database} {@link CreateStudioCommand} with policy settings. */
  static CreateStudioCommand toDatabaseCreateCommand(
      UserId actorUserId,
      StudioId studioId,
      PublicStudioId publicStudioId,
      String displayName,
      StudioAlias alias,
      Optional<String> description,
      Optional<String> ownerEmail,
      Optional<String> inviteToken,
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
        inviteToken.map(TokenDigests::sha256Base64Url),
        toDatabaseCreationMode(settings.mode()),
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
      case CreateStudioOutcome.Created(var studio, var redeemedInviteId) ->
          new MappedCreateOutcome(
              new CreateStudioResult.Created(toStudioResponse(studio)),
              true,
              formatCreateSuccessLog(
                  actorPublicId, studio.publicId(), delegated, redeemedInviteId, mode));
      case CreateStudioOutcome.ActorNotFound ignored ->
          new MappedCreateOutcome(
              new CreateStudioResult.Unauthorized(AUTH_REQUIRED_DETAIL, true),
              false,
              "event=studio.create.unauthorized reason=missing_account");
      case CreateStudioOutcome.AliasAlreadyExists ignored ->
          new MappedCreateOutcome(
              new CreateStudioResult.Conflict(ALIAS_ALREADY_EXISTS_DETAIL),
              false,
              "event=studio.create.conflict reason=alias_already_exists");
      case CreateStudioOutcome.PolicyRejection rejection -> mapPolicyRejection(rejection, mode);
      case CreateStudioOutcome.InviteRejection rejection ->
          mapInviteRejection(rejection, actorPublicId);
    };
  }

  private static MappedCreateOutcome mapPolicyRejection(
      CreateStudioOutcome.PolicyRejection rejection, StudioRegistrationMode mode) {
    return switch (rejection) {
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
              new CreateStudioResult.Forbidden(registrationRestrictedDetail(mode)),
              false,
              "event=studio.create.forbidden reason=registration_restricted");
      case CreateStudioOutcome.ApprovalRequired ignored ->
          new MappedCreateOutcome(
              new CreateStudioResult.Forbidden(APPROVAL_REQUIRED_DETAIL),
              false,
              "event=studio.create.forbidden reason=approval_required");
      case CreateStudioOutcome.QuotaExceeded(var owned, var max) ->
          new MappedCreateOutcome(
              new CreateStudioResult.Conflict(
                  "Studio ownership limit reached (" + owned + " of " + max + ")"),
              false,
              "event=studio.create.conflict reason=quota_exceeded owned=" + owned + " max=" + max);
      case CreateStudioOutcome.OwnerEmailNotFound ignored ->
          new MappedCreateOutcome(
              new CreateStudioResult.NotFound(OWNER_EMAIL_NOT_FOUND_DETAIL),
              false,
              "event=studio.create.not_found reason=owner_email_not_found");
    };
  }

  private static MappedCreateOutcome mapInviteRejection(
      CreateStudioOutcome.InviteRejection rejection, PublicUserId actorPublicId) {
    var actorField = " actor_public_id=" + actorPublicId.value();
    return switch (rejection) {
      case CreateStudioOutcome.InviteNotFound ignored ->
          new MappedCreateOutcome(
              new CreateStudioResult.NotFound(INVITE_NOT_FOUND_DETAIL),
              false,
              "event=studio.create.not_found reason=invite_not_found" + actorField);
      case CreateStudioOutcome.InviteAlreadyRedeemed ignored ->
          new MappedCreateOutcome(
              new CreateStudioResult.Conflict(INVITE_ALREADY_REDEEMED_DETAIL),
              false,
              "event=studio.create.conflict reason=invite_already_redeemed" + actorField);
      case CreateStudioOutcome.InviteRevoked ignored ->
          new MappedCreateOutcome(
              new CreateStudioResult.Conflict(INVITE_REVOKED_DETAIL),
              false,
              "event=studio.create.conflict reason=invite_revoked" + actorField);
      case CreateStudioOutcome.InviteExpired ignored ->
          new MappedCreateOutcome(
              new CreateStudioResult.Conflict(INVITE_EXPIRED_DETAIL),
              false,
              "event=studio.create.conflict reason=invite_expired" + actorField);
      case CreateStudioOutcome.InviteEmailMismatch ignored ->
          new MappedCreateOutcome(
              new CreateStudioResult.Forbidden(INVITE_EMAIL_MISMATCH_DETAIL),
              false,
              "event=studio.create.forbidden reason=invite_email_mismatch" + actorField);
    };
  }

  private static String registrationRestrictedDetail(StudioRegistrationMode mode) {
    return mode == StudioRegistrationMode.INVITE_ONLY
        ? REGISTRATION_INVITE_REQUIRED_DETAIL
        : REGISTRATION_RESTRICTED_DETAIL;
  }

  private static String formatCreateSuccessLog(
      PublicUserId actorPublicId,
      PublicStudioId studioPublicId,
      boolean delegated,
      Optional<StudioInviteId> redeemedInviteId,
      StudioRegistrationMode mode) {
    var base =
        "event=studio.create.succeeded actor_public_id="
            + actorPublicId.value()
            + " studio_public_id="
            + studioPublicId.value()
            + " delegated="
            + delegated
            + " mode="
            + mode;
    return redeemedInviteId
        .map(inviteId -> base + " redeemed_invite_id=" + inviteId.value())
        .orElse(base);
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
