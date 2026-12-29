package org.larpconnect.tayt.api.studio;

import static com.google.common.base.Preconditions.checkArgument;

import com.google.errorprone.annotations.Immutable;
import java.util.Optional;

/**
 * Validated AIP-158 query parameters for {@code GET /api/v1/studios}.
 *
 * @param mineOnly when {@code true}, return only Studios where the caller is a Studio Admin
 * @param pageSize effective page size in the inclusive range {@code 1..100} (default {@code 20})
 * @param pageToken optional opaque cursor pagination token returned by a previous page
 */
@Immutable
public record StudioPageRequest(boolean mineOnly, int pageSize, Optional<String> pageToken) {
  /** Default AIP-132 page size when {@code pageSize} is omitted. */
  public static final int DEFAULT_PAGE_SIZE = 20;

  /** Maximum AIP-132 page size permitted for {@code GET /api/v1/studios}. */
  public static final int MAX_PAGE_SIZE = 100;

  /** Validates page size bounds and opaque {@code pageToken} hygiene. */
  public StudioPageRequest {
    checkArgument(
        pageSize >= 1 && pageSize <= MAX_PAGE_SIZE,
        "pageSize must be between 1 and %s: %s",
        MAX_PAGE_SIZE,
        pageSize);
    pageToken.ifPresent(StudioValidationSupport::requireOpaquePageToken);
  }
}
