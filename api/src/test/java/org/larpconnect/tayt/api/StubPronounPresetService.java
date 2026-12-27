package org.larpconnect.tayt.api;

import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.api.profile.GetPronounPresetResult;
import org.larpconnect.tayt.api.profile.ListPronounPresetsResult;
import org.larpconnect.tayt.api.profile.PronounPresetPageRequest;
import org.larpconnect.tayt.api.profile.PronounPresetService;
import org.larpconnect.tayt.common.id.EntityId;

final class StubPronounPresetService implements PronounPresetService {
  private static final String UNAUTHORIZED_DETAIL = "Authentication required.";

  @Override
  public ListPronounPresetsResult listPronounPresets(
      @Nullable String rawSessionToken, PronounPresetPageRequest pageRequest) {
    return new ListPronounPresetsResult.Unauthorized(UNAUTHORIZED_DETAIL, false);
  }

  @Override
  public GetPronounPresetResult fetchPronounPreset(
      @Nullable String rawSessionToken, EntityId pronounPresetId) {
    return new GetPronounPresetResult.Unauthorized(UNAUTHORIZED_DETAIL, false);
  }
}
