package org.larpconnect.tayt.api.studio;

import static com.google.common.base.Preconditions.checkArgument;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;
import org.larpconnect.tayt.common.text.ControlCharacters;

/**
 * Immutable paginated list response payload for {@code GET /api/v1/studioInvites} (AIP-132,
 * AIP-158), matching the closed {@code ListStudioInvitesResponse} schema in {@code openapi.json}.
 *
 * @param studioInvites ordered page of Studio invites sorted newest-first (at most 100 items)
 * @param nextPageToken opaque cursor pagination token for the next page, or {@code ""} when
 *     complete
 */
@Immutable
@JsonPropertyOrder({"studioInvites", "nextPageToken"})
public record ListStudioInvitesResponse(
    ImmutableList<StudioInviteResponse> studioInvites, String nextPageToken) {

  /** Validates page item count, {@code nextPageToken} length bounds, and control-char hygiene. */
  public ListStudioInvitesResponse {
    checkArgument(
        studioInvites.size() <= StudioInvitePageRequest.MAX_PAGE_SIZE,
        "studioInvites must contain at most %s items: %s",
        StudioInvitePageRequest.MAX_PAGE_SIZE,
        studioInvites.size());
    checkArgument(
        nextPageToken.length() <= StudioValidationSupport.MAX_PAGE_TOKEN_LENGTH
            && !ControlCharacters.containsControlChar(nextPageToken),
        "nextPageToken must be at most %s chars without control characters",
        StudioValidationSupport.MAX_PAGE_TOKEN_LENGTH);
  }
}
