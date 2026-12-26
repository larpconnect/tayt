package org.larpconnect.tayt.api.auth;

import com.google.errorprone.annotations.Immutable;
import java.net.URI;
import java.time.Duration;

/** Sealed result returned by {@link AuthService#initiateGoogleLogin()}. */
@Immutable
public sealed interface LoginStartResult
    permits LoginStartResult.Redirect, LoginStartResult.Unavailable {

  /**
   * Successful authorization initiation yielding the upstream Google OIDC authorization URL and
   * browser-bound correlation token for the {@code tayt_oauth_state} cookie.
   *
   * @param authorizationUri upstream authorization redirect target containing state, nonce, and
   *     PKCE {@code S256} challenge parameters
   * @param browserBindingToken opaque Base64URL correlation token bound to the initiating browser
   * @param browserBindingTtl positive lifetime for the {@code tayt_oauth_state} cookie {@code
   *     Max-Age} attribute
   */
  @Immutable
  record Redirect(URI authorizationUri, String browserBindingToken, Duration browserBindingTtl)
      implements LoginStartResult {
    /**
     * Validates that {@code authorizationUri} is an absolute HTTP(S) URI, {@code
     * browserBindingToken} is non-blank, and {@code browserBindingTtl} is positive.
     */
    public Redirect {
      var scheme = authorizationUri.getScheme();
      if (scheme == null
          || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))
          || authorizationUri.getHost() == null) {
        throw new IllegalArgumentException(
            "authorizationUri must be an absolute http(s) URI: " + authorizationUri);
      }
      if (browserBindingToken.isBlank()) {
        throw new IllegalArgumentException("browserBindingToken must not be blank");
      }
      if (browserBindingTtl.isNegative() || browserBindingTtl.isZero()) {
        throw new IllegalArgumentException(
            "browserBindingTtl must be positive: " + browserBindingTtl);
      }
    }

    @Override
    public String toString() {
      var redactedUri =
          authorizationUri.getRawQuery() == null
              ? authorizationUri.toString()
              : authorizationUri.getScheme()
                  + "://"
                  + authorizationUri.getRawAuthority()
                  + authorizationUri.getRawPath()
                  + "?[REDACTED]";
      return "Redirect[authorizationUri="
          + redactedUri
          + ", browserBindingToken=[REDACTED], browserBindingTtl="
          + browserBindingTtl
          + "]";
    }
  }

  /**
   * Google OIDC sign-in is unconfigured, disabled, or upstream discovery is currently unavailable.
   *
   * @param detail non-blank RFC 9457 {@code detail} message describing the outage or absence
   */
  @Immutable
  record Unavailable(String detail) implements LoginStartResult {
    /** Validates that {@code detail} is not blank. */
    public Unavailable {
      if (detail.isBlank()) {
        throw new IllegalArgumentException("Unavailable detail must not be blank");
      }
    }
  }
}
