package org.larpconnect.tayt.database.studio;

import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;
import java.util.Optional;

/**
 * Exhaustive sealed outcome of cursor-paginated Instance Admin ({@code mine=false}) Studio request
 * moderation queue listing executed on {@code @AdminDatabase} by {@link
 * StudioRequestRepository#listAdminRequests}.
 */
@Immutable
public sealed interface StudioRequestAdminPageResult
    permits StudioRequestAdminPageResult.Page,
        StudioRequestAdminPageResult.InvalidPageToken,
        StudioRequestAdminPageResult.NotInstanceAdmin {

  /**
   * Ordered newest-first page of admin-scoped Studio requests and an optional filter-bound
   * next-page cursor token.
   *
   * @param requests immutable page of admin-enriched Studio requests ordered by {@code (created_at
   *     DESC, id DESC)}
   * @param nextPageToken opaque filter-bound Base64URL cursor for the next page, or empty when
   *     complete
   */
  @Immutable
  record Page(ImmutableList<AdminStudioRequestRecord> requests, Optional<String> nextPageToken)
      implements StudioRequestAdminPageResult {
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
  record InvalidPageToken() implements StudioRequestAdminPageResult {}

  /** The acting User does not hold an active {@code tayt_admin.instance_admins} grant. */
  @Immutable
  record NotInstanceAdmin() implements StudioRequestAdminPageResult {}
}
