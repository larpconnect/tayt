package org.larpconnect.tayt.server.studio;

import static com.google.common.collect.ImmutableList.toImmutableList;

import com.google.errorprone.annotations.Immutable;
import com.google.errorprone.annotations.ImmutableTypeParameter;
import java.time.Instant;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.larpconnect.tayt.api.studio.CreateStudioInviteResponse;
import org.larpconnect.tayt.api.studio.CreateStudioInviteResult;
import org.larpconnect.tayt.api.studio.InspectStudioInviteResponse;
import org.larpconnect.tayt.api.studio.InspectStudioInviteResult;
import org.larpconnect.tayt.api.studio.ListStudioInvitesResponse;
import org.larpconnect.tayt.api.studio.ListStudioInvitesResult;
import org.larpconnect.tayt.api.studio.RevokeStudioInviteResult;
import org.larpconnect.tayt.api.studio.StudioInviteInspectionStatus;
import org.larpconnect.tayt.api.studio.StudioInviteResponse;
import org.larpconnect.tayt.api.studio.StudioInviteState;
import org.larpconnect.tayt.api.studio.StudioResponse;
import org.larpconnect.tayt.api.studio.StudioValidationSupport;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.StudioInviteId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.studio.CreateStudioInviteCommand;
import org.larpconnect.tayt.database.studio.CreateStudioInviteOutcome;
import org.larpconnect.tayt.database.studio.InspectStudioInviteOutcome;
import org.larpconnect.tayt.database.studio.RevokeStudioInviteOutcome;
import org.larpconnect.tayt.database.studio.StudioInvitePageResult;
import org.larpconnect.tayt.database.studio.StudioInviteRecord;
import org.larpconnect.tayt.server.config.StudioRegistrationSettings;

/**
 * Pure logic operations supporting {@link DefaultStudioInviteService} command building, candidate
 * token pre-validation, outcome mapping, DTO projection, and non-PII structured audit log routing
 * without I/O.
 */
final class StudioInviteFlowSupport {
  private static final String INSTANCE_ADMIN_REQUIRED_DETAIL =
      "Only Instance Admins may manage Studio invites";
  private static final String INVALID_PAGE_TOKEN_DETAIL = "Invalid pageToken";
  private static final String INVITE_NOT_FOUND_DETAIL = "Studio invite was not found.";
  private static final String INVITE_ALREADY_REDEEMED_REVOKE_DETAIL =
      "Studio invite has already been redeemed and cannot be revoked.";

  private StudioInviteFlowSupport() {}

  /** Mapped invite API result paired with an optional secret-free, PII-free audit log message. */
  @Immutable
  record MappedInviteOutcome<@ImmutableTypeParameter R>(
      R result, boolean succeeded, Optional<String> logMessage) {}

  /**
   * Builds a {@code :database} {@link CreateStudioInviteCommand} carrying only the SHA-256
   * Base64URL digest of {@code rawInviteToken} and an expiration timestamp from {@code settings}.
   */
  static CreateStudioInviteCommand toDatabaseCreateCommand(
      UserId actorUserId,
      StudioInviteId inviteId,
      String rawInviteToken,
      Optional<String> restrictedEmail,
      Optional<String> label,
      StudioRegistrationSettings settings,
      Instant now) {
    var tokenHashBase64Url = TokenDigests.sha256Base64Url(rawInviteToken);
    var expireTime = now.plus(settings.inviteTtl());
    return new CreateStudioInviteCommand(
        inviteId, tokenHashBase64Url, actorUserId, restrictedEmail, label, now, expireTime);
  }

  /** Exhaustively maps a {@link CreateStudioInviteOutcome} to an API result and safe audit log. */
  static MappedInviteOutcome<CreateStudioInviteResult> mapCreateOutcome(
      CreateStudioInviteOutcome outcome, String rawInviteToken, PublicUserId actorPublicId) {
    return switch (outcome) {
      case CreateStudioInviteOutcome.Created(var invite) ->
          new MappedInviteOutcome<>(
              new CreateStudioInviteResult.Created(
                  new CreateStudioInviteResponse(toStudioInviteResponse(invite), rawInviteToken)),
              true,
              Optional.of(
                  "event=studio.invite.create.succeeded actor_public_id="
                      + actorPublicId.value()
                      + " invite_id="
                      + invite.id().value()
                      + " email_restricted="
                      + invite.restrictedEmail().isPresent()));
      case CreateStudioInviteOutcome.Forbidden ignored ->
          new MappedInviteOutcome<>(
              new CreateStudioInviteResult.Forbidden(INSTANCE_ADMIN_REQUIRED_DETAIL),
              false,
              Optional.of(
                  "event=studio.invite.create.forbidden actor_public_id="
                      + actorPublicId.value()
                      + " reason=instance_admin_required"));
    };
  }

