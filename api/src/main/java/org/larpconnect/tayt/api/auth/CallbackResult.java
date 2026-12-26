package org.larpconnect.tayt.api.auth;

import com.google.errorprone.annotations.Immutable;
import java.time.Duration;
import org.larpconnect.tayt.common.text.ControlCharacters;

/**
 * Sealed result returned by {@link AuthService#completeGoogleCallback(String, String, String,
 * String, String)}.
 */
@Immutable
public sealed interface CallbackResult
    permits CallbackResult.Authenticated,
        CallbackResult.BadRequest,
        CallbackResult.Unauthorized,
        CallbackResult.Conflict,
        CallbackResult.Unavailable {

  private static void validateErrorDetail(String variantName, String detail) {
    if (detail.isBlank()
        || detail.length() > AuthProblemResponse.MAX_DETAIL_LENGTH
        || ControlCharacters.containsControlChar(detail)) {
      throw new IllegalArgumentException(
          variantName
              + " detail must be non-blank, at most "
              + AuthProblemResponse.MAX_DETAIL_LENGTH
              + " chars, without control chars");
    }
  }

  /**
   * Callback succeeded and minted a new server-backed opaque browser session token.
   *
   * @param rawSessionToken opaque Base64URL session cookie token to deliver to the browser
   * @param sessionTtl session lifetime bounded between 1 second and 30 days for cookie {@code
   *     Max-Age}
   */
  @Immutable
  record Authenticated(String rawSessionToken, Duration sessionTtl) implements CallbackResult {
    /** Validates that {@code rawSessionToken} is non-blank and {@code sessionTtl} is in range. */
    public Authenticated {
      if (rawSessionToken.isBlank()) {
        throw new IllegalArgumentException("rawSessionToken must not be blank");
      }
      if (sessionTtl.compareTo(AuthHttpSettings.MIN_SESSION_TTL) < 0
          || sessionTtl.compareTo(AuthHttpSettings.MAX_SESSION_TTL) > 0) {
        throw new IllegalArgumentException(
            "sessionTtl must be between "
                + AuthHttpSettings.MIN_SESSION_TTL
                + " and "
                + AuthHttpSettings.MAX_SESSION_TTL
                + ": "
                + sessionTtl);
      }
    }

    @Override
    public String toString() {
      return "Authenticated[rawSessionToken=[REDACTED], sessionTtl=" + sessionTtl + "]";
    }
  }

  /**
   * Callback parameters were missing, malformed, oversized, or reported an upstream OAuth error
   * (HTTP 400).
   *
   * @param detail non-blank RFC 9457 {@code detail} explanation
   * @param clearOauthStateCookie {@code true} only when an initiating handshake was consumed
   */
  @Immutable
  record BadRequest(String detail, boolean clearOauthStateCookie) implements CallbackResult {
    /** Validates that {@code detail} satisfies RFC 9457 length and control-character rules. */
    public BadRequest {
      validateErrorDetail("BadRequest", detail);
    }
  }

  /**
   * OIDC state, nonce, ID token signature/claims, or verified email validation failed (HTTP 401).
   *
   * @param detail non-blank RFC 9457 {@code detail} explanation
   * @param clearOauthStateCookie {@code true} only when an initiating handshake was consumed
   */
  @Immutable
  record Unauthorized(String detail, boolean clearOauthStateCookie) implements CallbackResult {
    /** Validates that {@code detail} satisfies RFC 9457 length and control-character rules. */
    public Unauthorized {
      validateErrorDetail("Unauthorized", detail);
    }
  }

  /**
   * Verified OIDC identity presented an email already bound to a different account (HTTP 409).
   *
   * @param detail non-blank RFC 9457 {@code detail} explanation
   * @param clearOauthStateCookie {@code true} only when an initiating handshake was consumed
   */
  @Immutable
  record Conflict(String detail, boolean clearOauthStateCookie) implements CallbackResult {
    /** Validates that {@code detail} satisfies RFC 9457 length and control-character rules. */
    public Conflict {
      validateErrorDetail("Conflict", detail);
    }
  }

  /**
   * Google OIDC sign-in is unconfigured or the upstream identity provider is unavailable (HTTP
   * 503).
   *
   * @param detail non-blank RFC 9457 {@code detail} explanation
   * @param clearOauthStateCookie {@code true} only when an initiating handshake was consumed
   */
  @Immutable
  record Unavailable(String detail, boolean clearOauthStateCookie) implements CallbackResult {
    /** Validates that {@code detail} satisfies RFC 9457 length and control-character rules. */
    public Unavailable {
      validateErrorDetail("Unavailable", detail);
    }
  }
}
