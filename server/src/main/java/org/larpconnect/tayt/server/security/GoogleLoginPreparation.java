package org.larpconnect.tayt.server.security;

import org.larpconnect.tayt.common.id.EntityId;
import org.larpconnect.tayt.server.auth.OidcProviderMetadata;

/**
 * Sealed outcome of preparing a Google OIDC login or callback ceremony (verifying configured
 * credentials, resolving the immutable {@code tayt_admin.oauth_providers} row, and performing lazy
 * OIDC Discovery).
 */
public sealed interface GoogleLoginPreparation {
  /** Login or callback ceremony metadata resolved cleanly and ready for OAuth2 execution. */
  record Prepared(EntityId providerId, OidcProviderMetadata metadata)
      implements GoogleLoginPreparation {}

  /** Ceremony failed closed (missing credentials, issuer mismatch, or discovery outage). */
  record Unavailable(String detail) implements GoogleLoginPreparation {}
}
