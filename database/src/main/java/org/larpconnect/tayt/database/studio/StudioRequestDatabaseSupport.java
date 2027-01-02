package org.larpconnect.tayt.database.studio;

import static com.google.common.base.Preconditions.checkArgument;
import static com.google.common.base.Preconditions.checkState;

import java.time.Instant;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioRequestId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.common.text.ControlCharacters;
import org.larpconnect.tayt.common.text.MultilineText;

/**
 * Pure validation, text normalization, lifecycle status evaluation, and continuation-routing
 * helpers for dual-pool Studio approval request persistence.
 */
final class StudioRequestDatabaseSupport {
  static final int MAX_REQUEST_NOTE_LENGTH = 1000;
  static final int MAX_SHARED_REASON_LENGTH = 500;
  static final int MAX_PRIVATE_REASON_LENGTH = 1000;
  static final int MAX_REQUESTER_DISPLAY_NAME_LENGTH = 200;

  private StudioRequestDatabaseSupport() {}

  record ActorQuotaCounts(int openRequestCount, int ownedStudioCount) {}

  record LockedStudioRequest(
      StudioRequestId id,
      UserId requestedByUserId,
      String displayName,
      StudioAlias requestedAlias,
      Instant createTime) {}

  static Optional<String> normalizeOptionalRequestNote(Optional<String> requestNote) {
    return requestNote.flatMap(
        raw -> MultilineText.normalizeOptional(raw, MAX_REQUEST_NOTE_LENGTH));
  }

  static Optional<String> normalizeOptionalSharedReason(Optional<String> sharedReason) {
    return sharedReason.flatMap(
        raw -> MultilineText.normalizeOptional(raw, MAX_SHARED_REASON_LENGTH));
  }

  static Optional<String> normalizeOptionalPrivateReason(Optional<String> privateReason) {
    return privateReason.flatMap(
        raw -> MultilineText.normalizeOptional(raw, MAX_PRIVATE_REASON_LENGTH));
  }

  static String normalizeRequesterDisplayName(String value) {
    checkArgument(
        !ControlCharacters.containsControlChar(value),
        "requesterDisplayName must not contain control characters");
    var stripped = value.strip();
    checkArgument(!stripped.isEmpty(), "requesterDisplayName must not be blank");
    checkArgument(
        stripped.length() <= MAX_REQUESTER_DISPLAY_NAME_LENGTH,
        "requesterDisplayName must be at most %s characters",
        MAX_REQUESTER_DISPLAY_NAME_LENGTH);
    return stripped;
  }

  static StudioRequestStatus computeStatus(
      boolean openAliasPresent, boolean approved, boolean rejected, boolean cancelled) {
    int stateMatches =
        (openAliasPresent ? 1 : 0) + (approved ? 1 : 0) + (rejected ? 1 : 0) + (cancelled ? 1 : 0);
    checkState(
        stateMatches == 1,
        "Corrupt Studio request lifecycle state (open=%s, approved=%s, rejected=%s, cancelled=%s)",
        openAliasPresent,
        approved,
        rejected,
        cancelled);
    if (openAliasPresent) {
      return StudioRequestStatus.PENDING;
    }
    if (approved) {
      return StudioRequestStatus.APPROVED;
    }
    if (rejected) {
      return StudioRequestStatus.REJECTED;
    }
    return StudioRequestStatus.CANCELLED;
  }

  static void requireConsistentRequestFields(
      StudioRequestStatus status,
      Instant createTime,
      Optional<Instant> approveTime,
      Optional<Instant> rejectTime,
      Optional<Instant> cancelTime,
      Optional<String> sharedReason,
      Optional<PublicStudioId> approvedStudioPublicId,
      Optional<StudioAlias> approvedStudioAlias) {
    switch (status) {
      case PENDING ->
          requirePendingFields(
              approveTime,
              rejectTime,
              cancelTime,
              sharedReason,
              approvedStudioPublicId,
              approvedStudioAlias);
      case APPROVED ->
          requireApprovedFields(
              createTime,
              approveTime,
              rejectTime,
              cancelTime,
              sharedReason,
              approvedStudioPublicId,
              approvedStudioAlias);
      case REJECTED ->
          requireRejectedFields(
              createTime,
              approveTime,
              rejectTime,
              cancelTime,
              approvedStudioPublicId,
              approvedStudioAlias);
      case CANCELLED ->
          requireCancelledFields(
              createTime,
              approveTime,
              rejectTime,
              cancelTime,
              sharedReason,
              approvedStudioPublicId,
              approvedStudioAlias);
      default -> throw new AssertionError("Unhandled status: " + status);
    }
  }

