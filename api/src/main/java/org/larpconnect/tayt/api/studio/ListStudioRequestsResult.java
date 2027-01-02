package org.larpconnect.tayt.api.studio;

import com.google.errorprone.annotations.Immutable;

/** Sealed outcome of {@link StudioRequestService#listStudioRequests}. */
@Immutable
public sealed interface ListStudioRequestsResult
    permits ListStudioRequestsResult.Success,
        ListStudioRequestsResult.BadRequest,
        ListStudioRequestsResult.Unauthorized,
        ListStudioRequestsResult.Forbidden {

  /**
   * Paginated list of Studio requests fetched successfully (HTTP 200 OK).
   *
   * @param response ordered page of Studio requests and optional cursor token
   */
  @Immutable
  record Success(ListStudioRequestsResponse response) implements ListStudioRequestsResult {}

  /**
   * Pagination or filter query parameter failed semantic validation, including filter-mismatched
   * {@code pageToken} cursors (HTTP 400).
   *
   * @param detail human-readable RFC 9457 detail string
   */
  @Immutable
  record BadRequest(String detail) implements ListStudioRequestsResult {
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
  record Unauthorized(String detail, boolean clearCookie) implements ListStudioRequestsResult {
    /** Validates RFC 9457 detail hygiene. */
    public Unauthorized {
      StudioValidationSupport.requireSafeProblemDetail(detail);
    }
  }

  /**
   * Caller requested {@code mine=false} without Instance Admin privileges (HTTP 403).
   *
   * @param detail human-readable RFC 9457 detail string
   */
  @Immutable
  record Forbidden(String detail) implements ListStudioRequestsResult {
    /** Validates RFC 9457 detail hygiene. */
    public Forbidden {
      StudioValidationSupport.requireSafeProblemDetail(detail);
    }
  }
}
