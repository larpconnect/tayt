package org.larpconnect.tayt.api.auth;

import com.google.common.base.Splitter;
import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;

/**
 * Extracts and formats {@code HttpOnly; SameSite=Lax} browser session and OIDC login correlation
 * cookies.
 */
final class SessionCookieSupport {
  private static final String SESSION_COOKIE_PATH = "/";
  private static final String OAUTH_STATE_COOKIE_PATH = AuthController.GOOGLE_CALLBACK_PATH;
  private static final String SAME_SITE_LAX = "Lax";
  private static final Splitter COOKIE_SPLITTER = Splitter.on(';').trimResults().omitEmptyStrings();

  private final AuthHttpSettings settings;

  private SessionCookieSupport(AuthHttpSettings settings) {
    this.settings = settings;
  }

  static SessionCookieSupport create(AuthHttpSettings settings) {
    return new SessionCookieSupport(settings);
  }

  @Nullable String extractSessionToken(HttpHeaders headers) {
    return extractCookie(headers, settings.sessionCookieName());
  }

  @Nullable String extractOauthStateToken(HttpHeaders headers) {
    return extractCookie(headers, settings.oauthStateCookieName());
  }

  String formatSessionCookie(String rawSessionToken, Duration sessionTtl) {
    return formatCookie(
        settings.sessionCookieName(), rawSessionToken, SESSION_COOKIE_PATH, sessionTtl);
  }

  String formatClearSessionCookie() {
    return formatCookie(settings.sessionCookieName(), "", SESSION_COOKIE_PATH, Duration.ZERO);
  }

  String formatOauthStateCookie(String rawBindingToken, Duration ttl) {
    return formatCookie(
        settings.oauthStateCookieName(), rawBindingToken, OAUTH_STATE_COOKIE_PATH, ttl);
  }

  String formatClearOauthStateCookie() {
    return formatCookie(
        settings.oauthStateCookieName(), "", OAUTH_STATE_COOKIE_PATH, Duration.ZERO);
  }

  private String formatCookie(String name, String value, String path, Duration maxAge) {
    return ResponseCookie.from(name, value)
        .httpOnly(true)
        .secure(settings.secureCookie())
        .sameSite(SAME_SITE_LAX)
        .path(path)
        .maxAge(maxAge)
        .build()
        .toString();
  }

  private static @Nullable String extractCookie(HttpHeaders headers, String cookieName) {
    var cookieHeaders = headers.get(HttpHeaders.COOKIE);
    if (cookieHeaders == null) {
      return null;
    }
    for (var header : cookieHeaders) {
      var token = findCookieInHeader(header, cookieName);
      if (token != null) {
        return token;
      }
    }
    return null;
  }

  private static @Nullable String findCookieInHeader(String header, String cookieName) {
    for (var pair : COOKIE_SPLITTER.split(header)) {
      var equalsIndex = pair.indexOf('=');
      if (equalsIndex > 0) {
        var name = pair.substring(0, equalsIndex).trim();
        if (cookieName.equals(name)) {
          return unquote(pair.substring(equalsIndex + 1).trim());
        }
      }
    }
    return null;
  }

  private static String unquote(String value) {
    if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
      return value.substring(1, value.length() - 1);
    }
    return value;
  }
}
