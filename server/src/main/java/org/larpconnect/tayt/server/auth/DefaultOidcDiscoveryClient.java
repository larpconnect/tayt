package org.larpconnect.tayt.server.auth;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Default {@link OidcDiscoveryClient} performing lazy {@code /.well-known/openid-configuration}
 * retrieval via {@link RestClient}, caching only validated responses in a bounded Caffeine cache.
 */
final class DefaultOidcDiscoveryClient implements OidcDiscoveryClient {
  private static final long MAX_CACHE_ENTRIES = 16L;

  private final Logger logger = LoggerFactory.getLogger(DefaultOidcDiscoveryClient.class);
  private final RestClient restClient;
  private final Cache<URI, OidcProviderMetadata> metadataCache;

  private DefaultOidcDiscoveryClient(
      RestClient restClient, Cache<URI, OidcProviderMetadata> metadataCache) {
    this.restClient = restClient;
    this.metadataCache = metadataCache;
  }

  static DefaultOidcDiscoveryClient create(RestClient restClient, Clock clock, Duration cacheTtl) {
    if (cacheTtl.isNegative() || cacheTtl.isZero()) {
      throw new IllegalArgumentException("cacheTtl must be positive: " + cacheTtl);
    }
    return createWithCache(restClient, createCache(clock, cacheTtl));
  }

  private static DefaultOidcDiscoveryClient createWithCache(
      RestClient restClient, Cache<URI, OidcProviderMetadata> metadataCache) {
    return new DefaultOidcDiscoveryClient(restClient, metadataCache);
  }

  private static Cache<URI, OidcProviderMetadata> createCache(Clock clock, Duration cacheTtl) {
    var origin = clock.instant();
    Ticker ticker = () -> Duration.between(origin, clock.instant()).toNanos();
    return Caffeine.newBuilder()
        .expireAfterWrite(cacheTtl)
        .maximumSize(MAX_CACHE_ENTRIES)
        .ticker(ticker)
        .build();
  }

  @Override
  public OidcDiscoveryResult discover(URI issuerUri) {
    var normalizedIssuer = GoogleOidcSettings.normalizeIssuerUri(issuerUri);
    var cached = metadataCache.getIfPresent(normalizedIssuer);
    if (cached != null) {
      return new OidcDiscoveryResult.Found(cached);
    }
    return fetchAndValidate(normalizedIssuer);
  }

  private OidcDiscoveryResult fetchAndValidate(URI normalizedIssuer) {
    var discoveryUri = GoogleOidcSettings.discoveryUriFor(normalizedIssuer);
    try {
      var document =
          restClient
              .get()
              .uri(discoveryUri)
              .accept(MediaType.APPLICATION_JSON)
              .retrieve()
              .body(OidcDiscoveryDocument.class);
      var result = validateDocument(normalizedIssuer, document);
      cacheIfValid(normalizedIssuer, result);
      return result;
    } catch (RestClientResponseException ex) {
      logger.warn(
          "OIDC discovery request to {} failed with HTTP {}",
          discoveryUri,
          ex.getStatusCode().value());
      return new OidcDiscoveryResult.Failed(
          "OIDC discovery failed with HTTP " + ex.getStatusCode().value());
    } catch (RestClientException ex) {
      logger.warn("OIDC discovery request to {} failed: {}", discoveryUri, ex.getMessage());
      return new OidcDiscoveryResult.Failed("OIDC discovery request failed");
    }
  }

  private void cacheIfValid(URI normalizedIssuer, OidcDiscoveryResult result) {
    if (result instanceof OidcDiscoveryResult.Found(var metadata)) {
      metadataCache.put(normalizedIssuer, metadata);
    }
  }

  static OidcDiscoveryResult validateDocument(
      URI normalizedIssuer, @Nullable OidcDiscoveryDocument document) {
    if (document == null) {
      return new OidcDiscoveryResult.Failed("OIDC discovery document was empty");
    }
    var expectedIssuer = normalizedIssuer.toString();
    var issuer = document.issuer();
    if (issuer == null || !expectedIssuer.equals(issuer.trim())) {
      return new OidcDiscoveryResult.Failed(
          "OIDC discovery issuer did not match configured issuer URI");
    }
    var requireHttps = "https".equalsIgnoreCase(normalizedIssuer.getScheme());
    return parseEndpoints(expectedIssuer, requireHttps, document);
  }

  private static OidcDiscoveryResult parseEndpoints(
      String expectedIssuer, boolean requireHttps, OidcDiscoveryDocument document) {
    var authorizationEndpoint = parseRequiredUri(document.authorizationEndpoint(), requireHttps);
    var tokenEndpoint = parseRequiredUri(document.tokenEndpoint(), requireHttps);
    var jwksUri = parseRequiredUri(document.jwksUri(), requireHttps);
    if (authorizationEndpoint == null || tokenEndpoint == null || jwksUri == null) {
      return new OidcDiscoveryResult.Failed(
          "OIDC discovery document is missing required endpoints or uses an insecure scheme");
    }
    return new OidcDiscoveryResult.Found(
        new OidcProviderMetadata(expectedIssuer, authorizationEndpoint, tokenEndpoint, jwksUri));
  }

  private static @Nullable URI parseRequiredUri(@Nullable String rawUri, boolean requireHttps) {
    if (rawUri == null || rawUri.isBlank()) {
      return null;
    }
    try {
      var uri = URI.create(rawUri.trim());
      GoogleOidcSettings.validateAbsoluteHttpUri("endpoint", uri);
      if (requireHttps && !"https".equalsIgnoreCase(uri.getScheme())) {
        return null;
      }
      return uri;
    } catch (IllegalArgumentException ex) {
      return null;
    }
  }

  @JsonIgnoreProperties(ignoreUnknown = true)
  record OidcDiscoveryDocument(
      @JsonProperty("issuer") @Nullable String issuer,
      @JsonProperty("authorization_endpoint") @Nullable String authorizationEndpoint,
      @JsonProperty("token_endpoint") @Nullable String tokenEndpoint,
      @JsonProperty("jwks_uri") @Nullable String jwksUri) {}
}
