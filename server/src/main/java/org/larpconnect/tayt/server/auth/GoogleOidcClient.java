package org.larpconnect.tayt.server.auth;

import java.net.URI;
import org.springframework.web.client.RestClient;

/**
 * Outbound Google OIDC token-exchange client posting RFC 6749 authorization code + PKCE verifier
 * form payloads and retaining solely the returned {@code id_token}.
 */
public interface GoogleOidcClient {
  /**
   * Creates the default {@link GoogleOidcClient} backed by a timeout-bounded {@link RestClient}.
   *
   * @param settings immutable Google OIDC client credentials and HTTP timeouts
   * @return configured {@link GoogleOidcClient}
   */
  static GoogleOidcClient create(GoogleOidcSettings settings) {
    var restClient =
        OidcHttpClientFactory.createRestClient(
            settings.httpConnectTimeout(), settings.httpReadTimeout());
    return create(settings, restClient);
  }

  /** Creates a package-private test-friendly {@link GoogleOidcClient} with an explicit client. */
  static GoogleOidcClient create(GoogleOidcSettings settings, RestClient restClient) {
    return DefaultGoogleOidcClient.create(settings, restClient);
  }

  /**
   * Exchanges an authorization {@code code} and PKCE {@code code_verifier} at {@code tokenEndpoint}
   * and extracts only {@code id_token} (discarding upstream access and refresh tokens).
   *
   * @param tokenEndpoint discovered OIDC token endpoint URI
   * @param code authorization code received from callback
   * @param pkceCodeVerifier RFC 7636 PKCE verifier persisted during login initiation
   * @param redirectUri callback redirect URI bound to the authorization request
   * @return {@link OidcTokenExchangeResult.Exchanged} containing only {@code id_token}, {@link
   *     OidcTokenExchangeResult.Failed}, or {@link OidcTokenExchangeResult.Unavailable}
   */
  OidcTokenExchangeResult exchangeAuthorizationCode(
      URI tokenEndpoint, String code, String pkceCodeVerifier, String redirectUri);
}