  static void requireConsistentAdminFields(
      StudioRequestStatus status,
      Optional<PublicUserId> decidedByPublicId,
      Optional<String> decidedByEmail,
      Optional<String> privateReason) {
    if (status == StudioRequestStatus.APPROVED || status == StudioRequestStatus.REJECTED) {
      checkArgument(
          decidedByPublicId.isPresent() && decidedByEmail.isPresent(),
          "decidedByPublicId and decidedByEmail must be present when status is %s",
          status);
    } else {
      checkArgument(
          decidedByPublicId.isEmpty() && decidedByEmail.isEmpty(),
          "decidedByPublicId and decidedByEmail must be empty when status is %s",
          status);
    }
    if (status != StudioRequestStatus.REJECTED) {
      checkArgument(
          privateReason.isEmpty(), "privateReason must be empty when status is %s", status);
    }
  }

  static String statusWhereClause(
      Optional<StudioRequestStatus> statusFilter, boolean afterExistingPredicate) {
    if (statusFilter.isEmpty()) {
      return "";
    }
    var keyword = afterExistingPredicate ? "AND " : "WHERE ";
    var predicate =
        switch (statusFilter.orElseThrow()) {
          case PENDING -> "oa.request_id IS NOT NULL";
          case APPROVED -> "ap.request_id IS NOT NULL";
          case REJECTED -> "rj.request_id IS NOT NULL";
          case CANCELLED -> "cn.request_id IS NOT NULL";
        };
    return keyword + predicate + "\n";
  }

  static String cursorWhereClause(boolean hasCursor, boolean afterExistingPredicate) {
    if (!hasCursor) {
      return "";
    }
    var keyword = afterExistingPredicate ? "AND " : "WHERE ";
    return keyword + "(sr.created_at, sr.id) < (:cursorCreatedAt, :cursorRequestId)\n";
  }

  static CreateStudioRequestOutcome executeTranslatingAliasConflict(
      Supplier<CreateStudioRequestOutcome> action) {
    return StudioDatabaseSupport.executeTranslatingAliasConflict(
        action, CreateStudioRequestOutcome.AliasAlreadyExists::new);
  }

  static CreateStudioRequestOutcome routeActorLockedForCreate(
      boolean locked, Supplier<CreateStudioRequestOutcome> onLocked) {
    if (!locked) {
      return new CreateStudioRequestOutcome.ActorNotFound();
    }
    return onLocked.get();
  }

  static CreateStudioRequestOutcome routeCreateEligibility(
      CreateStudioRequestCommand command,
      StudioDatabaseSupport.ActorEligibility eligibility,
      Supplier<CreateStudioRequestOutcome> onEligible) {
    if (command.registrationMode() != StudioCreationMode.ADMIN_APPROVAL) {
      return new CreateStudioRequestOutcome.RegistrationModeForbidden();
    }
    if (eligibility.instanceAdmin()) {
      return new CreateStudioRequestOutcome.InstanceAdminDirectCreateRequired();
    }
    if (!eligibility.onboardingCompleted()) {
      return new CreateStudioRequestOutcome.OnboardingRequired();
    }
    return onEligible.get();
  }

  static CreateStudioRequestOutcome routeCreateQuotas(
      CreateStudioRequestCommand command,
      ActorQuotaCounts counts,
      Supplier<CreateStudioRequestOutcome> onWithinQuotas) {
    if (counts.openRequestCount() >= command.maxOpenRequestsPerUser()) {
      return new CreateStudioRequestOutcome.OpenRequestLimitReached(
          counts.openRequestCount(), command.maxOpenRequestsPerUser());
    }
    if ((long) counts.ownedStudioCount() + counts.openRequestCount()
        >= command.maxOwnedStudiosPerUser()) {
      return new CreateStudioRequestOutcome.OwnershipQuotaReached(
          counts.ownedStudioCount(), counts.openRequestCount(), command.maxOwnedStudiosPerUser());
    }
    return onWithinQuotas.get();
  }

