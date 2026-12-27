package org.larpconnect.tayt.api.profile;

import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.common.id.EntityId;

/**
 * Port interface consumed by {@link PronounPresetController} and implemented in {@code :server} for
 * Google AIP-aligned {@code /api/v1/pronounPresets} collection operations.
 */
public interface PronounPresetService {
  /**
   * Lists curated pronoun presets in deterministic {@code sort_order} using AIP-158 pagination for
   * an authenticated caller.
   */
  ListPronounPresetsResult listPronounPresets(
      @Nullable String rawSessionToken, PronounPresetPageRequest pageRequest);

  /** Retrieves a single curated pronoun preset by its RFC 9562 UUIDv7 identifier. */
  GetPronounPresetResult fetchPronounPreset(
      @Nullable String rawSessionToken, EntityId pronounPresetId);
}
