package org.larpconnect.tayt.server.auth;

import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.api.auth.AuthSessionService;
import org.larpconnect.tayt.api.auth.SessionLookupResult;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.database.user.UserAccountRepository;
import org.larpconnect.tayt.server.config.StudioRegistrationSettings;

/**
 * Default {@link AuthSessionService} projecting an optional Spring Security {@link
 * TaytAuthenticatedPrincipal} onto a {@code tayt_user} RLS account snapshot and Studio registration
 * policy summary for {@code GET /api/auth/session}.
 */
public final class DefaultAuthSessionService implements AuthSessionService {
  private final GoogleOidcSettings settings;
  private final StudioRegistrationSettings studioRegistrationSettings;
  private final UserAccountRepository userAccountRepository;

  private DefaultAuthSessionService(
      GoogleOidcSettings settings,
      StudioRegistrationSettings studioRegistrationSettings,
      UserAccountRepository userAccountRepository) {
    this.settings = settings;
    this.studioRegistrationSettings = studioRegistrationSettings;
    this.userAccountRepository = userAccountRepository;
  }

  /**
   * Creates a new {@link DefaultAuthSessionService} wired with OIDC settings, Studio registration
   * settings, and the {@code tayt_user} RLS account repository.
   */
  public static AuthSessionService create(
      GoogleOidcSettings settings,
      StudioRegistrationSettings studioRegistrationSettings,
      UserAccountRepository userAccountRepository) {
    return new DefaultAuthSessionService(
        settings, studioRegistrationSettings, userAccountRepository);
  }

  @Override
  public SessionLookupResult inspectSession(
      @Nullable TaytAuthenticatedPrincipal principal, boolean staleSessionCookiePresent) {
    var googleLoginEnabled = settings.isConfigured();
    return AuthFlowSupport.routePrincipal(
        principal,
        authenticated -> loadUserSnapshot(authenticated, googleLoginEnabled),
        () ->
            new SessionLookupResult.Unauthenticated(googleLoginEnabled, staleSessionCookiePresent));
  }

  private SessionLookupResult loadUserSnapshot(
      TaytAuthenticatedPrincipal principal, boolean googleLoginEnabled) {
    var snapshot = userAccountRepository.findAccountById(principal.userId());
    return AuthFlowSupport.toSessionLookupResult(
        snapshot, googleLoginEnabled, studioRegistrationSettings);
  }
}
