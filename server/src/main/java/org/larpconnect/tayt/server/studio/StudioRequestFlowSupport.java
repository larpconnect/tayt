package org.larpconnect.tayt.server.studio;

import static com.google.common.collect.ImmutableList.toImmutableList;

import com.google.errorprone.annotations.Immutable;
import com.google.errorprone.annotations.ImmutableTypeParameter;
import java.time.Instant;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.larpconnect.tayt.api.auth.StudioRegistrationMode;
import org.larpconnect.tayt.api.studio.ApproveStudioRequestResult;
import org.larpconnect.tayt.api.studio.CancelStudioRequestResult;
import org.larpconnect.tayt.api.studio.CreateStudioRequestResult;
import org.larpconnect.tayt.api.studio.ListStudioRequestsResponse;
import org.larpconnect.tayt.api.studio.ListStudioRequestsResult;
import org.larpconnect.tayt.api.studio.RejectStudioRequestResult;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioId;
import org.larpconnect.tayt.common.id.StudioRequestId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.studio.ApproveStudioRequestCommand;
import org.larpconnect.tayt.database.studio.ApproveStudioRequestOutcome;
import org.larpconnect.tayt.database.studio.CancelStudioRequestOutcome;
import org.larpconnect.tayt.database.studio.CreateStudioRequestCommand;
import org.larpconnect.tayt.database.studio.CreateStudioRequestOutcome;
import org.larpconnect.tayt.database.studio.RejectStudioRequestCommand;
import org.larpconnect.tayt.database.studio.RejectStudioRequestOutcome;
import org.larpconnect.tayt.database.studio.StudioRequestAdminPageResult;
import org.larpconnect.tayt.database.studio.StudioRequestOwnPageResult;
import org.larpconnect.tayt.database.studio.StudioRequestRecord;
import org.larpconnect.tayt.server.config.StudioRegistrationSettings;

/**
 * Pure logic operations supporting {@link DefaultStudioRequestService} command construction, mode
 * and list-scope routing, exhaustive outcome translation, and secret/PII-free structured audit log
 * routing without I/O.
 */
final class StudioRequestFlowSupport {
  private static final String AUTH_REQUIRED_DETAIL = "Authentication is required";
  private static final String MODE_FORBIDDEN_DETAIL =
      "Studio approval requests are not enabled in the current registration mode.";
  private static final String INSTANCE_ADMIN_DIRECT_CREATE_DETAIL =
      "Instance admins can create Studios directly without submitting an approval request.";
  private static final String ONBOARDING_REQUIRED_DETAIL =
      "Complete User onboarding before requesting a Studio.";
  private static final String ALIAS_ALREADY_EXISTS_DETAIL =
      "A Studio or pending Studio request with that alias already exists.";
  private static final String INVALID_PAGE_TOKEN_DETAIL = "Invalid pageToken";
  private static final String ADMIN_LIST_FORBIDDEN_DETAIL =
      "Only Instance Admins may list all Studio requests.";
  private static final String REQUEST_NOT_FOUND_DETAIL = "Studio request was not found.";
  private static final String NOT_REQUEST_OWNER_DETAIL =
      "Only the requesting User may cancel this Studio request.";
  private static final String CANCEL_ALREADY_TERMINAL_DETAIL =
      "Studio request is no longer pending and cannot be cancelled.";
  private static final String APPROVE_FORBIDDEN_DETAIL =
      "Only Instance Admins may approve Studio requests.";
  private static final String REJECT_FORBIDDEN_DETAIL =
      "Only Instance Admins may reject Studio requests.";
  private static final String MODERATE_ALREADY_TERMINAL_DETAIL =
      "Studio request has already been decided or cancelled.";

  private StudioRequestFlowSupport() {}

  /**
   * Mapped Studio request API result paired with an optional secret-free, PII-free audit log
   * message (never containing {@code privateReason}, {@code sharedReason}, {@code requestNote}, or
   * user emails).
   */
  @Immutable
  record MappedRequestOutcome<@ImmutableTypeParameter R>(
      R result, boolean succeeded, Optional<String> logMessage) {}

  /**
   * Routes Studio request submission so non-{@code ADMIN_APPROVAL} modes fail closed before
   * acquiring {@link StudioRequestBulkhead}.
   */
  static MappedRequestOutcome<CreateStudioRequestResult> routeCreateMode(
      StudioRegistrationMode mode,
      PublicUserId actorPublicId,
      Supplier<MappedRequestOutcome<CreateStudioRequestResult>> onAdminApproval) {
    if (mode != StudioRegistrationMode.ADMIN_APPROVAL) {
      return createForbidden(actorPublicId, MODE_FORBIDDEN_DETAIL, "registration_mode_forbidden");
    }
    return onAdminApproval.get();
  }

