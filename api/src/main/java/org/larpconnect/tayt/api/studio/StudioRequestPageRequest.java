package org.larpconnect.tayt.api.studio;

import static com.google.common.base.Preconditions.checkArgument;

import com.google.errorprone.annotations.Immutable;
import java.util.Optional;

/**
 * Validated pagination and filter query parameters for {@code GET /api/v1/studioRequests} (AIP-132,
 * AIP-158).
 *
 * @param mineOnly {@code true} to list only the authenticated caller's own Studio requests on
 *     {@code @Primary} {@code tayt_user} RLS; {@code false} to list the Instance Admin moderation
 *     queue on {@code @AdminDatabase}
 * @param state optional lifecycle state filter ({@code PENDING}, {@code APPROVED}, {@code
 *     REJECTED}, or {@code CANCELLED})
 * @param pageSize requested page size in the inclusive range {@code 1..100} (default {@code 20})
 * @param pageToken optional opaque filter-bound cursor pagination token
 */
@Immutable
public record StudioRequestPageRequest(
    boolean mineOnly,
    Optional<StudioRequestState> state,
    int pageSize,
    Optional<String> pageToken) {
  /** Default page size applied when {@code pageSize} is omitted. */
  public static final int DEFAULT_PAGE_SIZE = 20;

  /** Maximum allowed page size for {@code GET /api/v1/studioRequests}. */
  public static final int MAX_PAGE_SIZE = 100;

  /** Validates page size bounds and optional opaque cursor token hygiene. */
  public StudioRequestPageRequest {
    checkArgument(
        pageSize >= 1 && pageSize <= MAX_PAGE_SIZE,
        "pageSize must be between 1 and %s: %s",
        MAX_PAGE_SIZE,
        pageSize);
    pageToken.ifPresent(StudioValidationSupport::requireOpaquePageToken);
  }
}
