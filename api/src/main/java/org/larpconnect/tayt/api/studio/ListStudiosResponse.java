package org.larpconnect.tayt.api.studio;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;
import org.larpconnect.tayt.common.text.ControlCharacters;

/**
 * Immutable paginated list response payload for {@code GET /api/v1/studios} (AIP-132, AIP-158),
 * matching the closed {@code ListStudiosResponse} schema in {@code openapi.json}.
 *
 * @param studios ordered page of Studios (at most 100 items)
 * @param nextPageToken opaque cursor pagination token for the next page, or {@code ""} when
 *     complete
 */
@Immutable
@JsonPropertyOrder({"studios", "nextPageToken"})
public record ListStudiosResponse(ImmutableList<StudioResponse> studios, String nextPageToken) {

  /** Validates page item count, {@code nextPageToken} length bounds, and control-char hygiene. */
  public ListStudiosResponse {
    if (studios.size() > StudioPageRequest.MAX_PAGE_SIZE) {
      throw new IllegalArgumentException(
          "studios must contain at most "
              + StudioPageRequest.MAX_PAGE_SIZE
              + " items: "
              + studios.size());
    }
    if (nextPageToken.length() > StudioValidationSupport.MAX_PAGE_TOKEN_LENGTH
        || ControlCharacters.containsControlChar(nextPageToken)) {
      throw new IllegalArgumentException(
          "nextPageToken must be at most "
              + StudioValidationSupport.MAX_PAGE_TOKEN_LENGTH
              + " chars without control characters");
    }
  }
}
