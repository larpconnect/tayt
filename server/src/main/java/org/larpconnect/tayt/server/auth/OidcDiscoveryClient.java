package org.larpconnect.tayt.server.auth;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import org.springframework.web.client.RestClient;

/**
 * Lazy OpenID Connect discovery client resolving {@code /.well-known/openid-configuration} on
 * demand so {@code :server} boots cleanly offline or without OIDC credentials.
 */
public interface OidcDiscoveryClient {
  /** Default in-memory TTL for caching successful discovery documents. */
  Duration DEFAULT_CACHE_TTL = Duration.ofMinutes(5);

  /**
   * Creates the default {@link OidcDiscoveryClient} backed by a timeout-bounded {@link RestClient}.
   *
   * @param settings immutable Google OIDC settings supplying HTTP timeouts
   * @param clock UTC clock governing discovery cache expiration
   * @return configured {@link OidcDiscoveryClient}
   */
  static OidcDiscoveryClient create(GoogleOidcSettings settings, Clock clock) {
    var restClient =
        OidcHttpClientFactory.createRestClient(
            settings.httpConnectTimeout(), settings.httpReadTimeout());
    return create(restClient, clock, DEFAULT_CACHE_TTL);
  }

  /**
   * Creates a package-private test-friendly {@link OidcDiscoveryClient} with an explicit client.
   */
  static OidcDiscoveryClient create(RestClient restClient, Clock clock, Duration cacheTtl) {
    return DefaultOidcDiscoveryClient.create(restClient, clock, cacheTtl);
  }

  /**
   * Lazily discovers and validates OIDC provider endpoints for {@code issuerUri}.
   *
   * @param issuerUri configured OIDC issuer URI
   * @return validated {@link OidcDiscoveryResult.Found} or {@link OidcDiscoveryResult.Failed}
   */
  OidcDiscoveryResult discover(URI issuerUri);
}
