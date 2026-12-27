package org.larpconnect.tayt.api.profile;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;
import org.larpconnect.tayt.common.text.ControlCharacters;

/**
 * Immutable paginated list response payload for {@code GET /api/v1/pronounPresets} (AIP-132,
 * AIP-158), matching the closed {@code ListPronounPresetsResponse} schema in {@code openapi.json}.
 *
 * @param pronounPresets ordered page of curated pronoun presets (at most 100 items)
 * @param nextPageToken opaque pagination token for the next page, or {@code ""} when complete
 */
@Immutable
@JsonPropertyOrder({"pronounPresets", "nextPageToken"})
public record ListPronounPresetsResponse(
    ImmutableList<PronounPresetResponse> pronounPresets, String nextPageToken) {

  /** Validates page item count, {@code nextPageToken} length bounds, and control-char hygiene. */
  public ListPronounPresetsResponse {
    if (pronounPresets.size() > PronounPresetPageRequest.MAX_PAGE_SIZE) {
      throw new IllegalArgumentException(
          "pronounPresets must contain at most "
              + PronounPresetPageRequest.MAX_PAGE_SIZE
              + " items: "
              + pronounPresets.size());
    }
    if (nextPageToken.length() > ProfileValidationSupport.MAX_PAGE_TOKEN_LENGTH
        || ControlCharacters.containsControlChar(nextPageToken)) {
      throw new IllegalArgumentException(
          "nextPageToken must be at most "
              + ProfileValidationSupport.MAX_PAGE_TOKEN_LENGTH
              + " chars without control characters");
    }
  }
}
