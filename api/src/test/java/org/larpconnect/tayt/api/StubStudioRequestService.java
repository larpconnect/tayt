package org.larpconnect.tayt.api;

import com.google.common.collect.ImmutableList;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.api.studio.ApproveStudioRequestResult;
import org.larpconnect.tayt.api.studio.CancelStudioRequestResult;
import org.larpconnect.tayt.api.studio.CreateStudioRequestCommand;
import org.larpconnect.tayt.api.studio.CreateStudioRequestResult;
import org.larpconnect.tayt.api.studio.ListStudioRequestsResponse;
import org.larpconnect.tayt.api.studio.ListStudioRequestsResult;
import org.larpconnect.tayt.api.studio.RejectStudioRequestCommand;
import org.larpconnect.tayt.api.studio.RejectStudioRequestResult;
import org.larpconnect.tayt.api.studio.StudioRequestPageRequest;
import org.larpconnect.tayt.api.studio.StudioRequestService;
import org.larpconnect.tayt.common.id.StudioRequestId;

final class StubStudioRequestService implements StudioRequestService {
  @Override
  public CreateStudioRequestResult createStudioRequest(
      TaytAuthenticatedPrincipal principal, CreateStudioRequestCommand command) {
    return new CreateStudioRequestResult.Forbidden("Studio requests disabled.");
  }

  @Override
  public ListStudioRequestsResult listStudioRequests(
      TaytAuthenticatedPrincipal principal, StudioRequestPageRequest pageRequest) {
    return new ListStudioRequestsResult.Success(
        new ListStudioRequestsResponse(ImmutableList.of(), null));
  }

  @Override
  public CancelStudioRequestResult cancelStudioRequest(
      TaytAuthenticatedPrincipal principal, StudioRequestId studioRequestId) {
    return new CancelStudioRequestResult.NotFound("Studio request not found.");
  }

  @Override
  public ApproveStudioRequestResult approveStudioRequest(
      TaytAuthenticatedPrincipal principal, StudioRequestId studioRequestId) {
    return new ApproveStudioRequestResult.Forbidden("Instance Admin access required.");
  }

  @Override
  public RejectStudioRequestResult rejectStudioRequest(
      TaytAuthenticatedPrincipal principal,
      StudioRequestId studioRequestId,
      RejectStudioRequestCommand command) {
    return new RejectStudioRequestResult.Forbidden("Instance Admin access required.");
  }
}
