package org.larpconnect.tayt.server.auth;

import com.google.errorprone.annotations.Immutable;

/** Sealed result returned by {@link OidcDiscoveryClient#discover(java.net.URI)}. */
@Immutable
public sealed interface OidcDiscoveryResult
    permits OidcDiscoveryResult.Found, OidcDiscoveryResult.Failed {

  /**
   * Discovery succeeded and matched the expected OIDC issuer.
   *
   * @param metadata validated provider endpoints
   */
  @Immutable
  record Found(OidcProviderMetadata metadata) implements OidcDiscoveryResult {}

  /**
   * Discovery failed due to network error, invalid JSON, or issuer/endpoint mismatch.
   *
   * @param reason safe diagnostic failure description
   */
  @Immutable
  record Failed(String reason) implements OidcDiscoveryResult {
    /** Validates that {@code reason} is not blank. */
    public Failed {
      if (reason.isBlank()) {
        throw new IllegalArgumentException("Discovery failure reason must not be blank");
      }
    }
  }
}
