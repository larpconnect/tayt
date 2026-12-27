package org.larpconnect.tayt.server.security;

import com.google.common.base.Throwables;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.larpconnect.tayt.api.auth.SessionCookieSupport;
import org.larpconnect.tayt.server.auth.OidcJwksUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;

/**
 * {@link AuthenticationFailureHandler} rendering OpenAPI-valid RFC 9457 {@code
 * application/problem+json} responses ({@code 400}, {@code 401}, {@code 409}, or {@code 503}) on
 * failed OAuth2 callback ceremonies while expiring {@code tayt_oauth_state} iff TX 1 consumed an
 * initiating handshake for this request.
 */
final class TaytOauth2AuthenticationFailureHandler implements AuthenticationFailureHandler {
  private static final String INVALID_REQUEST_DETAIL = "Invalid OAuth callback parameters";
  private static final String INVALID_HANDSHAKE_DETAIL =
      "Invalid or expired authentication request";
  private static final String JWKS_UNAVAILABLE_DETAIL =
      "OIDC identity verification keys are currently unavailable";

  private final Logger logger =
      LoggerFactory.getLogger(TaytOauth2AuthenticationFailureHandler.class);
  private final SessionCookieSupport cookieSupport;

  private TaytOauth2AuthenticationFailureHandler(SessionCookieSupport cookieSupport) {
    this.cookieSupport = cookieSupport;
  }

  static TaytOauth2AuthenticationFailureHandler create(SessionCookieSupport cookieSupport) {
    return new TaytOauth2AuthenticationFailureHandler(cookieSupport);
  }

  @Override
  public void onAuthenticationFailure(
      HttpServletRequest request, HttpServletResponse response, AuthenticationException exception)
      throws IOException {
    if (Boolean.TRUE.equals(request.getAttribute(SecurityRequestAttributes.CONSUMED_HANDSHAKE))) {
      response.addHeader(HttpHeaders.SET_COOKIE, cookieSupport.formatClearOauthStateCookie());
    }
    var mapped = classifyFailure(exception);
    logger.warn(
        "event=auth.callback.failed status={} exception={}",
        mapped.status().value(),
        exception.getClass().getSimpleName());
    SecurityProblemWriter.writeProblem(request, response, mapped.status(), mapped.detail());
  }

  static FailureMapping classifyFailure(AuthenticationException exception) {
    if (exception instanceof TaytOauth2ProblemException problem) {
      return new FailureMapping(problem.status(), problem.detail());
    }
    if (hasCause(exception, OidcJwksUnavailableException.class)) {
      return new FailureMapping(HttpStatus.SERVICE_UNAVAILABLE, JWKS_UNAVAILABLE_DETAIL);
    }
    if (exception instanceof OAuth2AuthenticationException oauth2
        && OAuth2ErrorCodes.INVALID_REQUEST.equals(oauth2.getError().getErrorCode())) {
      return new FailureMapping(HttpStatus.BAD_REQUEST, INVALID_REQUEST_DETAIL);
    }
    return new FailureMapping(HttpStatus.UNAUTHORIZED, INVALID_HANDSHAKE_DETAIL);
  }

  private static boolean hasCause(Throwable throwable, Class<? extends Throwable> targetType) {
    for (var current : Throwables.getCausalChain(throwable)) {
      if (targetType.isInstance(current)) {
        return true;
      }
    }
    return false;
  }

  record FailureMapping(HttpStatus status, String detail) {}
}
