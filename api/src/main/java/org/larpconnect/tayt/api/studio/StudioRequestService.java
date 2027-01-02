package org.larpconnect.tayt.api.studio;

import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.common.id.StudioRequestId;

/**
 * Port interface decoupling the {@code :api} {@code /api/v1/studioRequests*} endpoints from {@code
 * :server} registration-mode policy enforcement, concurrency bulkheads, and {@code :database}
 * dual-pool repositories.
 */
public interface StudioRequestService {
  /**
   * Submits a new Studio approval request in {@code ADMIN_APPROVAL} mode for an onboarded
   * non-Instance Admin User, enforcing open-request and combined ownership caps and reserving the
   * requested {@code StudioAlias} cross-table.
   */
  CreateStudioRequestResult createStudioRequest(
      TaytAuthenticatedPrincipal principal, CreateStudioRequestCommand command);

  /**
   * Lists either the caller's own Studio requests ({@code mineOnly == true}, on {@code @Primary}
   * {@code tayt_user} RLS omitting admin-only moderation fields) or the global Instance Admin
   * moderation queue ({@code mineOnly == false}, on {@code @AdminDatabase}) newest-first with
   * optional state filtering and AIP-158 cursor pagination.
   */
  ListStudioRequestsResult listStudioRequests(
      TaytAuthenticatedPrincipal principal, StudioRequestPageRequest pageRequest);

  /**
   * Cancels the caller's own {@code PENDING} Studio request, releasing its reserved {@code
   * StudioAlias} and open-request quota slot.
   */
  CancelStudioRequestResult cancelStudioRequest(
      TaytAuthenticatedPrincipal principal, StudioRequestId studioRequestId);

  /**
   * Unconditionally approves a {@code PENDING} Studio request for an Instance Admin, materializing
   * an active Studio and transferring the reserved {@code StudioAlias}.
   */
  ApproveStudioRequestResult approveStudioRequest(
      TaytAuthenticatedPrincipal principal, StudioRequestId studioRequestId);

  /**
   * Rejects a {@code PENDING} Studio request for an Instance Admin with optional requester-visible
   * {@code sharedReason} and admin-only {@code privateReason}, releasing the reserved {@code
   * StudioAlias}.
   */
  RejectStudioRequestResult rejectStudioRequest(
      TaytAuthenticatedPrincipal principal,
      StudioRequestId studioRequestId,
      RejectStudioRequestCommand command);
}
