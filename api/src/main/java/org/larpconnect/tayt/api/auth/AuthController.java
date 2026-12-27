package org.larpconnect.tayt.api.auth;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public Spring MVC controller exposing the OpenAPI-governed {@code GET /api/auth/session} browser
 * session inspection endpoint. Protocol ceremonies ({@code /api/auth/login/*}, {@code
 * /api/auth/callback/*}, and {@code POST /api/auth/logout}) are owned by {@code :server}'s Spring
 * Security {@code SecurityFilterChain} ({@link AuthCeremonyRoutes}).
 */
@RestController
public final class AuthController {
  /** Canonical path for browser session inspection. */
  public static final String SESSION_PATH = "/api/auth/session";

  private final AuthSessionService authSessionService;
  private final SessionCookieSupport cookieSupport;
  private final AuthHttpResponseFactory responseFactory;

  private AuthController(
      AuthSessionService authSessionService,
      SessionCookieSupport cookieSupport,
      AuthHttpResponseFactory responseFactory) {
    this.authSessionService = authSessionService;
    this.cookieSupport = cookieSupport;
    this.responseFactory = responseFactory;
  }

  /**
   * Creates a new {@link AuthController} wired with the given session service and HTTP settings.
   */
  public static AuthController create(
      AuthSessionService authSessionService, AuthHttpSettings settings) {
    var cookieSupport = SessionCookieSupport.create(settings);
    var responseFactory = AuthHttpResponseFactory.create(cookieSupport);
    return create(authSessionService, cookieSupport, responseFactory);
  }

  static AuthController create(
      AuthSessionService authSessionService,
      SessionCookieSupport cookieSupport,
      AuthHttpResponseFactory responseFactory) {
    return new AuthController(authSessionService, cookieSupport, responseFactory);
  }

  /**
   * Inspects the current Spring Security principal and returns HTTP 200 JSON describing the
   * signed-in or signed-out state without emitting HTTP 401.
   */
  @GetMapping(path = SESSION_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<AuthSessionResponse> session(
      @AuthenticationPrincipal @Nullable TaytAuthenticatedPrincipal principal,
      @RequestHeader HttpHeaders headers) {
    var staleSessionCookiePresent = cookieSupport.hasSessionCookie(headers);
    var lookupResult = authSessionService.inspectSession(principal, staleSessionCookiePresent);
    return responseFactory.sessionResponse(lookupResult);
  }
}
