package org.larpconnect.tayt.api.studio;

import com.google.errorprone.annotations.Immutable;

/** Sealed outcome of {@link StudioRequestService#approveStudioRequest}. */
@Immutable
public sealed interface ApproveStudioRequestResult
    permits ApproveStudioRequestResult.Approved,
        ApproveStudioRequestResult.Unauthorized,
        ApproveStudioRequestResult.Forbidden,
        ApproveStudioRequestResult.NotFound,
        ApproveStudioRequestResult.Conflict {

  /**
   * Studio request unconditionally approved into an active Studio (HTTP 200 OK).
   *
   * @param studioRequest admin-scoped {@link StudioRequest} in {@code APPROVED} state
   */
  @Immutable
  record Approved(StudioRequest studioRequest) implements ApproveStudioRequestResult {}

  /**
   * Caller authentication is missing or invalid (HTTP 401).
   *
   * @param detail human-readable RFC 9457 detail string
   * @param clearCookie whether the HTTP layer should expire a stale session cookie
   */
  @Immutable
  record Unauthorized(String detail, boolean clearCookie) implements ApproveStudioRequestResult {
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
  record Forbidden(String detail) implements ApproveStudioRequestResult {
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
  record NotFound(String detail) implements ApproveStudioRequestResult {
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
  record Conflict(String detail) implements ApproveStudioRequestResult {
    /** Validates RFC 9457 detail hygiene. */
    public Conflict {
      StudioValidationSupport.requireSafeProblemDetail(detail);
    }
  }
}
