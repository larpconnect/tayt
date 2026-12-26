package org.larpconnect.tayt.api.auth;

import java.net.URI;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/**
 * Pure HTTP response mapper converting {@link AuthService} sealed outcomes into OpenAPI-conformant
 * {@link ResponseEntity} instances with explicit RFC 9457 {@code instance} URIs and {@code
 * Cache-Control: no-store}.
 */
final class AuthHttpResponseFactory {
  static final URI ABOUT_BLANK_TYPE = URI.create("about:blank");
  static final URI ROOT_REDIRECT = URI.create("/");
  static final URI LOGIN_INSTANCE = URI.create(AuthController.GOOGLE_LOGIN_PATH);
  static final URI CALLBACK_INSTANCE = URI.create(AuthController.GOOGLE_CALLBACK_PATH);
  static final URI LOGOUT_INSTANCE = URI.create(AuthController.LOGOUT_PATH);

  private final SessionCookieSupport cookieSupport;

  private AuthHttpResponseFactory(SessionCookieSupport cookieSupport) {
    this.cookieSupport = cookieSupport;
  }

  static AuthHttpResponseFactory create(SessionCookieSupport cookieSupport) {
    return new AuthHttpResponseFactory(cookieSupport);
  }

  ResponseEntity<AuthSessionResponse> sessionResponse(SessionLookupResult result) {
    return switch (result) {
      case SessionLookupResult.Authenticated(var googleLoginEnabled, var user) ->
          okSession(new AuthSessionResponse.Authenticated(googleLoginEnabled, user), false);
      case SessionLookupResult.Unauthenticated(var googleLoginEnabled, var clearCookie) ->
          okSession(new AuthSessionResponse.Unauthenticated(googleLoginEnabled), clearCookie);
    };
  }

  ResponseEntity<?> loginResponse(LoginStartResult result) {
    return switch (result) {
      case LoginStartResult.Redirect(
              var authorizationUri,
              var browserBindingToken,
              var browserBindingTtl) ->
          loginRedirect(
              authorizationUri,
              cookieSupport.formatOauthStateCookie(browserBindingToken, browserBindingTtl));
      case LoginStartResult.Unavailable(var detail) ->
          problem(HttpStatus.SERVICE_UNAVAILABLE, detail, LOGIN_INSTANCE);
    };
  }

  ResponseEntity<?> callbackResponse(CallbackResult result) {
    return switch (result) {
      case CallbackResult.Authenticated(var rawSessionToken, var sessionTtl) ->
          callbackSuccessRedirect(
              cookieSupport.formatSessionCookie(rawSessionToken, sessionTtl),
              cookieSupport.formatClearOauthStateCookie());
      case CallbackResult.BadRequest(var detail, var clearCookie) ->
          callbackProblem(HttpStatus.BAD_REQUEST, detail, clearCookie);
      case CallbackResult.Unauthorized(var detail, var clearCookie) ->
          callbackProblem(HttpStatus.UNAUTHORIZED, detail, clearCookie);
      case CallbackResult.Conflict(var detail, var clearCookie) ->
          callbackProblem(HttpStatus.CONFLICT, detail, clearCookie);
      case CallbackResult.Unavailable(var detail, var clearCookie) ->
          callbackProblem(HttpStatus.SERVICE_UNAVAILABLE, detail, clearCookie);
    };
  }

  ResponseEntity<Void> logoutNoContent() {
    return ResponseEntity.noContent()
        .cacheControl(CacheControl.noStore())
        .header(HttpHeaders.SET_COOKIE, cookieSupport.formatClearSessionCookie())
        .build();
  }

  ResponseEntity<AuthProblemResponse> logoutForbidden(String detail) {
    return problem(HttpStatus.FORBIDDEN, detail, LOGOUT_INSTANCE);
  }

  private ResponseEntity<AuthSessionResponse> okSession(
      AuthSessionResponse body, boolean clearCookie) {
    var builder =
        ResponseEntity.ok()
            .contentType(MediaType.APPLICATION_JSON)
            .cacheControl(CacheControl.noStore());
    if (clearCookie) {
      builder.header(HttpHeaders.SET_COOKIE, cookieSupport.formatClearSessionCookie());
    }
    return builder.body(body);
  }

  private ResponseEntity<Void> loginRedirect(URI location, String oauthStateCookieHeader) {
    return ResponseEntity.status(HttpStatus.FOUND)
        .location(location)
        .header(HttpHeaders.SET_COOKIE, oauthStateCookieHeader)
        .cacheControl(CacheControl.noStore())
        .build();
  }

  private ResponseEntity<Void> callbackSuccessRedirect(
      String sessionCookieHeader, String clearOauthStateCookieHeader) {
    return ResponseEntity.status(HttpStatus.FOUND)
        .location(ROOT_REDIRECT)
        .headers(headers -> {
          headers.add(HttpHeaders.SET_COOKIE, sessionCookieHeader);
          headers.add(HttpHeaders.SET_COOKIE, clearOauthStateCookieHeader);
        })
        .cacheControl(CacheControl.noStore())
        .build();
  }

  private ResponseEntity<AuthProblemResponse> callbackProblem(
      HttpStatus status, String detail, boolean clearOauthStateCookie) {
    var payload =
        new AuthProblemResponse(
            ABOUT_BLANK_TYPE, status.getReasonPhrase(), status.value(), detail, CALLBACK_INSTANCE);
    var builder =
        ResponseEntity.status(status)
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .cacheControl(CacheControl.noStore());
    if (clearOauthStateCookie) {
      builder.header(HttpHeaders.SET_COOKIE, cookieSupport.formatClearOauthStateCookie());
    }
    return builder.body(payload);
  }

  private ResponseEntity<AuthProblemResponse> problem(
      HttpStatus status, String detail, URI instance) {
    var payload =
        new AuthProblemResponse(
            ABOUT_BLANK_TYPE, status.getReasonPhrase(), status.value(), detail, instance);
    return ResponseEntity.status(status)
        .contentType(MediaType.APPLICATION_PROBLEM_JSON)
        .cacheControl(CacheControl.noStore())
        .body(payload);
  }
}
