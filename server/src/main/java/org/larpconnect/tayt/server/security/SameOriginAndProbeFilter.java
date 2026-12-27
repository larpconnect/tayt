package org.larpconnect.tayt.server.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.api.auth.AuthCeremonyRoutes;
import org.larpconnect.tayt.api.auth.SameOriginRequestValidator;
import org.larpconnect.tayt.api.auth.SessionCookieSupport;
import org.larpconnect.tayt.api.web.ApiProblemSupport;
import org.larpconnect.tayt.api.web.InvalidRequestPathException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.resilience.InvocationRejectedException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Security-chain filter executing before {@link CsrfFilter} to skip eager CSRF cookie emission on
 * probes and OAuth ceremonies, enforce same-origin checks, and sanitize filter-chain exceptions.
 */
final class SameOriginAndProbeFilter extends OncePerRequestFilter {
  private static final String HEALTHZ_PATH = "/healthz";
  private static final String SEC_FETCH_SITE_HEADER = "Sec-Fetch-Site";
  private static final String ACTUATOR_HEALTH_PREFIX = "/actuator/health";
  private static final String V1_ROOT_PATH = "/api/v1";
  private static final String V1_PREFIX_PATH = "/api/v1/";
  private static final String INVALID_PATH_DETAIL = "Invalid request path.";
  private static final String INTERNAL_ERROR_DETAIL = "An unexpected internal error occurred";

  private final Logger filterLogger = LoggerFactory.getLogger(SameOriginAndProbeFilter.class);
  private final SameOriginRequestValidator sameOriginValidator;
  private final SessionCookieSupport cookieSupport;

  private SameOriginAndProbeFilter(
      SameOriginRequestValidator sameOriginValidator, SessionCookieSupport cookieSupport) {
    this.sameOriginValidator = sameOriginValidator;
    this.cookieSupport = cookieSupport;
  }

  static SameOriginAndProbeFilter create(
      SameOriginRequestValidator sameOriginValidator, SessionCookieSupport cookieSupport) {
    return new SameOriginAndProbeFilter(sameOriginValidator, cookieSupport);
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    String normalizedPath;
    try {
      normalizedPath = ApiProblemSupport.normalizeGuardPath(request);
    } catch (InvalidRequestPathException ex) {
      SecurityProblemWriter.writeProblem(
          request, response, HttpStatus.BAD_REQUEST, INVALID_PATH_DETAIL);
      return;
    }
    if (shouldSkipCsrfCookieEmission(request.getMethod(), normalizedPath)) {
      CsrfFilter.skipRequest(request);
    }
    if (requiresSameOriginCheck(request.getMethod(), normalizedPath)
        && !isAllowedOrigin(request, response)) {
      return;
    }
    proceedCatchingFilterFailures(request, response, filterChain);
  }

  private boolean isAllowedOrigin(HttpServletRequest request, HttpServletResponse response)
      throws IOException {
    var originHeaders = ApiProblemSupport.extractHeaderValues(request, HttpHeaders.ORIGIN);
    var secFetchSiteHeaders = ApiProblemSupport.extractHeaderValues(request, SEC_FETCH_SITE_HEADER);
    var rejectionDetail =
        sameOriginValidator.routeHeaders(
            originHeaders, secFetchSiteHeaders, () -> (@Nullable String) null, detail -> detail);
    if (rejectionDetail != null) {
      SecurityProblemWriter.writeProblem(request, response, HttpStatus.FORBIDDEN, rejectionDetail);
      return false;
    }
    return true;
  }

  private void proceedCatchingFilterFailures(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    try {
      filterChain.doFilter(request, response);
    } catch (AuthenticationException | AccessDeniedException ex) {
      throw ex;
    } catch (InvocationRejectedException ex) {
      handleBusyException(request, response, ex);
    } catch (RuntimeException ex) {
      handleUnexpectedException(request, response, ex);
    }
  }

  private void handleBusyException(
      HttpServletRequest request, HttpServletResponse response, InvocationRejectedException ex)
      throws IOException {
    if (response.isCommitted()) {
      throw ex;
    }
    clearConsumedHandshakeCookie(request, response);
    var instance = ApiProblemSupport.resolveSafeInstance(request);
    filterLogger.warn("event=api.request.rejected reason=concurrency_limit path={}", instance);
    SecurityProblemWriter.writeBusyProblem(request, response);
  }

  private void handleUnexpectedException(
      HttpServletRequest request, HttpServletResponse response, RuntimeException ex)
      throws IOException {
    if (response.isCommitted()) {
      throw ex;
    }
    clearConsumedHandshakeCookie(request, response);
    var instance = ApiProblemSupport.resolveSafeInstance(request);
    filterLogger.error(
        "event=api.request.failed path={} exception={}",
        instance,
        ex.getClass().getSimpleName(),
        ex);
    SecurityProblemWriter.writeProblem(
        request, response, HttpStatus.INTERNAL_SERVER_ERROR, INTERNAL_ERROR_DETAIL);
  }

  private void clearConsumedHandshakeCookie(
      HttpServletRequest request, HttpServletResponse response) {
    if (Boolean.TRUE.equals(request.getAttribute(SecurityRequestAttributes.CONSUMED_HANDSHAKE))) {
      response.addHeader(HttpHeaders.SET_COOKIE, cookieSupport.formatClearOauthStateCookie());
    }
  }

  static boolean shouldSkipCsrfCookieEmission(@Nullable String method, String normalizedPath) {
    if (HEALTHZ_PATH.equals(normalizedPath)) {
      return true;
    }
    if (!"GET".equalsIgnoreCase(method) && !"HEAD".equalsIgnoreCase(method)) {
      return false;
    }
    return ACTUATOR_HEALTH_PREFIX.equals(normalizedPath)
        || normalizedPath.startsWith(ACTUATOR_HEALTH_PREFIX + "/")
        || normalizedPath.startsWith(AuthCeremonyRoutes.LOGIN_BASE_URI + "/")
        || normalizedPath.startsWith(AuthCeremonyRoutes.CALLBACK_BASE_URI + "/");
  }

  static boolean requiresSameOriginCheck(@Nullable String method, String normalizedPath) {
    if (!isMutatingMethod(method)) {
      return false;
    }
    return AuthCeremonyRoutes.LOGOUT_PATH.equals(normalizedPath)
        || V1_ROOT_PATH.equals(normalizedPath)
        || normalizedPath.startsWith(V1_PREFIX_PATH);
  }

  private static boolean isMutatingMethod(@Nullable String method) {
    return "POST".equalsIgnoreCase(method)
        || "PATCH".equalsIgnoreCase(method)
        || "PUT".equalsIgnoreCase(method)
        || "DELETE".equalsIgnoreCase(method);
  }
}
