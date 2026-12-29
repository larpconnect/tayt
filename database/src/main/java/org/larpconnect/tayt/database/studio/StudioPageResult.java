package org.larpconnect.tayt.database.studio;

import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;
import java.util.Optional;

/**
 * Exhaustive sealed outcome of cursor-paginated Studio listing executed by {@link
 * StudioRepository#listStudios}.
 */
@Immutable
public sealed interface StudioPageResult
    permits StudioPageResult.Page, StudioPageResult.InvalidPageToken {
  /**
   * Ordered page of visible Studios and an optional next-page cursor token.
   *
   * @param studios immutable page of Studios ordered by {@code (created_at ASC, public_id ASC)}
   * @param nextPageToken opaque Base64URL cursor for the next page, or empty when complete
   */
  @Immutable
  record Page(ImmutableList<StudioRecord> studios, Optional<String> nextPageToken)
      implements StudioPageResult {
    /** Validates that any present {@code nextPageToken} is non-blank. */
    public Page {
      nextPageToken = nextPageToken.map(StudioDatabaseSupport::requireNonBlankPageToken);
    }
  }

  /** Indicates that the caller-supplied {@code pageToken} is malformed or unsupported. */
  @Immutable
  record InvalidPageToken() implements StudioPageResult {}
}
