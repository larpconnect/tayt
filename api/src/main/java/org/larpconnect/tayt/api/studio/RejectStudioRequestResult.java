package org.larpconnect.tayt.api.studio;

import com.google.errorprone.annotations.Immutable;

/** Sealed outcome of {@link StudioRequestService#rejectStudioRequest}. */
@Immutable
public sealed interface RejectStudioRequestResult
    permits RejectStudioRequestResult.Rejected,
        RejectStudioRequestResult.BadRequest,
        RejectStudioRequestResult.Unauthorized,
        RejectStudioRequestResult.Forbidden,
        RejectStudioRequestResult.NotFound,
        RejectStudioRequestResult.Conflict {

  /**
   * Studio request rejected and reserved {@code StudioAlias} released (HTTP 200 OK).
   *
   * @param studioRequest admin-scoped {@link StudioRequest} in {@code REJECTED} state
   */
  @Immutable
  record Rejected(StudioRequest studioRequest) implements RejectStudioRequestResult {}

  /**
   * Rejection request failed semantic validation (HTTP 400).
   *
   * @param detail human-readable RFC 9457 detail string
   */
  @Immutable
  record BadRequest(String detail) implements RejectStudioRequestResult {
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
  record Unauthorized(String detail, boolean clearCookie) implements RejectStudioRequestResult {
    /** Validates RFC 9457 detail hygiene. */
    public Unauthorized {
      StudioValidationSupport.requireSafeProblemDetail(detail);
    }
  }

  /**
   * Caller is not an Instance Admin (HTTP 403).
   *
   * @param detail human-readable RFC 9457 detail string
   */
  @Immutable
  record Forbidden(String detail) implements RejectStudioRequestResult {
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
  record NotFound(String detail) implements RejectStudioRequestResult {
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
  record Conflict(String detail) implements RejectStudioRequestResult {
    /** Validates RFC 9457 detail hygiene. */
    public Conflict {
      StudioValidationSupport.requireSafeProblemDetail(detail);
    }
  }
}
