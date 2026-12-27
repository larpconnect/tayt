package org.larpconnect.tayt.api.profile;

import com.google.errorprone.annotations.Immutable;

/** Sealed outcome of {@link PronounPresetService#listPronounPresets}. */
@Immutable
public sealed interface ListPronounPresetsResult
    permits ListPronounPresetsResult.Success, ListPronounPresetsResult.BadRequest {

  /**
   * Page of curated pronoun presets retrieved successfully (HTTP 200).
   *
   * @param response ordered page of presets and nextPageToken
   */
  @Immutable
  record Success(ListPronounPresetsResponse response) implements ListPronounPresetsResult {}

  /**
   * Pagination request failed semantic validation (HTTP 400).
   *
   * @param detail human-readable RFC 9457 detail string
   */
  @Immutable
  record BadRequest(String detail) implements ListPronounPresetsResult {
    /** Validates RFC 9457 detail hygiene. */
    public BadRequest {
      ProfileValidationSupport.requireSafeProblemDetail(detail);
    }
  }
}
