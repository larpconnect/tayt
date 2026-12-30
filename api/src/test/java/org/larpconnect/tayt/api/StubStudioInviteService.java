package org.larpconnect.tayt.api;

import com.google.common.collect.ImmutableList;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.api.studio.CreateStudioInviteCommand;
import org.larpconnect.tayt.api.studio.CreateStudioInviteResult;
import org.larpconnect.tayt.api.studio.InspectStudioInviteCommand;
import org.larpconnect.tayt.api.studio.InspectStudioInviteResponse;
import org.larpconnect.tayt.api.studio.InspectStudioInviteResult;
import org.larpconnect.tayt.api.studio.ListStudioInvitesResponse;
import org.larpconnect.tayt.api.studio.ListStudioInvitesResult;
import org.larpconnect.tayt.api.studio.RevokeStudioInviteResult;
import org.larpconnect.tayt.api.studio.StudioInviteInspectionStatus;
import org.larpconnect.tayt.api.studio.StudioInvitePageRequest;
import org.larpconnect.tayt.api.studio.StudioInviteService;
import org.larpconnect.tayt.common.id.StudioInviteId;

final class StubStudioInviteService implements StudioInviteService {
  @Override
  public CreateStudioInviteResult createStudioInvite(
      TaytAuthenticatedPrincipal principal, CreateStudioInviteCommand command) {
    return new CreateStudioInviteResult.Forbidden("Instance Admin access required.");
  }

  @Override
  public ListStudioInvitesResult listStudioInvites(
      TaytAuthenticatedPrincipal principal, StudioInvitePageRequest pageRequest) {
    return new ListStudioInvitesResult.Success(
        new ListStudioInvitesResponse(ImmutableList.of(), ""));
  }

  @Override
  public RevokeStudioInviteResult revokeStudioInvite(
      TaytAuthenticatedPrincipal principal, StudioInviteId studioInviteId) {
    return new RevokeStudioInviteResult.NotFound("Studio invite not found.");
  }

  @Override
  public InspectStudioInviteResult inspectStudioInvite(
      TaytAuthenticatedPrincipal principal, InspectStudioInviteCommand command) {
    return new InspectStudioInviteResult.Inspected(
        new InspectStudioInviteResponse(StudioInviteInspectionStatus.INVALID_TOKEN, null));
  }
}