  /** Exhaustively maps a {@link StudioInvitePageResult} to an API result and optional audit log. */
  static MappedInviteOutcome<ListStudioInvitesResult> mapListOutcome(
      StudioInvitePageResult pageResult, PublicUserId actorPublicId) {
    return switch (pageResult) {
      case StudioInvitePageResult.Page(var invites, var nextPageToken) -> {
        var responses =
            invites.stream()
                .map(StudioInviteFlowSupport::toStudioInviteResponse)
                .collect(toImmutableList());
        yield new MappedInviteOutcome<>(
            new ListStudioInvitesResult.Success(
                new ListStudioInvitesResponse(responses, nextPageToken.orElse(""))),
            true,
            Optional.empty());
      }
      case StudioInvitePageResult.InvalidPageToken ignored ->
          new MappedInviteOutcome<>(
              new ListStudioInvitesResult.BadRequest(INVALID_PAGE_TOKEN_DETAIL),
              false,
              Optional.empty());
      case StudioInvitePageResult.Forbidden ignored ->
          new MappedInviteOutcome<>(
              new ListStudioInvitesResult.Forbidden(INSTANCE_ADMIN_REQUIRED_DETAIL),
              false,
              Optional.of(
                  "event=studio.invite.list.forbidden actor_public_id="
                      + actorPublicId.value()
                      + " reason=instance_admin_required"));
    };
  }

  /** Exhaustively maps a {@link RevokeStudioInviteOutcome} to an API result and safe audit log. */
  static MappedInviteOutcome<RevokeStudioInviteResult> mapRevokeOutcome(
      RevokeStudioInviteOutcome outcome, PublicUserId actorPublicId, StudioInviteId inviteId) {
    return switch (outcome) {
      case RevokeStudioInviteOutcome.Revoked(var invite) ->
          new MappedInviteOutcome<>(
              new RevokeStudioInviteResult.Revoked(toStudioInviteResponse(invite)),
              true,
              Optional.of(
                  "event=studio.invite.revoke.succeeded actor_public_id="
                      + actorPublicId.value()
                      + " invite_id="
                      + invite.id().value()));
      case RevokeStudioInviteOutcome.Forbidden ignored ->
          new MappedInviteOutcome<>(
              new RevokeStudioInviteResult.Forbidden(INSTANCE_ADMIN_REQUIRED_DETAIL),
              false,
              Optional.of(
                  "event=studio.invite.revoke.forbidden actor_public_id="
                      + actorPublicId.value()
                      + " invite_id="
                      + inviteId.value()
                      + " reason=instance_admin_required"));
      case RevokeStudioInviteOutcome.NotFound ignored ->
          new MappedInviteOutcome<>(
              new RevokeStudioInviteResult.NotFound(INVITE_NOT_FOUND_DETAIL),
              false,
              Optional.of(
                  "event=studio.invite.revoke.not_found actor_public_id="
                      + actorPublicId.value()
                      + " invite_id="
                      + inviteId.value()));
      case RevokeStudioInviteOutcome.AlreadyRedeemed ignored ->
          new MappedInviteOutcome<>(
              new RevokeStudioInviteResult.Conflict(INVITE_ALREADY_REDEEMED_REVOKE_DETAIL),
              false,
              Optional.of(
                  "event=studio.invite.revoke.conflict actor_public_id="
                      + actorPublicId.value()
                      + " invite_id="
                      + inviteId.value()
                      + " reason=already_redeemed"));
    };
  }

  /**
   * Routes a candidate invite token to either its canonical SHA-256 Base64URL digest lookup or an
   * immediate {@code INVALID_TOKEN} continuation without touching the database or bulkhead.
   */
  static <R> R routeInspectToken(
      String candidateToken, Function<String, R> onValidTokenHash, Supplier<R> onInvalidToken) {
    if (StudioValidationSupport.isCanonicalRawInviteToken(candidateToken)) {
      return onValidTokenHash.apply(TokenDigests.sha256Base64Url(candidateToken));
    }
    return onInvalidToken.get();
  }

