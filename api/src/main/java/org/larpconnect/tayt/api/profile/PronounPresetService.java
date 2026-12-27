package org.larpconnect.tayt.api.profile;

import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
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
      TaytAuthenticatedPrincipal principal, PronounPresetPageRequest pageRequest);

  /** Retrieves a single curated pronoun preset by its RFC 9562 UUIDv7 identifier. */
  GetPronounPresetResult fetchPronounPreset(
      TaytAuthenticatedPrincipal principal, EntityId pronounPresetId);
}
