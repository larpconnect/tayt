package org.larpconnect.tayt.api;

import com.google.common.collect.ImmutableList;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.api.studio.CreateStudioCommand;
import org.larpconnect.tayt.api.studio.CreateStudioResult;
import org.larpconnect.tayt.api.studio.GetStudioResult;
import org.larpconnect.tayt.api.studio.ListStudiosResponse;
import org.larpconnect.tayt.api.studio.ListStudiosResult;
import org.larpconnect.tayt.api.studio.StudioPageRequest;
import org.larpconnect.tayt.api.studio.StudioResourceTarget;
import org.larpconnect.tayt.api.studio.StudioService;

final class StubStudioService implements StudioService {
  @Override
  public CreateStudioResult createStudio(
      TaytAuthenticatedPrincipal principal, CreateStudioCommand command) {
    return new CreateStudioResult.Forbidden("Studio creation disabled.");
  }

  @Override
  public ListStudiosResult listStudios(
      TaytAuthenticatedPrincipal principal, StudioPageRequest pageRequest) {
    return new ListStudiosResult.Success(new ListStudiosResponse(ImmutableList.of(), ""));
  }

  @Override
  public GetStudioResult fetchStudio(
      TaytAuthenticatedPrincipal principal, StudioResourceTarget target) {
    return new GetStudioResult.NotFound("Studio not found.");
  }
}
