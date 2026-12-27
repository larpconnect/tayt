package org.larpconnect.tayt.server.security;

import com.google.common.collect.ImmutableSet;
import jakarta.servlet.http.HttpServletRequest;

/**
 * Shared {@link HttpServletRequest} attribute keys and OIDC constants used across {@code :server}'s
 * Spring Security filters and handlers.
 */
final class SecurityRequestAttributes {
  /** Request attribute holding the pre-resolved {@link GoogleLoginPreparation.Prepared} value. */
  static final String PREPARED_GOOGLE_LOGIN =
      SecurityRequestAttributes.class.getName() + ".PREPARED_GOOGLE_LOGIN";

  /**
   * Request attribute set to {@link Boolean#TRUE} once TX 1 has consumed an initiating OAuth2
   * handshake so {@code tayt_oauth_state} is expired only for that initiating browser flow.
   */
  static final String CONSUMED_HANDSHAKE =
      SecurityRequestAttributes.class.getName() + ".CONSUMED_HANDSHAKE";

  /** Standard OIDC scopes requested during Google authorization and token exchange. */
  static final ImmutableSet<String> OIDC_SCOPES = ImmutableSet.of("openid", "email", "profile");

  private SecurityRequestAttributes() {}
}
