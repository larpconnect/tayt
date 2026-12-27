package org.larpconnect.tayt.server.security;

import com.github.benmanes.caffeine.cache.AsyncCache;
import com.github.benmanes.caffeine.cache.Ticker;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import org.larpconnect.tayt.database.auth.OauthProviderRecord;
import org.larpconnect.tayt.database.auth.OauthProviderResolution;
import org.larpconnect.tayt.server.auth.AdminAuthBulkhead;
import org.larpconnect.tayt.server.auth.AuthFlowSupport;
import org.larpconnect.tayt.server.auth.GoogleOidcSettings;
import org.larpconnect.tayt.server.auth.OidcCacheTickers;
import org.larpconnect.tayt.server.auth.OidcDiscoveryClient;
import org.larpconnect.tayt.server.auth.OidcDiscoveryResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.resilience.annotation.ConcurrencyLimit;

/**
 * Default {@link GoogleLoginInitiator} caching enabled {@code tayt_admin.oauth_providers} rows in a
 * bounded Caffeine {@link AsyncCache} and sharing {@code tayt.auth.login.max-concurrency} across
 * login and callback metadata preparation.
 */
@ConcurrencyLimit(
    limitString = "${tayt.auth.login.max-concurrency:3}",
    policy = ConcurrencyLimit.ThrottlePolicy.REJECT)
final class DefaultGoogleLoginInitiator implements GoogleLoginInitiator {
  private static final Duration PROVIDER_CACHE_TTL = Duration.ofMinutes(5);
  private static final long MAX_PROVIDER_CACHE_ENTRIES = 8L;
  private static final String NOT_CONFIGURED_DETAIL = "Google sign-in is not configured";
  private static final String PROVIDER_UNAVAILABLE_DETAIL =
      "Google sign-in provider configuration is unavailable";

  private final Logger logger = LoggerFactory.getLogger(DefaultGoogleLoginInitiator.class);
  private final GoogleOidcSettings settings;
  private final AdminAuthBulkhead adminAuthBulkhead;
  private final OidcDiscoveryClient discoveryClient;
  private final AsyncCache<String, OauthProviderRecord> providerCache;

  private DefaultGoogleLoginInitiator(
      GoogleOidcSettings settings,
      AdminAuthBulkhead adminAuthBulkhead,
      OidcDiscoveryClient discoveryClient,
      AsyncCache<String, OauthProviderRecord> providerCache) {
    this.settings = settings;
    this.adminAuthBulkhead = adminAuthBulkhead;
    this.discoveryClient = discoveryClient;
    this.providerCache = providerCache;
  }

  static DefaultGoogleLoginInitiator create(
      GoogleOidcSettings settings,
      AdminAuthBulkhead adminAuthBulkhead,
      OidcDiscoveryClient discoveryClient,
      Ticker ticker) {
    var cache =
        OidcCacheTickers.<String, OauthProviderRecord>createAsyncCache(
            PROVIDER_CACHE_TTL, MAX_PROVIDER_CACHE_ENTRIES, ticker);
    return new DefaultGoogleLoginInitiator(settings, adminAuthBulkhead, discoveryClient, cache);
  }

  @Override
  public GoogleLoginPreparation prepareLogin() {
    return resolvePreparedMetadata();
  }

  @Override
  public GoogleLoginPreparation prepareCallback() {
    return resolvePreparedMetadata();
  }

  private GoogleLoginPreparation resolvePreparedMetadata() {
    if (!settings.isConfigured()) {
      return new GoogleLoginPreparation.Unavailable(NOT_CONFIGURED_DETAIL);
    }
    var resolution = resolveProvider();
    return switch (resolution) {
      case OauthProviderResolution.Resolved(var provider) -> discoverForProvider(provider);
      case OauthProviderResolution.IssuerMismatch ignored -> {
        logger.error("event=auth.provider.issuer_mismatch provider={}", GOOGLE_REGISTRATION_ID);
        yield new GoogleLoginPreparation.Unavailable(PROVIDER_UNAVAILABLE_DETAIL);
      }
      case OauthProviderResolution.Unavailable ignored -> {
        logger.error("event=auth.provider.unavailable provider={}", GOOGLE_REGISTRATION_ID);
        yield new GoogleLoginPreparation.Unavailable(PROVIDER_UNAVAILABLE_DETAIL);
      }
    };
  }

  private GoogleLoginPreparation discoverForProvider(OauthProviderRecord provider) {
    return switch (discoveryClient.discover(settings.issuerUri())) {
      case OidcDiscoveryResult.Found(var metadata) ->
          new GoogleLoginPreparation.Prepared(provider.id(), metadata);
      case OidcDiscoveryResult.Failed(var reason) -> {
        logger.warn("event=auth.oidc.discovery_failed provider={}", GOOGLE_REGISTRATION_ID);
        yield new GoogleLoginPreparation.Unavailable(reason);
      }
    };
  }

  private OauthProviderResolution resolveProvider() {
    var cacheKey = GOOGLE_REGISTRATION_ID + "|" + settings.issuerUriString();
    var future =
        providerCache.get(
            cacheKey,
            key ->
                AuthFlowSupport.requireResolvedProvider(
                    adminAuthBulkhead.resolveEnabledProviderForIssuer(
                        GOOGLE_REGISTRATION_ID, settings.issuerUriString())));
    try {
      return new OauthProviderResolution.Resolved(future.get());
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while resolving OAuth provider", ex);
    } catch (ExecutionException ex) {
      providerCache.asMap().remove(cacheKey, future);
      return AuthFlowSupport.mapProviderCacheFailure(ex);
    }
  }
}
