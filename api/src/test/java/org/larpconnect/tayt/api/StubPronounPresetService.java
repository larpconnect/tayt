package org.larpconnect.tayt.api;

import com.google.common.collect.ImmutableList;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.api.profile.GetPronounPresetResult;
import org.larpconnect.tayt.api.profile.ListPronounPresetsResponse;
import org.larpconnect.tayt.api.profile.ListPronounPresetsResult;
import org.larpconnect.tayt.api.profile.PronounPresetPageRequest;
import org.larpconnect.tayt.api.profile.PronounPresetService;
import org.larpconnect.tayt.common.id.EntityId;

final class StubPronounPresetService implements PronounPresetService {
  @Override
  public ListPronounPresetsResult listPronounPresets(
      TaytAuthenticatedPrincipal principal, PronounPresetPageRequest pageRequest) {
    return new ListPronounPresetsResult.Success(
        new ListPronounPresetsResponse(ImmutableList.of(), ""));
  }

  @Override
  public GetPronounPresetResult fetchPronounPreset(
      TaytAuthenticatedPrincipal principal, EntityId pronounPresetId) {
    return new GetPronounPresetResult.NotFound("Preset not found.");
  }
}
