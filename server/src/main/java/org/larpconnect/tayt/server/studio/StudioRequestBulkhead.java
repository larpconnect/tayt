package org.larpconnect.tayt.server.studio;

import java.time.Instant;
import java.util.Optional;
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
import org.larpconnect.tayt.database.studio.StudioRequestRepository;
import org.larpconnect.tayt.database.studio.StudioRequestStatus;
import org.larpconnect.tayt.server.auth.AdminAuthBulkhead;

/**
 * Request-path bulkhead bounding concurrent {@code @AdminDatabase} {@code /api/v1/studioRequests*}
 * operations (submission, Instance Admin queue listing, requester {@code :cancel}, and Instance
 * Admin {@code :approve} / {@code :reject}) strictly below {@link AdminAuthBulkhead}.
 */
public interface StudioRequestBulkhead {
  /**
   * Creates a default {@link StudioRequestBulkhead} acquiring its own Studio-request permit before
   * entering {@code adminAuthBulkhead}.
   */
  static StudioRequestBulkhead create(
      AdminAuthBulkhead adminAuthBulkhead, StudioRequestRepository studioRequestRepository) {
    return DefaultStudioRequestBulkhead.create(adminAuthBulkhead, studioRequestRepository);
  }

  /** Executes {@link StudioRequestRepository#createRequest} inside the request sub-bulkhead. */
  CreateStudioRequestOutcome createRequest(CreateStudioRequestCommand command);

  /** Executes {@link StudioRequestRepository#listAdminRequests} inside the request sub-bulkhead. */
  StudioRequestAdminPageResult listAdminRequests(
      UserId actorUserId,
      Optional<StudioRequestStatus> statusFilter,
      int pageSize,
      Optional<String> pageToken);

  /** Executes {@link StudioRequestRepository#cancelRequest} inside the request sub-bulkhead. */
  CancelStudioRequestOutcome cancelRequest(
      UserId actorUserId, StudioRequestId requestId, Instant cancelledAt);

  /** Executes {@link StudioRequestRepository#approveRequest} inside the request sub-bulkhead. */
  ApproveStudioRequestOutcome approveRequest(ApproveStudioRequestCommand command);

  /** Executes {@link StudioRequestRepository#rejectRequest} inside the request sub-bulkhead. */
  RejectStudioRequestOutcome rejectRequest(RejectStudioRequestCommand command);
}