  /** Routes a list request between requester own-row RLS ({@code mine=true}) and admin queue. */
  static <R> R routeListScope(
      boolean mineOnly, Supplier<R> onOwnRequests, Supplier<R> onAdminQueue) {
    if (mineOnly) {
      return onOwnRequests.get();
    }
    return onAdminQueue.get();
  }

  /** Builds a {@code :database} {@link CreateStudioRequestCommand} from validated inputs. */
  static CreateStudioRequestCommand toDatabaseCreateCommand(
      UserId actorUserId,
      StudioRequestId requestId,
      String displayName,
      StudioAlias alias,
      Optional<String> description,
      Optional<String> requestNote,
      StudioRegistrationSettings settings,
      Instant now) {
    return new CreateStudioRequestCommand(
        actorUserId,
        requestId,
        displayName,
        alias,
        description,
        requestNote,
        StudioFlowSupport.toDatabaseCreationMode(settings.mode()),
        settings.maxOpenRequestsPerUser(),
        settings.maxOwnedStudiosPerUser(),
        now);
  }

  /** Builds a {@code :database} {@link ApproveStudioRequestCommand} with freshly minted IDs. */
  static ApproveStudioRequestCommand toDatabaseApproveCommand(
      UserId actorUserId,
      StudioRequestId requestId,
      StudioId studioId,
      PublicStudioId publicStudioId,
      Instant now) {
    return new ApproveStudioRequestCommand(actorUserId, requestId, studioId, publicStudioId, now);
  }

  /** Builds a {@code :database} {@link RejectStudioRequestCommand} from validated reasons. */
  static RejectStudioRequestCommand toDatabaseRejectCommand(
      UserId actorUserId,
      StudioRequestId requestId,
      Optional<String> sharedReason,
      Optional<String> privateReason,
      Instant now) {
    return new RejectStudioRequestCommand(actorUserId, requestId, sharedReason, privateReason, now);
  }

  /** Exhaustively maps a {@link CreateStudioRequestOutcome} to an API result and safe audit log. */
  static MappedRequestOutcome<CreateStudioRequestResult> mapCreateOutcome(
      CreateStudioRequestOutcome outcome, PublicUserId actorPublicId) {
    return switch (outcome) {
      case CreateStudioRequestOutcome.Created(var request) -> createCreated(request, actorPublicId);
      case CreateStudioRequestOutcome.ActorNotFound ignored ->
          new MappedRequestOutcome<>(
              new CreateStudioRequestResult.Unauthorized(AUTH_REQUIRED_DETAIL, true),
              false,
              Optional.of("event=studio.request.create.unauthorized reason=missing_account"));
      case CreateStudioRequestOutcome.RegistrationModeForbidden ignored ->
          createForbidden(actorPublicId, MODE_FORBIDDEN_DETAIL, "registration_mode_forbidden");
      case CreateStudioRequestOutcome.InstanceAdminDirectCreateRequired ignored ->
          createForbidden(
              actorPublicId,
              INSTANCE_ADMIN_DIRECT_CREATE_DETAIL,
              "instance_admin_direct_create_required");
      case CreateStudioRequestOutcome.OnboardingRequired ignored ->
          createForbidden(actorPublicId, ONBOARDING_REQUIRED_DETAIL, "onboarding_required");
      case CreateStudioRequestOutcome.OpenRequestLimitReached(var open, var maxOpen) ->
          createConflict(
              actorPublicId,
              "Open Studio request limit reached (" + open + " of " + maxOpen + ").",
              "open_request_limit_reached open=" + open + " max_open=" + maxOpen);
      case CreateStudioRequestOutcome.OwnershipQuotaReached(var owned, var open, var maxOwned) ->
          ownershipQuotaConflict(actorPublicId, owned, open, maxOwned);
      case CreateStudioRequestOutcome.AliasAlreadyExists ignored ->
          createConflict(actorPublicId, ALIAS_ALREADY_EXISTS_DETAIL, "alias_already_exists");
    };
  }

  private static MappedRequestOutcome<CreateStudioRequestResult> createCreated(
      StudioRequestRecord request, PublicUserId actorPublicId) {
    return new MappedRequestOutcome<>(
        new CreateStudioRequestResult.Created(StudioRequestProjections.toRequesterDto(request)),
        true,
        Optional.of(
            "event=studio.request.create.succeeded actor_public_id="
                + actorPublicId.value()
                + " request_id="
                + request.id().value()
                + " alias="
                + request.alias().value()));
  }

  private static MappedRequestOutcome<CreateStudioRequestResult> ownershipQuotaConflict(
      PublicUserId actorPublicId, int owned, int open, int maxOwned) {
    var detail =
        "Studio ownership limit reached ("
            + owned
            + " owned + "
            + open
            + " pending of "
            + maxOwned
            + ").";
    var reason =
        "ownership_quota_reached owned=" + owned + " open=" + open + " max_owned=" + maxOwned;
    return createConflict(actorPublicId, detail, reason);
  }

