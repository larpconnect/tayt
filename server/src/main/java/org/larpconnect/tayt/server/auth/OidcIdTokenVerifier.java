package org.larpconnect.tayt.server.auth;

import java.net.URI;
import java.time.Clock;
import org.springframework.security.oauth2.jwt.JwtDecoder;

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
   * Returns a cached, {@code RS256}-hardened {@link JwtDecoder} for {@code jwksUri} validating
   * {@code iss}, {@code aud}, multi-audience {@code azp}, and {@code exp}, wrapping upstream JWKS
   * network or server errors in {@link OidcJwksUnavailableException}.
   *
   * @param jwksUri discovered provider JWKS URI
   * @return configured {@link JwtDecoder}
   */
  JwtDecoder decoderFor(URI jwksUri);
}
