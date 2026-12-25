package org.larpconnect.tayt.api.auth;

import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public Spring MVC controller exposing the OpenAPI-governed {@code /api/auth/*} browser
 * authentication endpoints.
 */
@RestController
public final class AuthController {
  /** Canonical path for browser session inspection. */
  public static final String SESSION_PATH = "/api/auth/session";

  /** Canonical path for initiating Google OIDC login. */
  public static final String GOOGLE_LOGIN_PATH = "/api/auth/login/google";

  /** Canonical path for completing Google OIDC authorization callbacks. */
  public static final String GOOGLE_CALLBACK_PATH = "/api/auth/callback/google";

  /** Canonical path for revoking an active browser session. */
  public static final String LOGOUT_PATH = "/api/auth/logout";

  private static final String SEC_FETCH_SITE_HEADER = "Sec-Fetch-Site";

  private final AuthService authService;
  private final SessionCookieSupport cookieSupport;
  private final LogoutOriginValidator originValidator;
  private final AuthHttpResponseFactory responseFactory;

  private AuthController(
      AuthService authService,
      SessionCookieSupport cookieSupport,
      LogoutOriginValidator originValidator,
      AuthHttpResponseFactory responseFactory) {
    this.authService = authService;
    this.cookieSupport = cookieSupport;
    this.originValidator = originValidator;
    this.responseFactory = responseFactory;
  }

  /** Creates a new {@link AuthController} wired with the given service port and HTTP settings. */
  public static AuthController create(AuthService authService, AuthHttpSettings settings) {
    var cookieSupport = SessionCookieSupport.create(settings);
    var originValidator = LogoutOriginValidator.create(settings);
    var responseFactory = AuthHttpResponseFactory.create(cookieSupport);
    return create(authService, cookieSupport, originValidator, responseFactory);
  }

  static AuthController create(
      AuthService authService,
      SessionCookieSupport cookieSupport,
      LogoutOriginValidator originValidator,
      AuthHttpResponseFactory responseFactory) {
    return new AuthController(authService, cookieSupport, originValidator, responseFactory);
  }

  /**
   * Inspects the current browser session cookie and returns HTTP 200 JSON describing the signed-in
   * or signed-out state without emitting HTTP 401.
   */
  @GetMapping(path = SESSION_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<AuthSessionResponse> session(@RequestHeader HttpHeaders headers) {
    var rawSessionToken = cookieSupport.extractSessionToken(headers);
    var lookupResult = authService.inspectSession(rawSessionToken);
    return responseFactory.sessionResponse(lookupResult);
  }

  /**
   * Initiates Google OIDC login, responding with HTTP 302 {@code Location} or HTTP 503 {@code
   * application/problem+json} when unconfigured or unavailable.
   */
  @GetMapping(path = GOOGLE_LOGIN_PATH)
  public ResponseEntity<?> initiateGoogleLogin() {
    var loginResult = authService.initiateGoogleLogin();
    return responseFactory.loginResponse(loginResult);
  }

  /**
   * Completes the Google OIDC authorization code callback, verifying the browser-bound {@code
   * tayt_oauth_state} cookie and returning HTTP 302 to {@code /} with an {@code HttpOnly;
   * SameSite=Lax} session cookie (and expired correlation cookie) or an RFC 9457 error response.
   */
  @GetMapping(path = GOOGLE_CALLBACK_PATH)
  public ResponseEntity<?> handleGoogleCallback(
      @RequestParam(name = "code", required = false) @Nullable String code,
      @RequestParam(name = "state", required = false) @Nullable String state,
      @RequestParam(name = "error", required = false) @Nullable String error,
      @RequestParam(name = "error_description", required = false) @Nullable String errorDescription,
      @RequestHeader HttpHeaders headers) {
    var rawBindingToken = cookieSupport.extractOauthStateToken(headers);
    var callbackResult =
        authService.completeGoogleCallback(code, state, rawBindingToken, error, errorDescription);
    return responseFactory.callbackResponse(callbackResult);
  }

  /**
   * Validates same-origin request headers, revokes the matching server-side session, expires the
   * browser session cookie, and returns HTTP 204 (or HTTP 403 on cross-site/mismatched origin).
   */
  @PostMapping(path = LOGOUT_PATH)
  public ResponseEntity<?> logout(
      @RequestHeader(name = HttpHeaders.ORIGIN, required = false) @Nullable String origin,
      @RequestHeader(name = SEC_FETCH_SITE_HEADER, required = false) @Nullable String secFetchSite,
      @RequestHeader HttpHeaders headers) {
    return originValidator.route(
        origin, secFetchSite, () -> executeLogout(headers), responseFactory::logoutForbidden);
  }

  private ResponseEntity<Void> executeLogout(HttpHeaders headers) {
    var rawSessionToken = cookieSupport.extractSessionToken(headers);
    authService.logout(rawSessionToken);
    return responseFactory.logoutNoContent();
  }
}
