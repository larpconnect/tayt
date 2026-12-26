package org.larpconnect.tayt.server.auth;

import java.net.URI;
import java.time.Clock;

/**
 * Cryptographic OIDC ID-token verifier validating {@code RS256} JWKS signatures, {@code iss},
 * {@code aud}, {@code azp}, {@code exp}, {@code nonce}, {@code sub}, {@code email}, and strict
 * {@code email_verified = true}.
 */
public interface OidcIdTokenVerifier {
  /**
   * Creates the default {@link OidcIdTokenVerifier} backed by {@code NimbusJwtDecoder} and a
   * timeout-bounded {@code RestClient} JWKS retriever.
   *
   * @param settings immutable Google OIDC settings supplying issuer, client ID, and HTTP timeouts
   * @param clock UTC clock used for JWT timestamp validation
   * @return configured {@link OidcIdTokenVerifier}
   */
  static OidcIdTokenVerifier create(GoogleOidcSettings settings, Clock clock) {
    var restClient = OidcHttpClientFactory.createRestClient(settings);
    return DefaultOidcIdTokenVerifier.create(
        settings, restClient, clock, OidcCacheTickers.systemTicker());
  }

  /**
   * Verifies {@code idToken} against the {@code RS256} JWKS at {@code jwksUri} and validates all
   * required OIDC claims including {@code azp}, {@code expectedNonce}, and {@code email_verified =
   * true}.
   *
   * @param idToken compact serialized OIDC ID token JWT
   * @param jwksUri discovered provider JWKS URI
   * @param expectedNonce nonce persisted in the consumed authorization request
   * @return {@link IdTokenVerificationResult.Verified}, {@link IdTokenVerificationResult.Rejected},
   *     or {@link IdTokenVerificationResult.Unavailable}
   */
  IdTokenVerificationResult verify(String idToken, URI jwksUri, String expectedNonce);
}
