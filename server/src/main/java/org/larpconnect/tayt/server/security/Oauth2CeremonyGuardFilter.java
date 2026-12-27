package org.larpconnect.tayt.server.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.time.Clock;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.api.auth.AuthCeremonyRoutes;
import org.larpconnect.tayt.api.auth.SessionCookieSupport;
import org.larpconnect.tayt.api.web.ApiProblemSupport;
import org.larpconnect.tayt.api.web.InvalidRequestPathException;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.server.auth.AdminAuthBulkhead;
import org.larpconnect.tayt.server.auth.AuthFlowSupport;
import org.larpconnect.tayt.server.auth.GoogleOidcSettings;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Security-chain guard running immediately before Spring Security's OAuth2 authorization and
 * callback filters. Enforces optional-at-boot fail-closed {@code 503} responses, login concurrency
 * bulkheading, duplicate-rejecting OpenAPI callback parameter validation, upstream {@code error}
 * handshake consumption, and missing browser correlation cookie {@code 401} rejections.
 */
final class Oauth2CeremonyGuardFilter extends OncePerRequestFilter {
  private static final String NOT_CONFIGURED_DETAIL = "Google sign-in is not configured";
  private static final String INVALID_PATH_DETAIL = "Invalid request path.";
  private static final String UPSTREAM_ERROR_DETAIL =
      "Google authentication was cancelled or failed";
  private static final String MISSING_COOKIE_DETAIL = "Missing authentication correlation cookie";

  private final GoogleOidcSettings googleOidcSettings;
  private final GoogleLoginInitiator loginInitiator;
  private final AdminAuthBulkhead adminAuthBulkhead;
  private final SessionCookieSupport cookieSupport;
  private final Clock clock;

  private Oauth2CeremonyGuardFilter(
      GoogleOidcSettings googleOidcSettings,
      GoogleLoginInitiator loginInitiator,
      AdminAuthBulkhead adminAuthBulkhead,
      SessionCookieSupport cookieSupport,
      Clock clock) {
    this.googleOidcSettings = googleOidcSettings;
    this.loginInitiator = loginInitiator;
    this.adminAuthBulkhead = adminAuthBulkhead;
    this.cookieSupport = cookieSupport;
    this.clock = clock;
  }

  static Oauth2CeremonyGuardFilter create(
      GoogleOidcSettings googleOidcSettings,
      GoogleLoginInitiator loginInitiator,
      AdminAuthBulkhead adminAuthBulkhead,
      SessionCookieSupport cookieSupport,
      Clock clock) {
    return new Oauth2CeremonyGuardFilter(
        googleOidcSettings, loginInitiator, adminAuthBulkhead, cookieSupport, clock);
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    if (!"GET".equalsIgnoreCase(request.getMethod())) {
      filterChain.doFilter(request, response);
      return;
    }
    String normalizedPath;
    try {
      normalizedPath = ApiProblemSupport.normalizeGuardPath(request);
    } catch (InvalidRequestPathException ex) {
      SecurityProblemWriter.writeProblem(
          request, response, HttpStatus.BAD_REQUEST, INVALID_PATH_DETAIL);
      return;
    }
    if (AuthCeremonyRoutes.GOOGLE_LOGIN_PATH.equals(normalizedPath)) {
      handleGoogleLoginStart(request, response, filterChain);
    } else if (AuthCeremonyRoutes.GOOGLE_CALLBACK_PATH.equals(normalizedPath)) {
      handleGoogleCallback(request, response, filterChain);
    } else {
      filterChain.doFilter(request, response);
    }
  }

  private void handleGoogleLoginStart(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    switch (loginInitiator.prepareLogin()) {
      case GoogleLoginPreparation.Prepared prepared -> {
        request.setAttribute(SecurityRequestAttributes.PREPARED_GOOGLE_LOGIN, prepared);
        response.setHeader(HttpHeaders.CACHE_CONTROL, ApiProblemSupport.NO_STORE_CACHE_CONTROL);
        filterChain.doFilter(request, response);
      }
      case GoogleLoginPreparation.Unavailable(var detail) ->
          SecurityProblemWriter.writeProblem(
              request, response, HttpStatus.SERVICE_UNAVAILABLE, detail);
    }
  }

  private void handleGoogleCallback(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    if (!googleOidcSettings.isConfigured()) {
      SecurityProblemWriter.writeProblem(
          request, response, HttpStatus.SERVICE_UNAVAILABLE, NOT_CONFIGURED_DETAIL);
      return;
    }
    var rawBinding = extractBindingCookie(request);
    var validation =
        AuthFlowSupport.validateCallbackParameters(
            request.getParameterValues(OAuth2ParameterNames.CODE),
            request.getParameterValues(OAuth2ParameterNames.STATE),
            request.getParameterValues(OAuth2ParameterNames.ERROR),
            request.getParameterValues(OAuth2ParameterNames.ERROR_DESCRIPTION),
            rawBinding);
    routeCallbackValidation(request, response, filterChain, validation, rawBinding);
  }

  private void routeCallbackValidation(
      HttpServletRequest request,
      HttpServletResponse response,
      FilterChain filterChain,
      AuthFlowSupport.CallbackValidation validation,
      @Nullable String rawBinding)
      throws ServletException, IOException {
    switch (validation) {
      case AuthFlowSupport.CallbackValidation.Valid ignored ->
          filterChain.doFilter(request, response);
      case AuthFlowSupport.CallbackValidation.InvalidParams(var detail) ->
          SecurityProblemWriter.writeProblem(request, response, HttpStatus.BAD_REQUEST, detail);
      case AuthFlowSupport.CallbackValidation.UpstreamError(var state) ->
          handleUpstreamErrorCallback(request, response, state, rawBinding);
      case AuthFlowSupport.CallbackValidation.MissingCookie ignored ->
          SecurityProblemWriter.writeProblem(
              request, response, HttpStatus.UNAUTHORIZED, MISSING_COOKIE_DETAIL);
    }
  }

  private void handleUpstreamErrorCallback(
      HttpServletRequest request,
      HttpServletResponse response,
      @Nullable String state,
      @Nullable String rawBinding)
      throws IOException {
    if (state != null && !state.isBlank() && rawBinding != null && !rawBinding.isBlank()) {
      var consumed =
          adminAuthBulkhead.consumeAuthorizationRequest(
              TokenDigests.sha256(state), TokenDigests.sha256(rawBinding), clock.instant());
      if (consumed.isPresent()) {
        response.addHeader(HttpHeaders.SET_COOKIE, cookieSupport.formatClearOauthStateCookie());
      }
    }
    SecurityProblemWriter.writeProblem(
        request, response, HttpStatus.BAD_REQUEST, UPSTREAM_ERROR_DETAIL);
  }

  private @Nullable String extractBindingCookie(HttpServletRequest request) {
    var cookieHeaders = ApiProblemSupport.extractHeaderValues(request, HttpHeaders.COOKIE);
    return cookieSupport.extractOauthStateToken(cookieHeaders);
  }
}