  private static MappedRequestOutcome<CreateStudioRequestResult> createForbidden(
      PublicUserId actorPublicId, String detail, String reasonSuffix) {
    return new MappedRequestOutcome<>(
        new CreateStudioRequestResult.Forbidden(detail),
        false,
        Optional.of(
            "event=studio.request.create.forbidden actor_public_id="
                + actorPublicId.value()
                + " reason="
                + reasonSuffix));
  }

  private static MappedRequestOutcome<CreateStudioRequestResult> createConflict(
      PublicUserId actorPublicId, String detail, String reasonSuffix) {
    return new MappedRequestOutcome<>(
        new CreateStudioRequestResult.Conflict(detail),
        false,
        Optional.of(
            "event=studio.request.create.conflict actor_public_id="
                + actorPublicId.value()
                + " reason="
                + reasonSuffix));
  }

  /** Exhaustively maps a requester {@link StudioRequestOwnPageResult} to an API list result. */
  static MappedRequestOutcome<ListStudioRequestsResult> mapOwnListOutcome(
      StudioRequestOwnPageResult pageResult) {
    return switch (pageResult) {
      case StudioRequestOwnPageResult.Page(var requests, var nextPageToken) -> {
        var items =
            requests.stream()
                .map(StudioRequestProjections::toRequesterDto)
                .collect(toImmutableList());
        yield new MappedRequestOutcome<>(
            new ListStudioRequestsResult.Success(
                new ListStudioRequestsResponse(items, nextPageToken.orElse(null))),
            true,
            Optional.empty());
      }
      case StudioRequestOwnPageResult.InvalidPageToken ignored ->
          new MappedRequestOutcome<>(
              new ListStudioRequestsResult.BadRequest(INVALID_PAGE_TOKEN_DETAIL),
              false,
              Optional.empty());
    };
  }

  /** Exhaustively maps an admin {@link StudioRequestAdminPageResult} to an API list result. */
  static MappedRequestOutcome<ListStudioRequestsResult> mapAdminListOutcome(
      StudioRequestAdminPageResult pageResult, PublicUserId actorPublicId) {
    return switch (pageResult) {
      case StudioRequestAdminPageResult.Page(var requests, var nextPageToken) -> {
        var items =
            requests.stream().map(StudioRequestProjections::toAdminDto).collect(toImmutableList());
        yield new MappedRequestOutcome<>(
            new ListStudioRequestsResult.Success(
                new ListStudioRequestsResponse(items, nextPageToken.orElse(null))),
            true,
            Optional.empty());
      }
      case StudioRequestAdminPageResult.InvalidPageToken ignored ->
          new MappedRequestOutcome<>(
              new ListStudioRequestsResult.BadRequest(INVALID_PAGE_TOKEN_DETAIL),
              false,
              Optional.empty());
      case StudioRequestAdminPageResult.NotInstanceAdmin ignored ->
          new MappedRequestOutcome<>(
              new ListStudioRequestsResult.Forbidden(ADMIN_LIST_FORBIDDEN_DETAIL),
              false,
              Optional.of(
                  "event=studio.request.list.forbidden actor_public_id="
                      + actorPublicId.value()
                      + " reason=instance_admin_required"));
    };
  }

  /** Exhaustively maps a {@link CancelStudioRequestOutcome} to an API result and safe audit log. */
  static MappedRequestOutcome<CancelStudioRequestResult> mapCancelOutcome(
      CancelStudioRequestOutcome outcome, PublicUserId actorPublicId, StudioRequestId requestId) {
    var target = " actor_public_id=" + actorPublicId.value() + " request_id=" + requestId.value();
    return switch (outcome) {
      case CancelStudioRequestOutcome.Cancelled(var request) ->
          new MappedRequestOutcome<>(
              new CancelStudioRequestResult.Cancelled(
                  StudioRequestProjections.toRequesterDto(request)),
              true,
              Optional.of(
                  "event=studio.request.cancel.succeeded"
                      + target
                      + " alias="
                      + request.alias().value()));
      case CancelStudioRequestOutcome.NotFound ignored ->
          new MappedRequestOutcome<>(
              new CancelStudioRequestResult.NotFound(REQUEST_NOT_FOUND_DETAIL),
              false,
              Optional.of("event=studio.request.cancel.not_found" + target));
      case CancelStudioRequestOutcome.NotRequestOwner ignored ->
          new MappedRequestOutcome<>(
              new CancelStudioRequestResult.Forbidden(NOT_REQUEST_OWNER_DETAIL),
              false,
              Optional.of(
                  "event=studio.request.cancel.forbidden" + target + " reason=not_request_owner"));
      case CancelStudioRequestOutcome.AlreadyTerminal ignored ->
          new MappedRequestOutcome<>(
              new CancelStudioRequestResult.Conflict(CANCEL_ALREADY_TERMINAL_DETAIL),
              false,
              Optional.of(
                  "event=studio.request.cancel.conflict" + target + " reason=already_terminal"));
    };
  }

