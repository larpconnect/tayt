package org.larpconnect.tayt.server.auth;

import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.api.auth.AuthSessionService;
import org.larpconnect.tayt.api.auth.SessionLookupResult;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.database.user.UserAccountRepository;

/**
 * Default {@link AuthSessionService} projecting an optional Spring Security {@link
 * TaytAuthenticatedPrincipal} onto a {@code tayt_user} RLS account snapshot for {@code GET
 * /api/auth/session}.
 */
public final class DefaultAuthSessionService implements AuthSessionService {
  private final GoogleOidcSettings settings;
  private final UserAccountRepository userAccountRepository;

  private DefaultAuthSessionService(
      GoogleOidcSettings settings, UserAccountRepository userAccountRepository) {
    this.settings = settings;
    this.userAccountRepository = userAccountRepository;
  }

  /** Creates a new {@link DefaultAuthSessionService} wired with OIDC settings and RLS repo. */
  public static AuthSessionService create(
      GoogleOidcSettings settings, UserAccountRepository userAccountRepository) {
    return new DefaultAuthSessionService(settings, userAccountRepository);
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
    return AuthFlowSupport.toSessionLookupResult(snapshot, googleLoginEnabled);
  }
}
