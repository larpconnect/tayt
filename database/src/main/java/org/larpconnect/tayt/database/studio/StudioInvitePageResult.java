package org.larpconnect.tayt.database.studio;

import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;
import java.util.Optional;

/**
 * Exhaustive sealed outcome of cursor-paginated administrative Studio invite listing executed by
 * {@link StudioInviteRepository#listInvites}.
 */
@Immutable
public sealed interface StudioInvitePageResult
    permits StudioInvitePageResult.Page,
        StudioInvitePageResult.InvalidPageToken,
        StudioInvitePageResult.Forbidden {
  /**
   * Ordered newest-first page of Studio invites and an optional next-page cursor token.
   *
   * @param invites immutable page of invites ordered by {@code (created_at DESC, id DESC)}
   * @param nextPageToken opaque Base64URL cursor for the next page, or empty when complete
   */
  @Immutable
  record Page(ImmutableList<StudioInviteRecord> invites, Optional<String> nextPageToken)
      implements StudioInvitePageResult {
    /** Validates that any present {@code nextPageToken} is non-blank without control characters. */
    public Page {
      nextPageToken = nextPageToken.map(StudioDatabaseSupport::requireNonBlankPageToken);
    }
  }

  /** Indicates that the caller-supplied {@code pageToken} is malformed or unsupported. */
  @Immutable
  record InvalidPageToken() implements StudioInvitePageResult {}

  /** The acting User does not hold an active {@code tayt_admin.instance_admins} grant. */
  @Immutable
  record Forbidden() implements StudioInvitePageResult {}
}
