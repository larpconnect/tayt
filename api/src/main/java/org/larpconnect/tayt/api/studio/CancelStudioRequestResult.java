package org.larpconnect.tayt.api.studio;

import com.google.errorprone.annotations.Immutable;

/** Sealed outcome of {@link StudioRequestService#cancelStudioRequest}. */
@Immutable
public sealed interface CancelStudioRequestResult
    permits CancelStudioRequestResult.Cancelled,
        CancelStudioRequestResult.Unauthorized,
        CancelStudioRequestResult.Forbidden,
        CancelStudioRequestResult.NotFound,
        CancelStudioRequestResult.Conflict {

  /**
   * Studio request cancelled by its requester, releasing the reserved {@code StudioAlias} (HTTP 200
   * OK).
   *
   * @param studioRequest requester-scoped {@link StudioRequest} in {@code CANCELLED} state
   */
  @Immutable
  record Cancelled(StudioRequest studioRequest) implements CancelStudioRequestResult {}

  /**
   * Caller authentication is missing or invalid (HTTP 401).
   *
   * @param detail human-readable RFC 9457 detail string
   * @param clearCookie whether the HTTP layer should expire a stale session cookie
   */
  @Immutable
  record Unauthorized(String detail, boolean clearCookie) implements CancelStudioRequestResult {
    /** Validates RFC 9457 detail hygiene. */
    public Unauthorized {
      StudioValidationSupport.requireSafeProblemDetail(detail);
    }
  }

  /**
   * Caller is not the requesting User who submitted this Studio request (HTTP 403).
   *
   * @param detail human-readable RFC 9457 detail string
   */
  @Immutable
  record Forbidden(String detail) implements CancelStudioRequestResult {
    /** Validates RFC 9457 detail hygiene. */
    public Forbidden {
      StudioValidationSupport.requireSafeProblemDetail(detail);
    }
  }

  /**
   * Studio request identifier was not found (HTTP 404).
   *
   * @param detail human-readable RFC 9457 detail string
   */
  @Immutable
  record NotFound(String detail) implements CancelStudioRequestResult {
    /** Validates RFC 9457 detail hygiene. */
    public NotFound {
      StudioValidationSupport.requireSafeProblemDetail(detail);
    }
  }

  /**
   * Studio request is already in a terminal state ({@code APPROVED}, {@code REJECTED}, or {@code
   * CANCELLED}) (HTTP 409).
   *
   * @param detail human-readable RFC 9457 detail string
   */
  @Immutable
  record Conflict(String detail) implements CancelStudioRequestResult {
    /** Validates RFC 9457 detail hygiene. */
    public Conflict {
      StudioValidationSupport.requireSafeProblemDetail(detail);
    }
  }
}
