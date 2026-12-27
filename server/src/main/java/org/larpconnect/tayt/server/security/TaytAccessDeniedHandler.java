package org.larpconnect.tayt.server.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.csrf.CsrfException;

/**
 * {@link AccessDeniedHandler} rendering OpenAPI-valid HTTP {@code 403 application/problem+json}
 * responses for SPA CSRF ({@code XSRF-TOKEN} / {@code X-XSRF-TOKEN}) rejections and denied
 * authorization checks without leaking internal diagnostics.
 */
final class TaytAccessDeniedHandler implements AccessDeniedHandler {
  private static final String CSRF_DENIED_DETAIL = "Invalid or missing CSRF token.";
  private static final String ACCESS_DENIED_DETAIL = "Access denied.";

  private final Logger logger = LoggerFactory.getLogger(TaytAccessDeniedHandler.class);

  private TaytAccessDeniedHandler() {}

  static TaytAccessDeniedHandler create() {
    return new TaytAccessDeniedHandler();
  }

  @Override
  public void handle(
      HttpServletRequest request,
      HttpServletResponse response,
      AccessDeniedException accessDeniedException)
      throws IOException {
    var isCsrf = accessDeniedException instanceof CsrfException;
    var reason = isCsrf ? "csrf_token_invalid" : "access_denied";
    logger.warn("event=api.security.forbidden reason={}", reason);
    var detail = isCsrf ? CSRF_DENIED_DETAIL : ACCESS_DENIED_DETAIL;
    SecurityProblemWriter.writeProblem(request, response, HttpStatus.FORBIDDEN, detail);
  }
}