  static CreateStudioRequestOutcome.Created createdRequestOutcome(
      CreateStudioRequestCommand command) {
    var record =
        new StudioRequestRecord(
            command.requestId(),
            StudioRequestStatus.PENDING,
            command.displayName(),
            command.alias(),
            command.description(),
            command.requestNote(),
            command.now(),
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            Optional.empty());
    return new CreateStudioRequestOutcome.Created(record);
  }

  static StudioRequestOwnPageResult routeOwnPageToken(
      Optional<String> rawPageToken,
      Optional<StudioRequestStatus> statusFilter,
      Function<Optional<StudioRequestPageCursor>, StudioRequestOwnPageResult> onValidCursor) {
    if (rawPageToken.isEmpty() || rawPageToken.orElseThrow().isEmpty()) {
      return onValidCursor.apply(Optional.empty());
    }
    var decoded =
        StudioRequestPageCursor.decodeForFilter(rawPageToken.orElseThrow(), true, statusFilter);
    if (decoded.isEmpty()) {
      return new StudioRequestOwnPageResult.InvalidPageToken();
    }
    return onValidCursor.apply(decoded);
  }

  static StudioRequestAdminPageResult routeAdminPageToken(
      Optional<String> rawPageToken,
      Optional<StudioRequestStatus> statusFilter,
      Function<Optional<StudioRequestPageCursor>, StudioRequestAdminPageResult> onValidCursor) {
    if (rawPageToken.isEmpty() || rawPageToken.orElseThrow().isEmpty()) {
      return onValidCursor.apply(Optional.empty());
    }
    var decoded =
        StudioRequestPageCursor.decodeForFilter(rawPageToken.orElseThrow(), false, statusFilter);
    if (decoded.isEmpty()) {
      return new StudioRequestAdminPageResult.InvalidPageToken();
    }
    return onValidCursor.apply(decoded);
  }

  static <T> T routeLockedRequest(
      Optional<LockedStudioRequest> locked,
      Supplier<T> onNotFound,
      Function<LockedStudioRequest, T> onLocked) {
    if (locked.isEmpty()) {
      return onNotFound.get();
    }
    return onLocked.apply(locked.orElseThrow());
  }

  static CancelStudioRequestOutcome routeCancelOwner(
      LockedStudioRequest locked,
      UserId actorUserId,
      Supplier<CancelStudioRequestOutcome> onOwner) {
    if (!locked.requestedByUserId().equals(actorUserId)) {
      return new CancelStudioRequestOutcome.NotRequestOwner();
    }
    return onOwner.get();
  }

  static <T> T routePendingDeleted(
      boolean deletedOpenAlias,
      Instant createTime,
      Instant actionTime,
      Supplier<T> onAlreadyTerminal,
      Function<Instant, T> onPendingDeleted) {
    if (!deletedOpenAlias) {
      return onAlreadyTerminal.get();
    }
    return onPendingDeleted.apply(
        StudioInviteDatabaseSupport.clampNotBefore(createTime, actionTime));
  }

  static CancelStudioRequestOutcome requireCancelledRequest(
      StudioRequestId requestId, Optional<StudioRequestRecord> reloaded) {
    checkState(
        reloaded.isPresent(), "Locked Studio request disappeared before reload: %s", requestId);
    return new CancelStudioRequestOutcome.Cancelled(reloaded.orElseThrow());
  }

  static ApproveStudioRequestOutcome requireApprovedRequest(
      StudioRequestId requestId, Optional<AdminStudioRequestRecord> reloaded) {
    checkState(
        reloaded.isPresent(), "Locked Studio request disappeared before reload: %s", requestId);
    return new ApproveStudioRequestOutcome.Approved(reloaded.orElseThrow());
  }

  static RejectStudioRequestOutcome requireRejectedRequest(
      StudioRequestId requestId, Optional<AdminStudioRequestRecord> reloaded) {
    checkState(
        reloaded.isPresent(), "Locked Studio request disappeared before reload: %s", requestId);
    return new RejectStudioRequestOutcome.Rejected(reloaded.orElseThrow());
  }

