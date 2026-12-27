package org.larpconnect.tayt.server.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.larpconnect.tayt.api.auth.AuthHttpSettings;
import org.larpconnect.tayt.api.auth.SessionCookieSupport;
import org.larpconnect.tayt.api.web.ApiProblemSupport;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.server.auth.AdminAuthBulkhead;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;

/**
 * {@link AuthenticationSuccessHandler} completing {@code GET /api/auth/callback/google} by deleting
 * any superseded prior {@code tayt_session} row (best-effort), setting the new {@code HttpOnly;
 * SameSite=Lax; Path=/} session cookie, expiring the single-use {@code tayt_oauth_state} cookie,
 * and issuing an HTTP {@code 302} redirect to {@code /}.
 */
final class TaytOauth2AuthenticationSuccessHandler implements AuthenticationSuccessHandler {
  private static final String ROOT_REDIRECT_LOCATION = "/";

  private final Logger logger =
      LoggerFactory.getLogger(TaytOauth2AuthenticationSuccessHandler.class);
  private final AdminAuthBulkhead adminAuthBulkhead;
  private final AuthHttpSettings authHttpSettings;
  private final SessionCookieSupport cookieSupport;

  private TaytOauth2AuthenticationSuccessHandler(
      AdminAuthBulkhead adminAuthBulkhead,
      AuthHttpSettings authHttpSettings,
      SessionCookieSupport cookieSupport) {
    this.adminAuthBulkhead = adminAuthBulkhead;
    this.authHttpSettings = authHttpSettings;
    this.cookieSupport = cookieSupport;
  }

  static TaytOauth2AuthenticationSuccessHandler create(
      AdminAuthBulkhead adminAuthBulkhead,
      AuthHttpSettings authHttpSettings,
      SessionCookieSupport cookieSupport) {
    return new TaytOauth2AuthenticationSuccessHandler(
        adminAuthBulkhead, authHttpSettings, cookieSupport);
  }

  @Override
  public void onAuthenticationSuccess(
      HttpServletRequest request, HttpServletResponse response, Authentication authentication) {
    if (!(authentication.getPrincipal() instanceof TaytOidcUser oidcUser)) {
      throw new IllegalStateException("Expected TaytOidcUser principal on OAuth2 success");
    }
    revokeSupersededSession(request);
    response.addHeader(
        HttpHeaders.SET_COOKIE,
        cookieSupport.formatSessionCookie(
            oidcUser.rawSessionToken(), authHttpSettings.sessionTtl()));
    response.addHeader(HttpHeaders.SET_COOKIE, cookieSupport.formatClearOauthStateCookie());
    response.setHeader(HttpHeaders.CACHE_CONTROL, ApiProblemSupport.NO_STORE_CACHE_CONTROL);
    response.setStatus(HttpServletResponse.SC_FOUND);
    response.setHeader(HttpHeaders.LOCATION, ROOT_REDIRECT_LOCATION);
  }

  private void revokeSupersededSession(HttpServletRequest request) {
    var cookieHeaders = ApiProblemSupport.extractHeaderValues(request, HttpHeaders.COOKIE);
    var priorRawToken = cookieSupport.extractSessionToken(cookieHeaders);
    if (priorRawToken == null || priorRawToken.isBlank()) {
      return;
    }
    try {
      adminAuthBulkhead.deleteSession(TokenDigests.sha256(priorRawToken));
    } catch (RuntimeException ex) {
      logger.warn(
          "event=auth.login.superseded_session_revoke_failed exception={}",
          ex.getClass().getSimpleName());
    }
  }
}
