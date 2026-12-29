package org.larpconnect.tayt.api.studio;

import com.google.errorprone.annotations.Immutable;

/** Sealed outcome of {@link StudioService#listStudios}. */
@Immutable
public sealed interface ListStudiosResult
    permits ListStudiosResult.Success,
        ListStudiosResult.BadRequest,
        ListStudiosResult.Unauthorized {

  /**
   * Ordered page of Studios retrieved successfully (HTTP 200).
   *
   * @param response ordered page of Studios and nextPageToken
   */
  @Immutable
  record Success(ListStudiosResponse response) implements ListStudiosResult {}

  /**
   * Pagination request failed semantic validation, such as an invalid cursor token (HTTP 400).
   *
   * @param detail human-readable RFC 9457 detail string
   */
  @Immutable
  record BadRequest(String detail) implements ListStudiosResult {
    /** Validates RFC 9457 detail hygiene. */
    public BadRequest {
      StudioValidationSupport.requireSafeProblemDetail(detail);
    }
  }

  /**
   * Caller authentication is missing or invalid (HTTP 401).
   *
   * @param detail human-readable RFC 9457 detail string
   * @param clearCookie whether the HTTP layer should expire a stale session cookie
   */
  @Immutable
  record Unauthorized(String detail, boolean clearCookie) implements ListStudiosResult {
    /** Validates RFC 9457 detail hygiene. */
    public Unauthorized {
      StudioValidationSupport.requireSafeProblemDetail(detail);
    }
  }
}