  /**
   * Returns the non-PII {@code INVALID_TOKEN} inspection outcome paired with a secret-free warning
   * log message.
   */
  static MappedInviteOutcome<InspectStudioInviteResult> invalidTokenInspectOutcome(
      PublicUserId actorPublicId) {
    return new MappedInviteOutcome<>(
        new InspectStudioInviteResult.Inspected(
            new InspectStudioInviteResponse(StudioInviteInspectionStatus.INVALID_TOKEN, null)),
        false,
        Optional.of(
            "event=studio.invite.inspect.rejected reason=invalid_token actor_public_id="
                + actorPublicId.value()));
  }

  /**
   * Exhaustively maps an {@link InspectStudioInviteOutcome} to a non-PII API inspection result and
   * optional secret-free warning log for {@code INVALID_TOKEN} and {@code EMAIL_MISMATCH}.
   */
  static MappedInviteOutcome<InspectStudioInviteResult> mapInspectOutcome(
      InspectStudioInviteOutcome outcome, PublicUserId actorPublicId) {
    return switch (outcome) {
      case InspectStudioInviteOutcome.Usable(var expireTime) ->
          new MappedInviteOutcome<>(
              new InspectStudioInviteResult.Inspected(
                  new InspectStudioInviteResponse(StudioInviteInspectionStatus.USABLE, expireTime)),
              true,
              Optional.empty());
      case InspectStudioInviteOutcome.EmailMismatch ignored ->
          new MappedInviteOutcome<>(
              new InspectStudioInviteResult.Inspected(
                  new InspectStudioInviteResponse(
                      StudioInviteInspectionStatus.EMAIL_MISMATCH, null)),
              false,
              Optional.of(
                  "event=studio.invite.inspect.rejected reason=email_mismatch actor_public_id="
                      + actorPublicId.value()));
      case InspectStudioInviteOutcome.Expired ignored ->
          new MappedInviteOutcome<>(
              new InspectStudioInviteResult.Inspected(
                  new InspectStudioInviteResponse(StudioInviteInspectionStatus.EXPIRED, null)),
              false,
              Optional.empty());
      case InspectStudioInviteOutcome.AlreadyRedeemed ignored ->
          new MappedInviteOutcome<>(
              new InspectStudioInviteResult.Inspected(
                  new InspectStudioInviteResponse(
                      StudioInviteInspectionStatus.ALREADY_REDEEMED, null)),
              false,
              Optional.empty());
      case InspectStudioInviteOutcome.Revoked ignored ->
          new MappedInviteOutcome<>(
              new InspectStudioInviteResult.Inspected(
                  new InspectStudioInviteResponse(StudioInviteInspectionStatus.REVOKED, null)),
              false,
              Optional.empty());
      case InspectStudioInviteOutcome.InvalidToken ignored ->
          invalidTokenInspectOutcome(actorPublicId);
    };
  }

  /**
   * Projects a persisted {@link StudioInviteRecord} into an AIP-122 {@link StudioInviteResponse}.
   */
  static StudioInviteResponse toStudioInviteResponse(StudioInviteRecord record) {
    return new StudioInviteResponse(
        StudioInviteResponse.canonicalName(record.id()),
        toApiInviteState(record),
        record.restrictedEmail().orElse(null),
        record.label().orElse(null),
        record.createTime(),
        record.expireTime(),
        record.redeemTime().orElse(null),
        record.revokeTime().orElse(null),
        record.redeemedStudioPublicId().map(StudioResponse::canonicalName).orElse(null),
        record.redeemedStudioAlias().orElse(null));
  }

  /** Routes an optional structured audit log message to {@code onInfo} or {@code onWarn}. */
  static <@ImmutableTypeParameter R> R recordAuditLog(
      MappedInviteOutcome<R> mapped, Consumer<String> onInfo, Consumer<String> onWarn) {
    mapped
        .logMessage()
        .ifPresent(message -> {
          if (mapped.succeeded()) {
            onInfo.accept(message);
          } else {
            onWarn.accept(message);
          }
        });
    return mapped.result();
  }

  private static StudioInviteState toApiInviteState(StudioInviteRecord record) {
    return switch (record.state()) {
      case ACTIVE -> StudioInviteState.ACTIVE;
      case REDEEMED -> StudioInviteState.REDEEMED;
      case REVOKED -> StudioInviteState.REVOKED;
      case EXPIRED -> StudioInviteState.EXPIRED;
    };
  }
}
