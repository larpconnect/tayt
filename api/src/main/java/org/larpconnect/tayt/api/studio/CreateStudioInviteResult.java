package org.larpconnect.tayt.api.studio;

import com.google.errorprone.annotations.Immutable;

/** Sealed outcome of {@link StudioInviteService#createStudioInvite}. */
@Immutable
public sealed interface CreateStudioInviteResult
    permits CreateStudioInviteResult.Created,
        CreateStudioInviteResult.BadRequest,
        CreateStudioInviteResult.Unauthorized,
        CreateStudioInviteResult.Forbidden {

  /**
   * Studio invite minted successfully (HTTP 201 Created with {@code Location} header).
   *
   * @param response invite metadata paired with the one-time raw {@code inviteToken}
   */
  @Immutable
  record Created(CreateStudioInviteResponse response) implements CreateStudioInviteResult {}

  /**
   * Request failed semantic validation (HTTP 400).
   *
   * @param detail human-readable RFC 9457 detail string
   */
  @Immutable
  record BadRequest(String detail) implements CreateStudioInviteResult {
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
  record Unauthorized(String detail, boolean clearCookie) implements CreateStudioInviteResult {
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
  record Forbidden(String detail) implements CreateStudioInviteResult {
    /** Validates RFC 9457 detail hygiene. */
    public Forbidden {
      StudioValidationSupport.requireSafeProblemDetail(detail);
    }
  }
}
