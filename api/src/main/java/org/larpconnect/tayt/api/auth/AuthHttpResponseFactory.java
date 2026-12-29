package org.larpconnect.tayt.api.auth;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/**
 * Pure HTTP response mapper converting {@link AuthSessionService} sealed outcomes into
 * OpenAPI-conformant {@link ResponseEntity} instances with {@code Cache-Control: no-store}.
 */
final class AuthHttpResponseFactory {
  private final SessionCookieSupport cookieSupport;

  private AuthHttpResponseFactory(SessionCookieSupport cookieSupport) {
    this.cookieSupport = cookieSupport;
  }

  static AuthHttpResponseFactory create(SessionCookieSupport cookieSupport) {
    return new AuthHttpResponseFactory(cookieSupport);
  }

  ResponseEntity<AuthSessionResponse> sessionResponse(SessionLookupResult result) {
    return switch (result) {
      case SessionLookupResult.Authenticated(
              var googleLoginEnabled,
              var user,
              var studioRegistration) ->
          okSession(
              new AuthSessionResponse.Authenticated(googleLoginEnabled, user, studioRegistration),
              false);
      case SessionLookupResult.Unauthenticated(var googleLoginEnabled, var clearCookie) ->
          okSession(new AuthSessionResponse.Unauthenticated(googleLoginEnabled), clearCookie);
    };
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
}
