package org.larpconnect.tayt.api.auth;

import com.google.common.base.Splitter;
import java.time.Duration;
import java.util.List;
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
  private static final String OAUTH_STATE_COOKIE_PATH = AuthCeremonyRoutes.GOOGLE_CALLBACK_PATH;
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
   * Returns whether any browser session cookie header entry is present (even if empty or
   * duplicated), allowing callers to clear stale cookies when authentication fails.
   */
  public boolean hasSessionCookie(HttpHeaders headers) {
    return hasCookie(headers.get(HttpHeaders.COOKIE), settings.effectiveSessionCookieName());
  }

  /**
   * Returns whether any browser session cookie header entry is present in {@code cookieHeaders}.
   */
  public boolean hasSessionCookie(List<String> cookieHeaders) {
    return hasCookie(cookieHeaders, settings.effectiveSessionCookieName());
  }

  /**
   * Extracts the single browser session cookie value from {@code headers}, returning {@code null}
   * if absent or if ambiguous duplicate cookies of the same name are present.
   */
  public @Nullable String extractSessionToken(HttpHeaders headers) {
    return extractCookie(
        headers.get(HttpHeaders.COOKIE), settings.effectiveSessionCookieName(), SESSION_LABEL);
  }

  /**
   * Extracts the single browser session cookie value from raw {@code Cookie} header lines,
   * returning {@code null} if absent or duplicated.
   */
  public @Nullable String extractSessionToken(List<String> cookieHeaders) {
    return extractCookie(cookieHeaders, settings.effectiveSessionCookieName(), SESSION_LABEL);
  }

  /**
   * Extracts the single OIDC login correlation cookie value from {@code headers}, returning {@code
   * null} if absent or duplicated.
   */
  public @Nullable String extractOauthStateToken(HttpHeaders headers) {
    return extractCookie(
        headers.get(HttpHeaders.COOKIE),
        settings.effectiveOauthStateCookieName(),
        OAUTH_STATE_LABEL);
  }

  /**
   * Extracts the single OIDC login correlation cookie value from raw {@code Cookie} header lines,
   * returning {@code null} if absent or duplicated.
   */
  public @Nullable String extractOauthStateToken(List<String> cookieHeaders) {
    return extractCookie(
        cookieHeaders, settings.effectiveOauthStateCookieName(), OAUTH_STATE_LABEL);
  }

  /** Formats a persistent {@code Set-Cookie} header issuing the browser session cookie. */
  public String formatSessionCookie(String rawSessionToken, Duration sessionTtl) {
    return formatCookie(
        settings.effectiveSessionCookieName(), rawSessionToken, SESSION_COOKIE_PATH, sessionTtl);
  }

  /** Formats an expired {@code Set-Cookie} header clearing the browser session cookie. */
  public String formatClearSessionCookie() {
    return formatCookie(
        settings.effectiveSessionCookieName(), "", SESSION_COOKIE_PATH, Duration.ZERO);
  }

  /** Formats a short-lived {@code Set-Cookie} header issuing the OIDC login correlation cookie. */
  public String formatOauthStateCookie(String rawBindingToken, Duration ttl) {
    return formatCookie(
        settings.effectiveOauthStateCookieName(), rawBindingToken, OAUTH_STATE_COOKIE_PATH, ttl);
  }

  /** Formats an expired {@code Set-Cookie} header clearing the OIDC login correlation cookie. */
  public String formatClearOauthStateCookie() {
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

  private static boolean hasCookie(@Nullable List<String> cookieHeaders, String cookieName) {
    if (cookieHeaders == null) {
      return false;
    }
    for (var header : cookieHeaders) {
      for (var pair : COOKIE_SPLITTER.split(header)) {
        if (extractMatchingPair(pair, cookieName) != null) {
          return true;
        }
      }
    }
    return false;
  }

  private @Nullable String extractCookie(
      @Nullable List<String> cookieHeaders, String cookieName, String cookieLabel) {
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