  private static void requirePendingFields(
      Optional<Instant> approveTime,
      Optional<Instant> rejectTime,
      Optional<Instant> cancelTime,
      Optional<String> sharedReason,
      Optional<PublicStudioId> approvedStudioPublicId,
      Optional<StudioAlias> approvedStudioAlias) {
    checkArgument(approveTime.isEmpty(), "approveTime must be empty when status is PENDING");
    checkArgument(rejectTime.isEmpty(), "rejectTime must be empty when status is PENDING");
    checkArgument(cancelTime.isEmpty(), "cancelTime must be empty when status is PENDING");
    checkArgument(sharedReason.isEmpty(), "sharedReason must be empty when status is PENDING");
    checkArgument(
        approvedStudioPublicId.isEmpty(),
        "approvedStudioPublicId must be empty when status is PENDING");
    checkArgument(
        approvedStudioAlias.isEmpty(), "approvedStudioAlias must be empty when status is PENDING");
  }

  private static void requireApprovedFields(
      Instant createTime,
      Optional<Instant> approveTime,
      Optional<Instant> rejectTime,
      Optional<Instant> cancelTime,
      Optional<String> sharedReason,
      Optional<PublicStudioId> approvedStudioPublicId,
      Optional<StudioAlias> approvedStudioAlias) {
    checkArgument(approveTime.isPresent(), "approveTime must be present when status is APPROVED");
    checkArgument(
        !approveTime.orElseThrow().isBefore(createTime), "approveTime must not precede createTime");
    checkArgument(
        approvedStudioPublicId.isPresent(),
        "approvedStudioPublicId must be present when status is APPROVED");
    checkArgument(
        approvedStudioAlias.isPresent(),
        "approvedStudioAlias must be present when status is APPROVED");
    checkArgument(rejectTime.isEmpty(), "rejectTime must be empty when status is APPROVED");
    checkArgument(cancelTime.isEmpty(), "cancelTime must be empty when status is APPROVED");
    checkArgument(sharedReason.isEmpty(), "sharedReason must be empty when status is APPROVED");
  }

  private static void requireRejectedFields(
      Instant createTime,
      Optional<Instant> approveTime,
      Optional<Instant> rejectTime,
      Optional<Instant> cancelTime,
      Optional<PublicStudioId> approvedStudioPublicId,
      Optional<StudioAlias> approvedStudioAlias) {
    checkArgument(rejectTime.isPresent(), "rejectTime must be present when status is REJECTED");
    checkArgument(
        !rejectTime.orElseThrow().isBefore(createTime), "rejectTime must not precede createTime");
    checkArgument(approveTime.isEmpty(), "approveTime must be empty when status is REJECTED");
    checkArgument(cancelTime.isEmpty(), "cancelTime must be empty when status is REJECTED");
    checkArgument(
        approvedStudioPublicId.isEmpty(),
        "approvedStudioPublicId must be empty when status is REJECTED");
    checkArgument(
        approvedStudioAlias.isEmpty(), "approvedStudioAlias must be empty when status is REJECTED");
  }

  private static void requireCancelledFields(
      Instant createTime,
      Optional<Instant> approveTime,
      Optional<Instant> rejectTime,
      Optional<Instant> cancelTime,
      Optional<String> sharedReason,
      Optional<PublicStudioId> approvedStudioPublicId,
      Optional<StudioAlias> approvedStudioAlias) {
    checkArgument(cancelTime.isPresent(), "cancelTime must be present when status is CANCELLED");
    checkArgument(
        !cancelTime.orElseThrow().isBefore(createTime), "cancelTime must not precede createTime");
    checkArgument(approveTime.isEmpty(), "approveTime must be empty when status is CANCELLED");
    checkArgument(rejectTime.isEmpty(), "rejectTime must be empty when status is CANCELLED");
    checkArgument(sharedReason.isEmpty(), "sharedReason must be empty when status is CANCELLED");
    checkArgument(
        approvedStudioPublicId.isEmpty(),
        "approvedStudioPublicId must be empty when status is CANCELLED");
    checkArgument(
        approvedStudioAlias.isEmpty(),
        "approvedStudioAlias must be empty when status is CANCELLED");
  }
}
