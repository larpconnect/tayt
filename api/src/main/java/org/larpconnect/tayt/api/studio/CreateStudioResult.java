package org.larpconnect.tayt.api.studio;

import com.google.errorprone.annotations.Immutable;

/** Sealed outcome of {@link StudioService#createStudio}. */
@Immutable
public sealed interface CreateStudioResult
    permits CreateStudioResult.Created,
        CreateStudioResult.BadRequest,
        CreateStudioResult.Unauthorized,
        CreateStudioResult.Forbidden,
        CreateStudioResult.NotFound,
        CreateStudioResult.Conflict {

  /**
   * Studio created successfully (HTTP 201 Created with {@code Location} header).
   *
   * @param studio canonical created Studio payload
   */
  @Immutable
  record Created(StudioResponse studio) implements CreateStudioResult {}

  /**
   * Request failed semantic validation (HTTP 400).
   *
   * @param detail human-readable RFC 9457 detail string
   */
  @Immutable
  record BadRequest(String detail) implements CreateStudioResult {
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
  record Unauthorized(String detail, boolean clearCookie) implements CreateStudioResult {
    /** Validates RFC 9457 detail hygiene. */
    public Unauthorized {
      StudioValidationSupport.requireSafeProblemDetail(detail);
    }
  }

  /**
   * Caller is not authorized to create a Studio under active policy, onboarding state, or invite
   * email restriction (HTTP 403).
   *
   * @param detail human-readable RFC 9457 detail string
   */
  @Immutable
  record Forbidden(String detail) implements CreateStudioResult {
    /** Validates RFC 9457 detail hygiene. */
    public Forbidden {
      StudioValidationSupport.requireSafeProblemDetail(detail);
    }
  }

  /**
   * Requested {@code ownerEmail} does not match any verified User or submitted {@code inviteToken}
   * does not match any Studio invite (HTTP 404).
   *
   * @param detail human-readable RFC 9457 detail string
   */
  @Immutable
  record NotFound(String detail) implements CreateStudioResult {
    /** Validates RFC 9457 detail hygiene. */
    public NotFound {
      StudioValidationSupport.requireSafeProblemDetail(detail);
    }
  }

  /**
   * Studio alias already exists, caller reached {@code maxOwnedStudiosPerUser} quota, or submitted
   * {@code inviteToken} has already been redeemed, revoked, or expired (HTTP 409).
   *
   * @param detail human-readable RFC 9457 detail string
   */
  @Immutable
  record Conflict(String detail) implements CreateStudioResult {
    /** Validates RFC 9457 detail hygiene. */
    public Conflict {
      StudioValidationSupport.requireSafeProblemDetail(detail);
    }
  }
}
