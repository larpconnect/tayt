package org.larpconnect.tayt.server.auth;

import com.google.errorprone.annotations.Immutable;
import java.net.URI;
import java.time.Duration;

/**
 * Immutable Google OIDC client, issuer, handshake TTL, and outbound HTTP timeout settings.
 *
 * @param clientId optional Google OAuth 2.0 client identifier (empty when unconfigured)
 * @param clientSecret optional Google OAuth 2.0 client secret (empty when unconfigured)
 * @param issuerUri normalized absolute HTTP(S) OIDC issuer URI without trailing slash
 * @param authorizationRequestTtl bounded lifetime for single-use authorization handshake rows
 * @param httpConnectTimeout bounded outbound HTTP connect timeout (1ms to 30s)
 * @param httpReadTimeout bounded outbound HTTP read timeout (1ms to 30s)
 */
@Immutable
public record GoogleOidcSettings(
    String clientId,
    String clientSecret,
    URI issuerUri,
    Duration authorizationRequestTtl,
    Duration httpConnectTimeout,
    Duration httpReadTimeout) {
  /** Default Google OIDC issuer URI when {@code tayt.auth.google.issuer-uri} is blank. */
  public static final URI DEFAULT_ISSUER_URI = URI.create("https://accounts.google.com");

  /** Default lifetime for single-use OIDC handshake rows in {@code tayt_admin}. */
  public static final Duration DEFAULT_AUTHORIZATION_REQUEST_TTL = Duration.ofMinutes(10);

  /** Default connect timeout for outbound OIDC discovery, token, and JWKS HTTP calls. */
  public static final Duration DEFAULT_HTTP_CONNECT_TIMEOUT = Duration.ofSeconds(5);

  /** Default read timeout for outbound OIDC discovery, token, and JWKS HTTP calls. */
  public static final Duration DEFAULT_HTTP_READ_TIMEOUT = Duration.ofSeconds(5);

  private static final Duration MAX_AUTHORIZATION_REQUEST_TTL = Duration.ofHours(1);
  private static final Duration MIN_HTTP_TIMEOUT = Duration.ofMillis(1);
  private static final Duration MAX_HTTP_TIMEOUT = Duration.ofSeconds(30);
  private static final String DISCOVERY_SUFFIX = "/.well-known/openid-configuration";

  /** Normalizes credentials and issuer URI and validates bounded duration limits. */
  public GoogleOidcSettings {
    clientId = clientId.trim();
    clientSecret = clientSecret.trim();
    issuerUri = normalizeIssuerUri(issuerUri);
    requireAuthorizationRequestTtl(authorizationRequestTtl);
    requireHttpTimeout("httpConnectTimeout", httpConnectTimeout);
    requireHttpTimeout("httpReadTimeout", httpReadTimeout);
  }

  /** Parses {@code rawIssuerUri}, falling back to {@link #DEFAULT_ISSUER_URI} when blank. */
  public static URI parseIssuerUri(String rawIssuerUri) {
    var trimmed = rawIssuerUri.trim();
    return trimmed.isEmpty() ? DEFAULT_ISSUER_URI : URI.create(trimmed);
  }

  /**
   * Returns a redacted issuer URI string safe for {@code toString()} and error messages, stripping
   * {@code userInfo}, query strings, and fragments.
   *
   * @param rawIssuerUri raw issuer URI string
   * @return redacted URI string or {@code [invalid URI]}
   */
  public static String sanitizeIssuerUriForMessage(String rawIssuerUri) {
    var trimmed = rawIssuerUri.trim();
    if (trimmed.isEmpty()) {
      return "";
    }
    try {
      return sanitizeUriForMessage(URI.create(trimmed));
    } catch (IllegalArgumentException ex) {
      return "[invalid URI]";
    }
  }

  /**
   * Returns {@code true} iff both {@link #clientId()} and {@link #clientSecret()} are non-blank.
   */
  public boolean isConfigured() {
    return !clientId.isBlank() && !clientSecret.isBlank();
  }

  /**
   * Returns {@code true} iff exactly one of {@link #clientId()} or {@link #clientSecret()} is
   * non-blank, leaving Google sign-in disabled due to partial configuration.
   */
  public boolean hasPartialCredentials() {
    return clientId.isBlank() != clientSecret.isBlank();
  }

  /** Returns the canonical normalized issuer URI string without trailing slash. */
  public String issuerUriString() {
    return issuerUri.toString();
  }

  /** Returns the RFC 8414 / OIDC Discovery document URI for {@link #issuerUri()}. */
  public URI discoveryUri() {
    return discoveryUriFor(issuerUri);
  }

  /** Builds the OIDC Discovery document URI for a validated issuer URI. */
  public static URI discoveryUriFor(URI issuerUri) {
    var normalized = normalizeIssuerUri(issuerUri);
    return URI.create(normalized + DISCOVERY_SUFFIX);
  }

  /** Normalizes and validates an absolute HTTP(S) OIDC issuer URI without secrets or query/frag. */
  static URI normalizeIssuerUri(URI uri) {
    validateAbsoluteHttpUri("issuerUri", uri);
    if (uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null) {
      throw new IllegalArgumentException(
          "issuerUri must not contain userInfo, query, or fragment components: "
              + sanitizeUriForMessage(uri));
    }
    var stripped = stripTrailingSlashes(uri.toString());
    return URI.create(stripped);
  }

  /** Validates that {@code uri} is an absolute {@code http} or {@code https} URI with a host. */
  static void validateAbsoluteHttpUri(String fieldName, URI uri) {
    var scheme = uri.getScheme();
    if (scheme == null
        || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))
        || uri.getHost() == null
        || uri.getHost().isBlank()) {
      throw new IllegalArgumentException(
          fieldName
              + " must be an absolute http(s) URI with a host: "
              + sanitizeUriForMessage(uri));
    }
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

  private static String stripTrailingSlashes(String value) {
    var end = value.length();
    while (end > 0 && value.charAt(end - 1) == '/') {
      end--;
    }
    return value.substring(0, end);
  }

  private static void requireAuthorizationRequestTtl(Duration value) {
    if (value.isNegative()
        || value.isZero()
        || value.compareTo(MAX_AUTHORIZATION_REQUEST_TTL) > 0) {
      throw new IllegalArgumentException(
          "authorizationRequestTtl must be between 1ns and 1h: " + value);
    }
  }

  private static void requireHttpTimeout(String fieldName, Duration value) {
    if (value.compareTo(MIN_HTTP_TIMEOUT) < 0 || value.compareTo(MAX_HTTP_TIMEOUT) > 0) {
      throw new IllegalArgumentException(fieldName + " must be between 1ms and 30s: " + value);
    }
  }

  @Override
  public String toString() {
    return "GoogleOidcSettings[clientId="
        + clientId
        + ", clientSecret=[REDACTED], issuerUri="
        + issuerUri
        + ", authorizationRequestTtl="
        + authorizationRequestTtl
        + ", httpConnectTimeout="
        + httpConnectTimeout
        + ", httpReadTimeout="
        + httpReadTimeout
        + "]";
  }
}
