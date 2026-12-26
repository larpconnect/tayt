package org.larpconnect.tayt.api.auth;

import com.google.errorprone.annotations.Immutable;
import java.time.Duration;

/**
 * Sealed result returned by {@link AuthService#completeGoogleCallback(String, String, String,
 * String, String)}.
 */
@Immutable
public sealed interface CallbackResult
    permits CallbackResult.Authenticated,
        CallbackResult.BadRequest,
        CallbackResult.Unauthorized,
        CallbackResult.Unavailable {

  /**
   * Callback succeeded and minted a new server-backed opaque browser session token.
   *
   * @param rawSessionToken opaque Base64URL session cookie token to deliver to the browser
   * @param sessionTtl positive lifetime for the session cookie {@code Max-Age} attribute
   */
  @Immutable
  record Authenticated(String rawSessionToken, Duration sessionTtl) implements CallbackResult {
    /** Validates that {@code rawSessionToken} is non-blank and {@code sessionTtl} is positive. */
    public Authenticated {
      if (rawSessionToken.isBlank()) {
        throw new IllegalArgumentException("rawSessionToken must not be blank");
      }
      if (sessionTtl.isNegative() || sessionTtl.isZero()) {
        throw new IllegalArgumentException("sessionTtl must be positive: " + sessionTtl);
      }
    }
  }

  /**
   * Callback parameters were missing, malformed, or reported an upstream OAuth error (HTTP 400).
   *
   * @param detail non-blank RFC 9457 {@code detail} explanation
   */
  @Immutable
  record BadRequest(String detail) implements CallbackResult {
    /** Validates that {@code detail} is not blank. */
    public BadRequest {
      if (detail.isBlank()) {
        throw new IllegalArgumentException("BadRequest detail must not be blank");
      }
    }
  }

  /**
   * OIDC state, nonce, ID token signature/claims, or verified email validation failed (HTTP 401).
   *
   * @param detail non-blank RFC 9457 {@code detail} explanation
   */
  @Immutable
  record Unauthorized(String detail) implements CallbackResult {
    /** Validates that {@code detail} is not blank. */
    public Unauthorized {
      if (detail.isBlank()) {
        throw new IllegalArgumentException("Unauthorized detail must not be blank");
      }
    }
  }

  /**
   * Google OIDC sign-in is unconfigured or the upstream identity provider is unavailable (HTTP
   * 503).
   *
   * @param detail non-blank RFC 9457 {@code detail} explanation
   */
  @Immutable
  record Unavailable(String detail) implements CallbackResult {
    /** Validates that {@code detail} is not blank. */
    public Unavailable {
      if (detail.isBlank()) {
        throw new IllegalArgumentException("Unavailable detail must not be blank");
      }
    }
  }
}
