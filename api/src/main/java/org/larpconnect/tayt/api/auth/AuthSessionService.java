package org.larpconnect.tayt.api.auth;

import org.jspecify.annotations.Nullable;

/**
 * Port interface decoupling the {@code :api} {@code GET /api/auth/session} endpoint from {@code
 * :server} session projection and {@code :database} RLS user account reads.
 */
public interface AuthSessionService {
  /**
   * Evaluates the optional authenticated principal resolved by Spring Security and returns the
   * current browser session state without issuing HTTP 401.
   *
   * @param principal authenticated User principal from {@code SecurityContext}, or {@code null}
   *     when no active session was resolved
   * @param staleSessionCookiePresent whether the request carried a session cookie that did not
   *     resolve to an active session
   * @return authenticated user projection or unauthenticated status with cookie-clear flag
   */
  SessionLookupResult inspectSession(
      @Nullable TaytAuthenticatedPrincipal principal, boolean staleSessionCookiePresent);
}
