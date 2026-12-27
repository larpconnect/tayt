package org.larpconnect.tayt.server.security;

import org.larpconnect.tayt.server.auth.AdminAuthBulkhead;
import org.larpconnect.tayt.server.auth.GoogleOidcSettings;
import org.larpconnect.tayt.server.auth.OidcCacheTickers;
import org.larpconnect.tayt.server.auth.OidcDiscoveryClient;

/**
 * Lazy, optional-at-boot Google OIDC ceremony coordinator resolving the immutable {@code
 * tayt_admin.oauth_providers} row and discovery metadata on demand, sharing a single fail-fast
 * {@code @ConcurrencyLimit} bulkhead across login and callback preparation.
 */
public interface GoogleLoginInitiator {
  /** Registration ID used for Google OIDC across {@code /api/auth/login/google} and callbacks. */
  String GOOGLE_REGISTRATION_ID = "google";

  /**
   * Creates the default {@link GoogleLoginInitiator} with bounded virtual-thread provider cache.
   */
  static GoogleLoginInitiator create(
      GoogleOidcSettings settings,
      AdminAuthBulkhead adminAuthBulkhead,
      OidcDiscoveryClient discoveryClient) {
    return DefaultGoogleLoginInitiator.create(
        settings, adminAuthBulkhead, discoveryClient, OidcCacheTickers.systemTicker());
  }

  /**
   * Prepares a {@code GET /api/auth/login/google} ceremony under the shared OIDC metadata
   * {@code @ConcurrencyLimit} bulkhead.
   */
  GoogleLoginPreparation prepareLogin();

  /**
   * Resolves Google provider and OIDC discovery metadata during {@code GET
   * /api/auth/callback/google} under the shared OIDC metadata {@code @ConcurrencyLimit} bulkhead.
   */
  GoogleLoginPreparation prepareCallback();
}
