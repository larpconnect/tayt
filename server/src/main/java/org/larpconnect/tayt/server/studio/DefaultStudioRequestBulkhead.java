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
import org.springframework.resilience.annotation.ConcurrencyLimit;

/**
 * Default {@link StudioRequestBulkhead} enforcing a class-level {@link ConcurrencyLimit} permit cap
 * strictly below {@code tayt.auth.admin.max-concurrency} before delegating into {@link
 * AdminAuthBulkhead}.
 */
@ConcurrencyLimit(
    limitString = "${tayt.studios.requests.max-concurrency:1}",
    policy = ConcurrencyLimit.ThrottlePolicy.REJECT)
final class DefaultStudioRequestBulkhead implements StudioRequestBulkhead {
  private final AdminAuthBulkhead adminAuthBulkhead;
  private final StudioRequestRepository studioRequestRepository;

  private DefaultStudioRequestBulkhead(
      AdminAuthBulkhead adminAuthBulkhead, StudioRequestRepository studioRequestRepository) {
    this.adminAuthBulkhead = adminAuthBulkhead;
    this.studioRequestRepository = studioRequestRepository;
  }

  static DefaultStudioRequestBulkhead create(
      AdminAuthBulkhead adminAuthBulkhead, StudioRequestRepository studioRequestRepository) {
    return new DefaultStudioRequestBulkhead(adminAuthBulkhead, studioRequestRepository);
  }

  @Override
  public CreateStudioRequestOutcome createRequest(CreateStudioRequestCommand command) {
    return adminAuthBulkhead.execute(() -> studioRequestRepository.createRequest(command));
  }

  @Override
  public StudioRequestAdminPageResult listAdminRequests(
      UserId actorUserId,
      Optional<StudioRequestStatus> statusFilter,
      int pageSize,
      Optional<String> pageToken) {
    return adminAuthBulkhead.execute(() ->
        studioRequestRepository.listAdminRequests(actorUserId, statusFilter, pageSize, pageToken));
  }

  @Override
  public CancelStudioRequestOutcome cancelRequest(
      UserId actorUserId, StudioRequestId requestId, Instant cancelledAt) {
    return adminAuthBulkhead.execute(
        () -> studioRequestRepository.cancelRequest(actorUserId, requestId, cancelledAt));
  }

  @Override
  public ApproveStudioRequestOutcome approveRequest(ApproveStudioRequestCommand command) {
    return adminAuthBulkhead.execute(() -> studioRequestRepository.approveRequest(command));
  }

  @Override
  public RejectStudioRequestOutcome rejectRequest(RejectStudioRequestCommand command) {
    return adminAuthBulkhead.execute(() -> studioRequestRepository.rejectRequest(command));
  }
}
