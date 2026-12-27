package org.larpconnect.tayt.api;

import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.api.auth.AuthSessionService;
import org.larpconnect.tayt.api.auth.SessionLookupResult;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;

final class StubAuthService implements AuthSessionService {
  @Override
  public SessionLookupResult inspectSession(
      @Nullable TaytAuthenticatedPrincipal principal, boolean staleSessionCookiePresent) {
    return new SessionLookupResult.Unauthenticated(false, staleSessionCookiePresent);
  }
}