  /**
   * Exhaustively maps an {@link ApproveStudioRequestOutcome} to an API result and safe audit log.
   */
  static MappedRequestOutcome<ApproveStudioRequestResult> mapApproveOutcome(
      ApproveStudioRequestOutcome outcome, PublicUserId actorPublicId, StudioRequestId requestId) {
    var target = " actor_public_id=" + actorPublicId.value() + " request_id=" + requestId.value();
    return switch (outcome) {
      case ApproveStudioRequestOutcome.Approved(var adminRecord) -> {
        var studioPublicId = adminRecord.request().approvedStudioPublicId().orElseThrow();
        yield new MappedRequestOutcome<>(
            new ApproveStudioRequestResult.Approved(
                StudioRequestProjections.toAdminDto(adminRecord)),
            true,
            Optional.of(
                "event=studio.request.approve.succeeded"
                    + target
                    + " studio_public_id="
                    + studioPublicId.value()
                    + " alias="
                    + adminRecord.request().alias().value()));
      }
      case ApproveStudioRequestOutcome.NotInstanceAdmin ignored ->
          new MappedRequestOutcome<>(
              new ApproveStudioRequestResult.Forbidden(APPROVE_FORBIDDEN_DETAIL),
              false,
              Optional.of(
                  "event=studio.request.approve.forbidden"
                      + target
                      + " reason=instance_admin_required"));
      case ApproveStudioRequestOutcome.NotFound ignored ->
          new MappedRequestOutcome<>(
              new ApproveStudioRequestResult.NotFound(REQUEST_NOT_FOUND_DETAIL),
              false,
              Optional.of("event=studio.request.approve.not_found" + target));
      case ApproveStudioRequestOutcome.AlreadyTerminal ignored ->
          new MappedRequestOutcome<>(
              new ApproveStudioRequestResult.Conflict(MODERATE_ALREADY_TERMINAL_DETAIL),
              false,
              Optional.of(
                  "event=studio.request.approve.conflict" + target + " reason=already_terminal"));
    };
  }

  /**
   * Exhaustively maps a {@link RejectStudioRequestOutcome} to an API result and safe audit log that
   * NEVER logs {@code privateReason} or {@code sharedReason} text.
   */
  static MappedRequestOutcome<RejectStudioRequestResult> mapRejectOutcome(
      RejectStudioRequestOutcome outcome, PublicUserId actorPublicId, StudioRequestId requestId) {
    var target = " actor_public_id=" + actorPublicId.value() + " request_id=" + requestId.value();
    return switch (outcome) {
      case RejectStudioRequestOutcome.Rejected(var adminRecord) ->
          new MappedRequestOutcome<>(
              new RejectStudioRequestResult.Rejected(
                  StudioRequestProjections.toAdminDto(adminRecord)),
              true,
              Optional.of(
                  "event=studio.request.reject.succeeded"
                      + target
                      + " alias="
                      + adminRecord.request().alias().value()
                      + " has_shared_reason="
                      + adminRecord.request().sharedReason().isPresent()
                      + " has_private_reason="
                      + adminRecord.privateReason().isPresent()));
      case RejectStudioRequestOutcome.NotInstanceAdmin ignored ->
          new MappedRequestOutcome<>(
              new RejectStudioRequestResult.Forbidden(REJECT_FORBIDDEN_DETAIL),
              false,
              Optional.of(
                  "event=studio.request.reject.forbidden"
                      + target
                      + " reason=instance_admin_required"));
      case RejectStudioRequestOutcome.NotFound ignored ->
          new MappedRequestOutcome<>(
              new RejectStudioRequestResult.NotFound(REQUEST_NOT_FOUND_DETAIL),
              false,
              Optional.of("event=studio.request.reject.not_found" + target));
      case RejectStudioRequestOutcome.AlreadyTerminal ignored ->
          new MappedRequestOutcome<>(
              new RejectStudioRequestResult.Conflict(MODERATE_ALREADY_TERMINAL_DETAIL),
              false,
              Optional.of(
                  "event=studio.request.reject.conflict" + target + " reason=already_terminal"));
    };
  }

  /** Routes an optional structured audit log message to {@code onInfo} or {@code onWarn}. */
  static <@ImmutableTypeParameter R> R recordAuditLog(
      MappedRequestOutcome<R> mapped, Consumer<String> onInfo, Consumer<String> onWarn) {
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
}
