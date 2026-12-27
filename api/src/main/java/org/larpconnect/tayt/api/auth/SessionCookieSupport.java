package org.larpconnect.tayt.api.auth;

import com.google.common.base.Splitter;
import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;

/**
 * Extracts and formats {@code HttpOnly; SameSite=Lax} browser session and OIDC login correlation
 * cookies, rejecting ambiguous duplicate cookies of the same name.
 */
public final class SessionCookieSupport {
  private static final String SESSION_COOKIE_PATH = "/";
  private static final String OAUTH_STATE_COOKIE_PATH = AuthController.GOOGLE_CALLBACK_PATH;
  private static final String SAME_SITE_LAX = "Lax";
  private static final String SESSION_LABEL = "session";
  private static final String OAUTH_STATE_LABEL = "oauth_state";
  private static final Splitter COOKIE_SPLITTER = Splitter.on(';').trimResults().omitEmptyStrings();

  private final Logger logger = LoggerFactory.getLogger(SessionCookieSupport.class);
  private final AuthHttpSettings settings;

  private SessionCookieSupport(AuthHttpSettings settings) {
    this.settings = settings;
  }

  /** Creates a new {@link SessionCookieSupport} bound to the given HTTP authentication settings. */
  public static SessionCookieSupport create(AuthHttpSettings settings) {
    return new SessionCookieSupport(settings);
  }

  /**
   * Extracts the single browser session cookie value from {@code headers}, returning {@code null}
   * if absent or if ambiguous duplicate cookies of the same name are present.
   */
  public @Nullable String extractSessionToken(HttpHeaders headers) {
    return extractCookie(headers, settings.effectiveSessionCookieName(), SESSION_LABEL);
  }

  @Nullable String extractOauthStateToken(HttpHeaders headers) {
    return extractCookie(headers, settings.effectiveOauthStateCookieName(), OAUTH_STATE_LABEL);
  }

  String formatSessionCookie(String rawSessionToken, Duration sessionTtl) {
    return formatCookie(
        settings.effectiveSessionCookieName(), rawSessionToken, SESSION_COOKIE_PATH, sessionTtl);
  }

  /** Formats an expired {@code Set-Cookie} header clearing the browser session cookie. */
  public String formatClearSessionCookie() {
    return formatCookie(
        settings.effectiveSessionCookieName(), "", SESSION_COOKIE_PATH, Duration.ZERO);
  }

  String formatOauthStateCookie(String rawBindingToken, Duration ttl) {
    return formatCookie(
        settings.effectiveOauthStateCookieName(), rawBindingToken, OAUTH_STATE_COOKIE_PATH, ttl);
  }

  String formatClearOauthStateCookie() {
    return formatCookie(
        settings.effectiveOauthStateCookieName(), "", OAUTH_STATE_COOKIE_PATH, Duration.ZERO);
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

  private @Nullable String extractCookie(
      HttpHeaders headers, String cookieName, String cookieLabel) {
    var cookieHeaders = headers.get(HttpHeaders.COOKIE);
    if (cookieHeaders == null) {
      return null;
    }
    @Nullable String foundValue = null;
    var matchCount = 0;
    for (var header : cookieHeaders) {
      for (var pair : COOKIE_SPLITTER.split(header)) {
        var value = extractMatchingPair(pair, cookieName);
        if (value != null) {
          foundValue = value;
          matchCount++;
          if (matchCount > 1) {
            logger.warn("event=auth.cookie.duplicate_rejected cookie={}", cookieLabel);
            return null;
          }
        }
      }
    }
    return foundValue;
  }

  private static @Nullable String extractMatchingPair(String pair, String cookieName) {
    var equalsIndex = pair.indexOf('=');
    if (equalsIndex <= 0) {
      return null;
    }
    var name = pair.substring(0, equalsIndex).trim();
    if (!cookieName.equals(name)) {
      return null;
    }
    return unquote(pair.substring(equalsIndex + 1).trim());
  }

  private static String unquote(String value) {
    if (value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")) {
      return value.substring(1, value.length() - 1);
    }
    return value;
  }
}
