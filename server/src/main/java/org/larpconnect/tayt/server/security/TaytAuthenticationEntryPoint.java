package org.larpconnect.tayt.server.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.larpconnect.tayt.api.auth.SessionCookieSupport;
import org.larpconnect.tayt.api.web.ApiProblemSupport;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;

/**
 * {@link AuthenticationEntryPoint} rendering OpenAPI-valid HTTP {@code 401
 * application/problem+json} responses for unauthenticated requests to protected endpoints, clearing
 * any stale {@code tayt_session} cookie presented by the browser.
 */
final class TaytAuthenticationEntryPoint implements AuthenticationEntryPoint {
  private static final String AUTHENTICATION_REQUIRED_DETAIL = "Authentication required.";

  private final SessionCookieSupport cookieSupport;

  private TaytAuthenticationEntryPoint(SessionCookieSupport cookieSupport) {
    this.cookieSupport = cookieSupport;
  }

  static TaytAuthenticationEntryPoint create(SessionCookieSupport cookieSupport) {
    return new TaytAuthenticationEntryPoint(cookieSupport);
  }

  @Override
  public void commence(
      HttpServletRequest request,
      HttpServletResponse response,
      AuthenticationException authException)
      throws IOException {
    var cookieHeaders = ApiProblemSupport.extractHeaderValues(request, HttpHeaders.COOKIE);
    if (cookieSupport.hasSessionCookie(cookieHeaders)) {
      response.addHeader(HttpHeaders.SET_COOKIE, cookieSupport.formatClearSessionCookie());
    }
    SecurityProblemWriter.writeProblem(
        request, response, HttpStatus.UNAUTHORIZED, AUTHENTICATION_REQUIRED_DETAIL);
  }
}
