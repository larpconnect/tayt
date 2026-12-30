package org.larpconnect.tayt.api.studio;

import com.google.errorprone.annotations.Immutable;

/** Sealed outcome of {@link StudioInviteService#revokeStudioInvite}. */
@Immutable
public sealed interface RevokeStudioInviteResult
    permits RevokeStudioInviteResult.Revoked,
        RevokeStudioInviteResult.Unauthorized,
        RevokeStudioInviteResult.Forbidden,
        RevokeStudioInviteResult.NotFound,
        RevokeStudioInviteResult.Conflict {

  /**
   * Studio invite revoked idempotently (HTTP 200 OK).
   *
   * @param studioInvite updated canonical Studio invite payload in {@code REVOKED} state
   */
  @Immutable
  record Revoked(StudioInviteResponse studioInvite) implements RevokeStudioInviteResult {}

  /**
   * Caller authentication is missing or invalid (HTTP 401).
   *
   * @param detail human-readable RFC 9457 detail string
   * @param clearCookie whether the HTTP layer should expire a stale session cookie
   */
  @Immutable
  record Unauthorized(String detail, boolean clearCookie) implements RevokeStudioInviteResult {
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
  record Forbidden(String detail) implements RevokeStudioInviteResult {
    /** Validates RFC 9457 detail hygiene. */
    public Forbidden {
      StudioValidationSupport.requireSafeProblemDetail(detail);
    }
  }

  /**
   * Studio invite identifier was not found (HTTP 404).
   *
   * @param detail human-readable RFC 9457 detail string
   */
  @Immutable
  record NotFound(String detail) implements RevokeStudioInviteResult {
    /** Validates RFC 9457 detail hygiene. */
    public NotFound {
      StudioValidationSupport.requireSafeProblemDetail(detail);
    }
  }

  /**
   * Studio invite has already been redeemed and cannot be revoked (HTTP 409).
   *
   * @param detail human-readable RFC 9457 detail string
   */
  @Immutable
  record Conflict(String detail) implements RevokeStudioInviteResult {
    /** Validates RFC 9457 detail hygiene. */
    public Conflict {
      StudioValidationSupport.requireSafeProblemDetail(detail);
    }
  }
}
