package org.larpconnect.tayt.api.auth;

import com.google.errorprone.annotations.Immutable;

/**
 * Sealed result returned by {@link AuthSessionService#inspectSession(TaytAuthenticatedPrincipal,
 * boolean)}.
 */
@Immutable
public sealed interface SessionLookupResult
    permits SessionLookupResult.Authenticated, SessionLookupResult.Unauthenticated {

  /**
   * Active session resolved to an authenticated User's public profile and primary email.
   *
   * @param googleLoginEnabled whether Google OIDC login is currently enabled
   * @param user authenticated User public projection
   * @param studioRegistration active Studio registration policy and caller quota summary
   */
  @Immutable
  record Authenticated(
      boolean googleLoginEnabled,
      AuthenticatedUserResponse user,
      StudioRegistrationPolicyResponse studioRegistration)
      implements SessionLookupResult {}

  /**
   * No valid active session exists for the request.
   *
   * @param googleLoginEnabled whether Google OIDC login is currently enabled
   * @param clearCookie whether the HTTP layer should expire a stale, unknown, expired, or revoked
   *     browser session cookie
   */
  @Immutable
  record Unauthenticated(boolean googleLoginEnabled, boolean clearCookie)
      implements SessionLookupResult {}
}
