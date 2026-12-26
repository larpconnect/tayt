package org.larpconnect.tayt.server.auth;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.github.benmanes.caffeine.cache.AsyncCache;
import com.github.benmanes.caffeine.cache.Ticker;
import java.net.URI;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.http.client.FilteredHostException;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

/**
 * Default {@link OidcDiscoveryClient} performing single-flight lazy {@code
 * /.well-known/openid-configuration} retrieval via {@link RestClient}, caching only validated
 * responses in a bounded Caffeine {@link AsyncCache} so HTTP I/O runs outside map bin locks.
 */
final class DefaultOidcDiscoveryClient implements OidcDiscoveryClient {
  private static final long MAX_CACHE_ENTRIES = 16L;

  private final Logger logger = LoggerFactory.getLogger(DefaultOidcDiscoveryClient.class);
  private final RestClient restClient;
  private final AsyncCache<URI, OidcProviderMetadata> metadataCache;
  private final Runnable onLookup;

  private DefaultOidcDiscoveryClient(
      RestClient restClient,
      AsyncCache<URI, OidcProviderMetadata> metadataCache,
      Runnable onLookup) {
    this.restClient = restClient;
    this.metadataCache = metadataCache;
    this.onLookup = onLookup;
  }

  static DefaultOidcDiscoveryClient create(
      RestClient restClient, Ticker ticker, Duration cacheTtl) {
    return create(restClient, ticker, cacheTtl, DefaultOidcDiscoveryClient::noOp);
  }

  static DefaultOidcDiscoveryClient create(
      RestClient restClient, Ticker ticker, Duration cacheTtl, Runnable onLookup) {
    if (cacheTtl.isNegative() || cacheTtl.isZero()) {
      throw new IllegalArgumentException("cacheTtl must be positive: " + cacheTtl);
    }
    var cache =
        OidcCacheTickers.<URI, OidcProviderMetadata>createAsyncCache(
            cacheTtl, MAX_CACHE_ENTRIES, ticker);
    return createWithCache(restClient, cache, onLookup);
  }

  private static void noOp() {}

  private static DefaultOidcDiscoveryClient createWithCache(
      RestClient restClient,
      AsyncCache<URI, OidcProviderMetadata> metadataCache,
      Runnable onLookup) {
    return new DefaultOidcDiscoveryClient(restClient, metadataCache, onLookup);
  }

  @Override
  public OidcDiscoveryResult discover(URI issuerUri) {
    var normalizedIssuer = GoogleOidcSettings.normalizeIssuerUri(issuerUri);
    var future = metadataCache.get(normalizedIssuer, this::loadMetadata);
    onLookup.run();
    try {
      return new OidcDiscoveryResult.Found(future.get());
    } catch (ExecutionException ex) {
      metadataCache.asMap().remove(normalizedIssuer, future);
      return mapDiscoveryFailure(ex);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      return new OidcDiscoveryResult.Failed("OIDC discovery request interrupted");
    }
  }

  private OidcProviderMetadata loadMetadata(URI normalizedIssuer) {
    return switch (fetchAndValidate(normalizedIssuer)) {
      case OidcDiscoveryResult.Found(var metadata) -> metadata;
      case OidcDiscoveryResult.Failed(var reason) -> throw DiscoveryFailedException.create(reason);
    };
  }

  private static OidcDiscoveryResult mapDiscoveryFailure(ExecutionException ex) {
    var cause = ex.getCause();
    if (cause instanceof DiscoveryFailedException failed) {
      return new OidcDiscoveryResult.Failed(failed.reason());
    }
    if (cause instanceof RuntimeException runtime) {
      throw runtime;
    }
    throw new IllegalStateException("Unexpected OIDC discovery error", cause);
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
              .onStatus(
                  status -> !status.is2xxSuccessful(),
                  (request, response) -> {
                    throw OidcHttpClientFactory.unexpectedStatusException(
                        "OIDC discovery", response);
                  })
              .body(OidcDiscoveryDocument.class);
      return validateDocument(normalizedIssuer, document);
    } catch (RestClientResponseException ex) {
      logger.warn("event=auth.oidc.discovery_failed status={}", ex.getStatusCode().value());
      return new OidcDiscoveryResult.Failed(
          "OIDC discovery failed with HTTP " + ex.getStatusCode().value());
    } catch (RestClientException | FilteredHostException ex) {
      logger.warn("event=auth.oidc.discovery_failed exception={}", ex.getClass().getSimpleName());
      return new OidcDiscoveryResult.Failed("OIDC discovery request failed");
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
      if (uri.getRawUserInfo() != null || uri.getRawFragment() != null) {
        return null;
      }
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

  private static final class DiscoveryFailedException extends RuntimeException {
    private static final long serialVersionUID = 1L;
    private final String reason;

    private DiscoveryFailedException(String reason) {
      super(reason);
      this.reason = reason;
    }

    private static DiscoveryFailedException create(String reason) {
      return new DiscoveryFailedException(reason);
    }

    private String reason() {
      return reason;
    }
  }
}
