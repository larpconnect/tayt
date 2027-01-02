package org.larpconnect.tayt.server.studio;

import java.util.Optional;
import org.larpconnect.tayt.api.studio.StudioRequest;
import org.larpconnect.tayt.api.studio.StudioRequestState;
import org.larpconnect.tayt.api.studio.StudioResponse;
import org.larpconnect.tayt.database.studio.AdminStudioRequestRecord;
import org.larpconnect.tayt.database.studio.StudioRequestRecord;
import org.larpconnect.tayt.database.studio.StudioRequestStatus;

/**
 * Pure DTO and enum projections translating between {@code :database} Studio request records and
 * {@code :api} {@link StudioRequest} representations without I/O.
 */
final class StudioRequestProjections {
  private StudioRequestProjections() {}

  /** Converts an optional API {@link StudioRequestState} filter to a database status filter. */
  static Optional<StudioRequestStatus> toDatabaseStatusFilter(Optional<StudioRequestState> state) {
    return state.map(StudioRequestProjections::toDatabaseStatus);
  }

  /** Converts an API {@link StudioRequestState} to its database {@link StudioRequestStatus}. */
  static StudioRequestStatus toDatabaseStatus(StudioRequestState state) {
    return switch (state) {
      case PENDING -> StudioRequestStatus.PENDING;
      case APPROVED -> StudioRequestStatus.APPROVED;
      case REJECTED -> StudioRequestStatus.REJECTED;
      case CANCELLED -> StudioRequestStatus.CANCELLED;
    };
  }

  /** Converts a database {@link StudioRequestStatus} to its API {@link StudioRequestState}. */
  static StudioRequestState toApiState(StudioRequestStatus status) {
    return switch (status) {
      case PENDING -> StudioRequestState.PENDING;
      case APPROVED -> StudioRequestState.APPROVED;
      case REJECTED -> StudioRequestState.REJECTED;
      case CANCELLED -> StudioRequestState.CANCELLED;
    };
  }

  /**
   * Projects a {@link StudioRequestRecord} into a requester-scoped {@link StudioRequest} omitting
   * all Instance Admin identity fields and {@code privateRejectionReason}.
   */
  static StudioRequest toRequesterDto(StudioRequestRecord record) {
    return new StudioRequest(
        StudioRequest.canonicalName(record.id()),
        toApiState(record.status()),
        record.displayName(),
        record.alias(),
        record.description().orElse(null),
        record.requestNote().orElse(null),
        record.createTime(),
        record.approveTime().orElse(null),
        record.rejectTime().orElse(null),
        record.cancelTime().orElse(null),
        record.sharedReason().orElse(null),
        record.approvedStudioPublicId().map(StudioResponse::canonicalName).orElse(null),
        record.approvedStudioAlias().orElse(null),
        null,
        null,
        null,
        null,
        null,
        null);
  }

  /**
   * Projects an {@link AdminStudioRequestRecord} into an Instance Admin-scoped {@link
   * StudioRequest} enriched with requester identity/email, optional deciding-admin attribution, and
   * optional {@code privateRejectionReason}.
   */
  static StudioRequest toAdminDto(AdminStudioRequestRecord adminRecord) {
    var core = adminRecord.request();
    return new StudioRequest(
        StudioRequest.canonicalName(core.id()),
        toApiState(core.status()),
        core.displayName(),
        core.alias(),
        core.description().orElse(null),
        core.requestNote().orElse(null),
        core.createTime(),
        core.approveTime().orElse(null),
        core.rejectTime().orElse(null),
        core.cancelTime().orElse(null),
        core.sharedReason().orElse(null),
        core.approvedStudioPublicId().map(StudioResponse::canonicalName).orElse(null),
        core.approvedStudioAlias().orElse(null),
        StudioRequest.canonicalUserName(adminRecord.requesterPublicId()),
        adminRecord.requesterDisplayName(),
        adminRecord.requesterEmail(),
        adminRecord.privateReason().orElse(null),
        adminRecord.decidedByPublicId().map(StudioRequest::canonicalUserName).orElse(null),
        adminRecord.decidedByEmail().orElse(null));
  }
}
