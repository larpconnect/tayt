package org.larpconnect.tayt.server.auth;

import java.net.URI;
import java.time.Duration;

/**
 * Lazy OpenID Connect discovery client resolving {@code /.well-known/openid-configuration} on
 * demand so {@code :server} boots cleanly offline or without OIDC credentials.
 */
public interface OidcDiscoveryClient {
  /** Default in-memory TTL for caching successful discovery documents. */
  Duration DEFAULT_CACHE_TTL = Duration.ofMinutes(5);

  /**
   * Creates the default {@link OidcDiscoveryClient} backed by a timeout-bounded {@code RestClient}
   * and monotonic system ticker.
   *
   * @param settings immutable Google OIDC settings supplying HTTP timeouts
   * @return configured {@link OidcDiscoveryClient}
   */
  static OidcDiscoveryClient create(GoogleOidcSettings settings) {
    var restClient = OidcHttpClientFactory.createRestClient(settings);
    return DefaultOidcDiscoveryClient.create(
        restClient, OidcCacheTickers.systemTicker(), DEFAULT_CACHE_TTL);
  }

  /**
   * Lazily discovers and validates OIDC provider endpoints for {@code issuerUri}.
   *
   * @param issuerUri configured OIDC issuer URI
   * @return validated {@link OidcDiscoveryResult.Found} or {@link OidcDiscoveryResult.Failed}
   */
  OidcDiscoveryResult discover(URI issuerUri);
}
