package org.larpconnect.tayt.database.studio;

import java.time.Instant;
import java.util.Optional;
import org.larpconnect.tayt.common.id.StudioRequestId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.tx.AdminTransactionRunner;
import org.larpconnect.tayt.database.tx.UserRlsTransactionRunner;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Dual-pool repository managing Studio approval requests across {@code @Primary} {@code tayt_user}
 * own-row Row-Level Security reads ({@code mine=true}) and {@code @AdminDatabase} submission,
 * cross-table {@code tayt_admin.reserved_studio_aliases} management, moderation queue listing,
 * requester cancellation, unconditional approval, and dual-reason rejection.
 */
public interface StudioRequestRepository {
  /**
   * Creates the default {@link StudioRequestRepository} backed by administration and userland
   * {@link JdbcClient} and transaction runner beans.
   *
   * @param adminJdbcClient {@code tayt_admin} {@link JdbcClient}
   * @param adminTransactionRunner {@code tayt_admin} transaction runner
   * @param userJdbcClient primary {@code tayt_user} {@link JdbcClient}
   * @param userRlsTransactionRunner {@code tayt_user} RLS transaction runner
   * @return configured {@link StudioRequestRepository}
   */
  static StudioRequestRepository create(
      JdbcClient adminJdbcClient,
      AdminTransactionRunner adminTransactionRunner,
      JdbcClient userJdbcClient,
      UserRlsTransactionRunner userRlsTransactionRunner) {
    return DefaultStudioRequestRepository.create(
        adminJdbcClient, adminTransactionRunner, userJdbcClient, userRlsTransactionRunner);
  }

  /**
   * Lists the authenticated User's own Studio requests ({@code mine=true}) exclusively over the
   * {@code @Primary} {@code tayt_user} RLS pool ordered newest-first ({@code created_at DESC, id
   * DESC}) with optional {@link StudioRequestStatus} filtering and filter-bound Base64URL keyset
   * pagination.
   *
   * <p>Never queries {@code reserved_studio_aliases}, {@code studio_request_approval_actors},
   * {@code studio_request_rejection_actors}, or {@code studio_request_private_rejection_reasons}.
   *
   * @param viewerUserId internal UUIDv7 identifier of the authenticated requesting User
   * @param statusFilter optional {@link StudioRequestStatus} filter
   * @param pageSize requested page size in the inclusive range {@code 1..100}
   * @param pageToken optional filter-bound Base64URL cursor token from a prior page
   * @return {@link StudioRequestOwnPageResult.Page} or {@link
   *     StudioRequestOwnPageResult.InvalidPageToken}
   */
  StudioRequestOwnPageResult listOwnRequests(
      UserId viewerUserId,
      Optional<StudioRequestStatus> statusFilter,
      int pageSize,
      Optional<String> pageToken);

  /**
   * Atomically submits a {@code PENDING} Studio request on {@code @AdminDatabase} after locking the
   * acting User row ({@code FOR NO KEY UPDATE}), verifying {@link
   * StudioCreationMode#ADMIN_APPROVAL}, rejecting Instance Admins and un-onboarded Users, enforcing
   * {@code openRequestCount < maxOpenRequestsPerUser} and {@code ownedStudioCount +
   * openRequestCount < maxOwnedStudiosPerUser}, and claiming {@code
   * tayt_admin.reserved_studio_aliases}.
   *
   * @param command immutable validated Studio request submission command
   * @return sealed {@link CreateStudioRequestOutcome}
   */
  CreateStudioRequestOutcome createRequest(CreateStudioRequestCommand command);

  /**
   * Verifies transactional {@code tayt_admin.instance_admins} membership before cursor decoding and
   * lists the global Studio request moderation queue ({@code mine=false}) on {@code @AdminDatabase}
   * ordered newest-first ({@code created_at DESC, id DESC}) with requester identity/email,
   * deciding-admin attribution, {@code sharedReason}, and {@code privateReason}.
   *
   * @param actorUserId internal UUIDv7 identifier of the calling User
   * @param statusFilter optional {@link StudioRequestStatus} filter
   * @param pageSize requested page size in the inclusive range {@code 1..100}
   * @param pageToken optional filter-bound Base64URL cursor token from a prior page
   * @return {@link StudioRequestAdminPageResult.Page}, {@link
   *     StudioRequestAdminPageResult.InvalidPageToken}, or {@link
   *     StudioRequestAdminPageResult.NotInstanceAdmin}
   */
  StudioRequestAdminPageResult listAdminRequests(
      UserId actorUserId,
      Optional<StudioRequestStatus> statusFilter,
      int pageSize,
      Optional<String> pageToken);

  /**
   * Atomically cancels a {@code PENDING} Studio request on {@code @AdminDatabase} after locking
   * {@code tayt_admin.studio_requests} ({@code FOR NO KEY UPDATE}), verifying {@code
   * requested_by_user_id == actorUserId}, deleting {@code studio_request_open_aliases} and {@code
   * reserved_studio_aliases} to release the alias immediately, and recording {@code
   * studio_request_cancellations}.
   *
   * @param actorUserId internal UUIDv7 identifier of the acting User
   * @param requestId RFC 9562 UUIDv7 identifier of the Studio request to cancel
   * @param cancelledAt UTC cancellation timestamp
   * @return sealed {@link CancelStudioRequestOutcome}
   */
  CancelStudioRequestOutcome cancelRequest(
      UserId actorUserId, StudioRequestId requestId, Instant cancelledAt);

  /**
   * Verifies transactional {@code tayt_admin.instance_admins} membership, locks {@code
   * tayt_admin.studio_requests} ({@code FOR NO KEY UPDATE}), verifies {@code PENDING}, and
   * unconditionally materializes a live {@code tayt_user.studios} row (transferring the existing
   * {@code tayt_admin.reserved_studio_aliases} reservation without deletion, copying any {@code
   * studio_request_descriptions}, and granting initial {@code tayt_user.studio_admins} ownership to
   * {@code requested_by_user_id}) alongside {@code studio_request_approvals} and {@code
   * studio_request_approval_actors}.
   *
   * @param command immutable validated approval command
   * @return sealed {@link ApproveStudioRequestOutcome}
   */
  ApproveStudioRequestOutcome approveRequest(ApproveStudioRequestCommand command);

  /**
   * Verifies transactional {@code tayt_admin.instance_admins} membership, locks {@code
   * tayt_admin.studio_requests} ({@code FOR NO KEY UPDATE}), verifies {@code PENDING}, deletes
   * {@code studio_request_open_aliases} and {@code reserved_studio_aliases} to release the alias
   * immediately, and records {@code studio_request_rejections}, {@code
   * studio_request_rejection_actors}, and optional shared/private rejection reason rows.
   *
   * @param command immutable validated rejection command
   * @return sealed {@link RejectStudioRequestOutcome}
   */
  RejectStudioRequestOutcome rejectRequest(RejectStudioRequestCommand command);
}
