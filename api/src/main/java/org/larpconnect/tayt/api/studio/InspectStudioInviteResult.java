package org.larpconnect.tayt.api.studio;

import com.google.errorprone.annotations.Immutable;

/** Sealed outcome of {@link StudioInviteService#inspectStudioInvite}. */
@Immutable
public sealed interface InspectStudioInviteResult
    permits InspectStudioInviteResult.Inspected,
        InspectStudioInviteResult.Unauthorized,
        InspectStudioInviteResult.Forbidden {

  /**
   * Studio invite candidate inspected without mutating state (HTTP 200 OK).
   *
   * @param response non-PII inspection status and optional expiration timestamp
   */
  @Immutable
  record Inspected(InspectStudioInviteResponse response) implements InspectStudioInviteResult {}

  /**
   * Caller authentication is missing or invalid (HTTP 401).
   *
   * @param detail human-readable RFC 9457 detail string
   * @param clearCookie whether the HTTP layer should expire a stale session cookie
   */
  @Immutable
  record Unauthorized(String detail, boolean clearCookie) implements InspectStudioInviteResult {
    /** Validates RFC 9457 detail hygiene. */
    public Unauthorized {
      StudioValidationSupport.requireSafeProblemDetail(detail);
    }
  }

  /**
   * Caller is not authorized to inspect the invite (HTTP 403).
   *
   * @param detail human-readable RFC 9457 detail string
   */
  @Immutable
  record Forbidden(String detail) implements InspectStudioInviteResult {
    /** Validates RFC 9457 detail hygiene. */
    public Forbidden {
      StudioValidationSupport.requireSafeProblemDetail(detail);
    }
  }
}
