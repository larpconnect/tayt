package org.larpconnect.tayt.server.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.api.auth.SessionCookieSupport;
import org.larpconnect.tayt.api.web.ApiProblemSupport;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.server.auth.AdminAuthBulkhead;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.logout.LogoutHandler;

/**
 * {@link LogoutHandler} deleting the SHA-256 {@code token_hash} row from {@code
 * tayt_admin.user_sessions} (cascading {@code tayt_admin.user_session_factors}) and emitting an
 * immediate {@code Set-Cookie} clearing {@code tayt_session}.
 */
final class DatabaseSessionLogoutHandler implements LogoutHandler {
  private final AdminAuthBulkhead adminAuthBulkhead;
  private final SessionCookieSupport cookieSupport;

  private DatabaseSessionLogoutHandler(
      AdminAuthBulkhead adminAuthBulkhead, SessionCookieSupport cookieSupport) {
    this.adminAuthBulkhead = adminAuthBulkhead;
    this.cookieSupport = cookieSupport;
  }

  static DatabaseSessionLogoutHandler create(
      AdminAuthBulkhead adminAuthBulkhead, SessionCookieSupport cookieSupport) {
    return new DatabaseSessionLogoutHandler(adminAuthBulkhead, cookieSupport);
  }

  @Override
  public void logout(
      HttpServletRequest request,
      HttpServletResponse response,
      @Nullable Authentication authentication) {
    var cookieHeaders = ApiProblemSupport.extractHeaderValues(request, HttpHeaders.COOKIE);
    var rawToken = cookieSupport.extractSessionToken(cookieHeaders);
    if (rawToken != null && !rawToken.isBlank()) {
      adminAuthBulkhead.deleteSession(TokenDigests.sha256(rawToken));
    }
    response.addHeader(HttpHeaders.SET_COOKIE, cookieSupport.formatClearSessionCookie());
  }
}
