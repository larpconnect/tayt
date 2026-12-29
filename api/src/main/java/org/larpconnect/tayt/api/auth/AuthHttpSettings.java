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
 * @param sessionCookieName base name of the {@code HttpOnly} browser session cookie
 * @param sessionTtl session lifetime bounded between 1 second and 30 days
 * @param oauthStateCookieName base name of the {@code HttpOnly} OIDC login correlation cookie
 */
@Immutable
public record AuthHttpSettings(
    URI publicBaseUrl, String sessionCookieName, Duration sessionTtl, String oauthStateCookieName) {
  /** Default public base URL when {@code tayt.public-base-url} is unset or blank. */
  public static final URI DEFAULT_PUBLIC_BASE_URL = URI.create("http://localhost:8080");

  /** Default browser session cookie name when {@code tayt.auth.session.cookie-name} is blank. */
  public static final String DEFAULT_SESSION_COOKIE_NAME = "tayt_session";

  /** Default session cookie lifetime when {@code tayt.auth.session.ttl} is unset or blank. */
  public static final Duration DEFAULT_SESSION_TTL = Duration.ofHours(24);

  /** Minimum accepted session lifetime to avoid truncating cookie {@code Max-Age} to zero. */
  public static final Duration MIN_SESSION_TTL = Duration.ofSeconds(1);

  /** Maximum accepted session lifetime. */
  public static final Duration MAX_SESSION_TTL = Duration.ofDays(30);

  /**
   * Default OIDC login correlation cookie name when {@code tayt.auth.oauth-state.cookie-name} is
   * blank.
   */
  public static final String DEFAULT_OAUTH_STATE_COOKIE_NAME = "tayt_oauth_state";

  private static final int MAX_COOKIE_NAME_LENGTH = 128;
  private static final int MAX_PORT = 65_535;
  private static final String RESERVED_CSRF_COOKIE_NAME = "XSRF-TOKEN";
  private static final String HOST_COOKIE_PREFIX = "__Host-";
  private static final String SECURE_COOKIE_PREFIX = "__Secure-";
  private static final String TCHAR_PUNCTUATION = "!#$%&'*+-.^_`|~";

  /** Validates that URL, cookie names, prefixes, and TTL satisfy security invariants. */
  public AuthHttpSettings {
    validatePublicBaseUrl(publicBaseUrl);
    var secure = "https".equalsIgnoreCase(publicBaseUrl.getScheme());
    validateCookieName("sessionCookieName", sessionCookieName, secure, SECURE_COOKIE_PREFIX);
    validateCookieName("oauthStateCookieName", oauthStateCookieName, secure, HOST_COOKIE_PREFIX);
    validateSessionTtl(sessionTtl);
    var effectiveSession = applyCookiePrefix(sessionCookieName, HOST_COOKIE_PREFIX, secure);
    var effectiveOauth = applyCookiePrefix(oauthStateCookieName, SECURE_COOKIE_PREFIX, secure);
    if (effectiveSession.length() > MAX_COOKIE_NAME_LENGTH) {
      throw new IllegalArgumentException(
          "Effective sessionCookieName exceeds max length " + MAX_COOKIE_NAME_LENGTH);
    }
    if (effectiveOauth.length() > MAX_COOKIE_NAME_LENGTH) {
      throw new IllegalArgumentException(
          "Effective oauthStateCookieName exceeds max length " + MAX_COOKIE_NAME_LENGTH);
    }
    if (effectiveSession.equals(effectiveOauth)) {
      throw new IllegalArgumentException(
          "oauthStateCookieName must differ from sessionCookieName: " + oauthStateCookieName);
    }
  }

  /**
   * Parses a non-blank {@code rawPublicBaseUrl} into a {@link URI}, rejecting blank values so
   * explicit empty overrides cannot silently downgrade cookie security to HTTP defaults.
   */
  public static URI parsePublicBaseUrl(String rawPublicBaseUrl) {
    var trimmed = rawPublicBaseUrl.trim();
    if (trimmed.isEmpty()) {
      throw new IllegalArgumentException("tayt.public-base-url must not be blank");
    }
    return URI.create(trimmed);
  }

  /**
   * Resolves {@code rawCookieName}, falling back to {@link #DEFAULT_SESSION_COOKIE_NAME} if blank.
   */
  public static String resolveCookieName(String rawCookieName) {
    var trimmed = rawCookieName.trim();
    return trimmed.isEmpty() ? DEFAULT_SESSION_COOKIE_NAME : trimmed;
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
   * Returns the wire session cookie name, adding the {@code __Host-} prefix when {@link
   * #secureCookie()} is {@code true}.
   */
  public String effectiveSessionCookieName() {
    return applyCookiePrefix(sessionCookieName, HOST_COOKIE_PREFIX, secureCookie());
  }

  /**
   * Returns the wire OIDC correlation cookie name, adding the {@code __Secure-} prefix when {@link
   * #secureCookie()} is {@code true}.
   */
  public String effectiveOauthStateCookieName() {
    return applyCookiePrefix(oauthStateCookieName, SECURE_COOKIE_PREFIX, secureCookie());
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

  private static String applyCookiePrefix(String name, String prefix, boolean secure) {
    if (!secure || name.startsWith(prefix)) {
      return name;
    }
    return prefix + name;
  }

  private static void validateSessionTtl(Duration sessionTtl) {
    if (sessionTtl.compareTo(MIN_SESSION_TTL) < 0 || sessionTtl.compareTo(MAX_SESSION_TTL) > 0) {
      throw new IllegalArgumentException(
          "sessionTtl must be between "
              + MIN_SESSION_TTL
              + " and "
              + MAX_SESSION_TTL
              + ": "
              + sessionTtl);
    }
  }

  private static void validateCookieName(
      String fieldName, String name, boolean secure, String disallowedPrefixWhenSecure) {
    if (name.isEmpty() || name.length() > MAX_COOKIE_NAME_LENGTH || !isRfc6265Token(name)) {
      throw new IllegalArgumentException(
          fieldName + " must be a valid RFC 6265 token (1-" + MAX_COOKIE_NAME_LENGTH + " chars)");
    }
    if (RESERVED_CSRF_COOKIE_NAME.equalsIgnoreCase(name)) {
      throw new IllegalArgumentException(
          fieldName + " must not collide with reserved CSRF cookie " + RESERVED_CSRF_COOKIE_NAME);
    }
    validateCookiePrefix(fieldName, name, secure, disallowedPrefixWhenSecure);
  }

  private static void validateCookiePrefix(
      String fieldName, String name, boolean secure, String disallowedPrefixWhenSecure) {
    if (!secure && (name.startsWith(HOST_COOKIE_PREFIX) || name.startsWith(SECURE_COOKIE_PREFIX))) {
      throw new IllegalArgumentException(
          fieldName + " must not use __Host- or __Secure- prefix without an https publicBaseUrl");
    }
    if (secure && name.startsWith(disallowedPrefixWhenSecure)) {
      throw new IllegalArgumentException(
          fieldName
              + " must not use "
              + disallowedPrefixWhenSecure
              + " prefix with an https publicBaseUrl");
    }
  }

  private static boolean isRfc6265Token(String value) {
    for (var i = 0; i < value.length(); i++) {
      var ch = value.charAt(i);
      var isAlphaNum =
          (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z') || (ch >= '0' && ch <= '9');
      if (!isAlphaNum && TCHAR_PUNCTUATION.indexOf(ch) < 0) {
        return false;
      }
    }
    return true;
  }

  private static void validatePublicBaseUrl(URI uri) {
    var scheme = uri.getScheme();
    var invalidScheme =
        scheme == null || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme));
    if (invalidScheme || uri.getHost() == null || uri.getHost().isBlank()) {
      throw new IllegalArgumentException(
          "publicBaseUrl must be an absolute http(s) URI with a host: "
              + sanitizeUriForMessage(uri));
    }
    var port = uri.getPort();
    if (port != -1 && (port < 1 || port > MAX_PORT)) {
      throw new IllegalArgumentException(
          "publicBaseUrl port must be between 1 and "
              + MAX_PORT
              + ": "
              + sanitizeUriForMessage(uri));
    }
    if (hasDisallowedUrlComponent(uri)) {
      throw new IllegalArgumentException(
          "publicBaseUrl must not contain userInfo, query, fragment, or non-root path: "
              + sanitizeUriForMessage(uri));
    }
  }

  private static boolean hasDisallowedUrlComponent(URI uri) {
    var rawPath = uri.getRawPath();
    var nonRootPath = rawPath != null && !rawPath.isEmpty() && !"/".equals(rawPath);
    return uri.getRawUserInfo() != null
        || uri.getRawQuery() != null
        || uri.getRawFragment() != null
        || nonRootPath;
  }

  private static String sanitizeUriForMessage(URI uri) {
    var scheme = uri.getScheme();
    var host = uri.getHost();
    if (scheme == null || host == null || host.isBlank()) {
      return "[invalid URI]";
    }
    var port = uri.getPort();
    var base = port == -1 ? scheme + "://" + host : scheme + "://" + host + ":" + port;
    var path = uri.getRawPath();
    return path != null && !path.isEmpty() ? base + path : base;
  }
}
