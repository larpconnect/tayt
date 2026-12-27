package org.larpconnect.tayt.api.profile;

import com.google.errorprone.annotations.Immutable;

/**
 * Sealed outcome of {@link ProfileService#fetchProfile} and {@link ProfileService#updateProfile}.
 */
@Immutable
public sealed interface ProfileResult
    permits ProfileResult.Found,
        ProfileResult.BadRequest,
        ProfileResult.Unauthorized,
        ProfileResult.Forbidden {

  /**
   * Profile retrieved or updated successfully (HTTP 200).
   *
   * @param profile canonical Profile singleton payload
   */
  @Immutable
  record Found(ProfileResponse profile) implements ProfileResult {}

  /**
   * Request failed semantic validation (HTTP 400).
   *
   * @param detail human-readable RFC 9457 detail string
   */
  @Immutable
  record BadRequest(String detail) implements ProfileResult {
    /** Validates RFC 9457 detail hygiene. */
    public BadRequest {
      ProfileValidationSupport.requireSafeProblemDetail(detail);
    }
  }

  /**
   * Caller lacks an active authenticated session (HTTP 401).
   *
   * @param detail human-readable RFC 9457 detail string
   * @param clearSessionCookie whether HTTP should emit an expired {@code Set-Cookie} header
   */
  @Immutable
  record Unauthorized(String detail, boolean clearSessionCookie) implements ProfileResult {
    /** Validates RFC 9457 detail hygiene. */
    public Unauthorized {
      ProfileValidationSupport.requireSafeProblemDetail(detail);
    }
  }

  /**
   * Authenticated caller is not permitted to access or mutate the requested User (HTTP 403).
   *
   * @param detail human-readable RFC 9457 detail string
   */
  @Immutable
  record Forbidden(String detail) implements ProfileResult {
    /** Validates RFC 9457 detail hygiene. */
    public Forbidden {
      ProfileValidationSupport.requireSafeProblemDetail(detail);
    }
  }
}
