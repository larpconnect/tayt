package org.larpconnect.tayt.api.studio;

import static com.google.common.base.Preconditions.checkArgument;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.google.common.base.Strings;
import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;
import org.jspecify.annotations.Nullable;

/**
 * Immutable paginated list response payload for {@code GET /api/v1/studioRequests} (AIP-132,
 * AIP-158), matching the closed {@code ListStudioRequestsResponse} schema in {@code openapi.json}.
 *
 * @param studioRequests ordered page of Studio requests sorted newest-first (at most 100 items)
 * @param nextPageToken optional opaque filter-bound cursor pagination token for the next page;
 *     omitted from JSON when {@code null} (or normalized to {@code null} when empty)
 */
@Immutable
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"studioRequests", "nextPageToken"})
public record ListStudioRequestsResponse(
    ImmutableList<StudioRequest> studioRequests, @Nullable String nextPageToken) {

  /** Validates page item count and optional {@code nextPageToken} hygiene. */
  public ListStudioRequestsResponse {
    checkArgument(
        studioRequests.size() <= StudioRequestPageRequest.MAX_PAGE_SIZE,
        "studioRequests must contain at most %s items: %s",
        StudioRequestPageRequest.MAX_PAGE_SIZE,
        studioRequests.size());
    nextPageToken = Strings.emptyToNull(nextPageToken);
    if (nextPageToken != null) {
      StudioValidationSupport.requireOpaquePageToken(nextPageToken);
    }
  }
}
