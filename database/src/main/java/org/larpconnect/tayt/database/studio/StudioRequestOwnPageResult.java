package org.larpconnect.tayt.database.studio;

import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;
import java.util.Optional;

/**
 * Exhaustive sealed outcome of cursor-paginated requester-owned ({@code mine=true}) Studio request
 * listing executed on {@code @Primary} {@code tayt_user} RLS by {@link
 * StudioRequestRepository#listOwnRequests}.
 */
@Immutable
public sealed interface StudioRequestOwnPageResult
    permits StudioRequestOwnPageResult.Page, StudioRequestOwnPageResult.InvalidPageToken {

  /**
   * Ordered newest-first page of requester-scoped Studio requests and an optional filter-bound
   * next-page cursor token.
   *
   * @param requests immutable page of requester-owned Studio requests ordered by {@code (created_at
   *     DESC, id DESC)}
   * @param nextPageToken opaque filter-bound Base64URL cursor for the next page, or empty when
   *     complete
   */
  @Immutable
  record Page(ImmutableList<StudioRequestRecord> requests, Optional<String> nextPageToken)
      implements StudioRequestOwnPageResult {
    /** Validates that any present {@code nextPageToken} is non-blank without control characters. */
    public Page {
      nextPageToken = nextPageToken.map(StudioDatabaseSupport::requireNonBlankPageToken);
    }
  }

  /**
   * Indicates that the caller-supplied {@code pageToken} is malformed, non-canonical, or bound to a
   * different {@code {mine, state}} filter.
   */
  @Immutable
  record InvalidPageToken() implements StudioRequestOwnPageResult {}
}
