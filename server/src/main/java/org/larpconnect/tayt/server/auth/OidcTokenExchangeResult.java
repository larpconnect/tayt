package org.larpconnect.tayt.server.auth;

import com.google.errorprone.annotations.Immutable;

/**
 * Sealed result returned by {@link GoogleOidcClient#exchangeAuthorizationCode(java.net.URI, String,
 * String, String)}.
 *
 * <p>Only the OIDC {@code id_token} is retained on success; upstream {@code access_token} and
 * {@code refresh_token} values are discarded immediately.
 */
@Immutable
public sealed interface OidcTokenExchangeResult
    permits OidcTokenExchangeResult.Exchanged,
        OidcTokenExchangeResult.Failed,
        OidcTokenExchangeResult.Unavailable {

  /**
   * Token exchange succeeded and yielded a non-blank OIDC ID token.
   *
   * @param idToken compact serialized OIDC ID token JWT
   */
  @Immutable
  record Exchanged(String idToken) implements OidcTokenExchangeResult {
    /** Validates that {@code idToken} is not blank. */
    public Exchanged {
      if (idToken.isBlank()) {
        throw new IllegalArgumentException("idToken must not be blank");
      }
    }

    @Override
    public String toString() {
      return "Exchanged[idToken=[REDACTED]]";
    }
  }

  /**
   * Token exchange failed due to an invalid grant, client error, or malformed token payload.
   *
   * @param reason safe diagnostic failure description
   */
  @Immutable
  record Failed(String reason) implements OidcTokenExchangeResult {
    /** Validates that {@code reason} is not blank. */
    public Failed {
      if (reason.isBlank()) {
        throw new IllegalArgumentException("Token exchange failure reason must not be blank");
      }
    }
  }

  /**
   * Upstream OIDC token endpoint was unreachable or returned a server error.
   *
   * @param detail safe diagnostic unavailability description
   */
  @Immutable
  record Unavailable(String detail) implements OidcTokenExchangeResult {
    /** Validates that {@code detail} is not blank. */
    public Unavailable {
      if (detail.isBlank()) {
        throw new IllegalArgumentException(
            "Token exchange unavailability detail must not be blank");
      }
    }
  }
}
