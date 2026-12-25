package org.larpconnect.tayt.api.auth;

import com.google.errorprone.annotations.Immutable;
import java.net.URI;
import java.time.Duration;
import java.util.Locale;

/**
 * Immutable HTTP-layer authentication settings governing session and OIDC state cookie attributes
 * and same-origin logout checks.
 *
 * @param publicBaseUrl canonical public HTTP(S) base URL of the application (for example {@code
 *     http://localhost:8080})
 * @param sessionCookieName name of the {@code HttpOnly} browser session cookie
 * @param sessionTtl default positive session lifetime
 * @param oauthStateCookieName name of the {@code HttpOnly} OIDC login correlation cookie
 */
@Immutable
public record AuthHttpSettings(
    URI publicBaseUrl, String sessionCookieName, Duration sessionTtl, String oauthStateCookieName) {
  /** Default public base URL when {@code tayt.auth.public-base-url} is unset or blank. */
  public static final URI DEFAULT_PUBLIC_BASE_URL = URI.create("http://localhost:8080");

  /** Default browser session cookie name when {@code tayt.auth.session.cookie-name} is blank. */
  public static final String DEFAULT_SESSION_COOKIE_NAME = "tayt_session";

  /** Default session cookie lifetime when {@code tayt.auth.session.ttl} is unset or blank. */
  public static final Duration DEFAULT_SESSION_TTL = Duration.ofHours(24);

  /**
   * Default OIDC login correlation cookie name when {@code tayt.auth.oauth-state.cookie-name} is
   * blank.
   */
  public static final String DEFAULT_OAUTH_STATE_COOKIE_NAME = "tayt_oauth_state";

  /** Validates that URL, cookie names, and TTL satisfy HTTP and cookie security invariants. */
  public AuthHttpSettings {
    validatePublicBaseUrl(publicBaseUrl);
    if (sessionCookieName.isBlank()) {
      throw new IllegalArgumentException("sessionCookieName must not be blank");
    }
    if (sessionTtl.isNegative() || sessionTtl.isZero()) {
      throw new IllegalArgumentException("sessionTtl must be positive: " + sessionTtl);
    }
    if (oauthStateCookieName.isBlank()) {
      throw new IllegalArgumentException("oauthStateCookieName must not be blank");
    }
    if (sessionCookieName.equals(oauthStateCookieName)) {
      throw new IllegalArgumentException(
          "oauthStateCookieName must differ from sessionCookieName: " + oauthStateCookieName);
    }
  }

  /** Parses {@code rawPublicBaseUrl}, falling back to {@link #DEFAULT_PUBLIC_BASE_URL} if blank. */
  public static URI parsePublicBaseUrl(String rawPublicBaseUrl) {
    var trimmed = rawPublicBaseUrl.trim();
    return trimmed.isEmpty() ? DEFAULT_PUBLIC_BASE_URL : URI.create(trimmed);
  }

  /**
   * Resolves {@code rawCookieName}, falling back to {@link #DEFAULT_SESSION_COOKIE_NAME} if blank.
   */
  public static String resolveCookieName(String rawCookieName) {
    var trimmed = rawCookieName.trim();
    return trimmed.isEmpty() ? DEFAULT_SESSION_COOKIE_NAME : trimmed;
  }

  /** Parses {@code rawSessionTtl}, falling back to {@link #DEFAULT_SESSION_TTL} if blank. */
  public static Duration parseSessionTtl(String rawSessionTtl) {
    var trimmed = rawSessionTtl.trim();
    return trimmed.isEmpty() ? DEFAULT_SESSION_TTL : Duration.parse(trimmed);
  }

  /**
   * Resolves {@code rawOauthStateCookieName}, falling back to {@link
   * #DEFAULT_OAUTH_STATE_COOKIE_NAME} if blank.
   */
  public static String resolveOauthStateCookieName(String rawOauthStateCookieName) {
    var trimmed = rawOauthStateCookieName.trim();
    return trimmed.isEmpty() ? DEFAULT_OAUTH_STATE_COOKIE_NAME : trimmed;
  }

  /** Returns {@code true} when {@link #publicBaseUrl()} uses the {@code https} scheme. */
  public boolean secureCookie() {
    return "https".equalsIgnoreCase(publicBaseUrl.getScheme());
  }

  /**
   * Returns the normalized RFC 6454 origin ({@code scheme://host[:port]}) derived from {@link
   * #publicBaseUrl()}, omitting standard default ports ({@code 80} for HTTP, {@code 443} for
   * HTTPS).
   */
  public String expectedOrigin() {
    var scheme = publicBaseUrl.getScheme();
    var host = publicBaseUrl.getHost();
    if (scheme == null || host == null) {
      throw new IllegalStateException("Validated publicBaseUrl is missing scheme or host");
    }
    return formatOrigin(scheme, host, publicBaseUrl.getPort());
  }

  static String formatOrigin(String scheme, String host, int port) {
    var normalizedScheme = scheme.toLowerCase(Locale.ROOT);
    var normalizedHost = host.toLowerCase(Locale.ROOT);
    var isDefaultPort =
        port == -1
            || ("http".equals(normalizedScheme) && port == 80)
            || ("https".equals(normalizedScheme) && port == 443);
    return isDefaultPort
        ? normalizedScheme + "://" + normalizedHost
        : normalizedScheme + "://" + normalizedHost + ":" + port;
  }

  private static void validatePublicBaseUrl(URI uri) {
    var scheme = uri.getScheme();
    if (scheme == null
        || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))
        || uri.getHost() == null
        || uri.getHost().isBlank()) {
      throw new IllegalArgumentException(
          "publicBaseUrl must be an absolute http(s) URI with a host: " + uri);
    }
  }
}
