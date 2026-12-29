package org.larpconnect.tayt.database.pool;

import com.google.common.collect.ImmutableSet;
import java.util.Locale;

/** Shared validation and JDBC URL sanitization helpers for database pool settings records. */
final class DatabaseSettingsSupport {
  static final long MIN_TIMEOUT_MS = 250L;
  static final long MAX_TIMEOUT_MS = 300_000L;
  static final int MAX_QUERY_TIMEOUT_SECONDS = 300;
  static final int MAX_POOL_SIZE = 200;

  private static final String JDBC_POSTGRESQL_PREFIX = "jdbc:postgresql://";
  private static final ImmutableSet<String> FORBIDDEN_JDBC_QUERY_PARAMS =
      ImmutableSet.of(
          "user",
          "password",
          "options",
          "socketfactory",
          "sslfactory",
          "sslpassword",
          "loggerfile");
  private static final ImmutableSet<String> PRIVILEGED_ROLES = ImmutableSet.of("tayt", "postgres");

  private DatabaseSettingsSupport() {}

  static String sanitizeJdbcUrl(String jdbcUrl) {
    var stripped = stripQueryAndFragment(jdbcUrl);
    var schemeEnd = stripped.indexOf("://");
    if (schemeEnd < 0) {
      return stripped;
    }
    var authorityStart = schemeEnd + 3;
    var pathStart = stripped.indexOf('/', authorityStart);
    var authorityEnd = pathStart < 0 ? stripped.length() : pathStart;
    var atIndex = stripped.indexOf('@', authorityStart);
    if (atIndex >= 0 && atIndex < authorityEnd) {
      return stripped.substring(0, authorityStart) + "[REDACTED]" + stripped.substring(atIndex);
    }
    return stripped;
  }

  static void validateJdbcUrl(String jdbcUrl) {
    var trimmed = jdbcUrl.trim();
    if (!trimmed.startsWith(JDBC_POSTGRESQL_PREFIX)) {
      throw new IllegalArgumentException(
          "jdbcUrl must start with " + JDBC_POSTGRESQL_PREFIX + ": " + sanitizeJdbcUrl(trimmed));
    }
    if (trimmed.indexOf('#') >= 0) {
      throw new IllegalArgumentException(
          "jdbcUrl must not contain a fragment: " + sanitizeJdbcUrl(trimmed));
    }
    validateJdbcAuthority(trimmed);
    var queryIndex = trimmed.indexOf('?');
    if (queryIndex >= 0) {
      validateJdbcQueryParameters(trimmed.substring(queryIndex + 1));
    }
  }

  static void validateRoleUsernames(String userUsername, String adminUsername) {
    var normalizedUser = validateRoleUsername("userUsername", userUsername);
    var normalizedAdmin = validateRoleUsername("adminUsername", adminUsername);
    if (normalizedUser.equals(normalizedAdmin)) {
      throw new IllegalArgumentException("userUsername and adminUsername must be distinct roles");
    }
  }

  static String validateRoleUsername(String propertyName, String username) {
    var trimmed = username.trim();
    if (trimmed.isEmpty()) {
      throw new IllegalArgumentException(propertyName + " must not be blank");
    }
    var normalized = trimmed.toLowerCase(Locale.ROOT);
    if (PRIVILEGED_ROLES.contains(normalized)) {
      throw new IllegalArgumentException(
          propertyName + " must not use privileged role: " + trimmed);
    }
    return normalized;
  }

  static void validateTimeouts(
      long connectionTimeoutMs, long validationTimeoutMs, int queryTimeoutSeconds) {
    validateHikariTimeoutRange("connectionTimeoutMs", connectionTimeoutMs);
    validateHikariTimeoutRange("validationTimeoutMs", validationTimeoutMs);
    if (validationTimeoutMs >= connectionTimeoutMs) {
      throw new IllegalArgumentException(
          "validationTimeoutMs must be less than connectionTimeoutMs");
    }
    if (queryTimeoutSeconds < 0 || queryTimeoutSeconds > MAX_QUERY_TIMEOUT_SECONDS) {
      throw new IllegalArgumentException(
          "queryTimeoutSeconds must be between 0 and " + MAX_QUERY_TIMEOUT_SECONDS);
    }
  }

  static void validateMaxPoolSize(String propertyName, int maximumPoolSize) {
    if (maximumPoolSize < 1 || maximumPoolSize > MAX_POOL_SIZE) {
      throw new IllegalArgumentException(propertyName + " must be between 1 and " + MAX_POOL_SIZE);
    }
  }

  static void validatePoolBounds(int maximumPoolSize, int minimumIdle) {
    validateMaxPoolSize("maximumPoolSize", maximumPoolSize);
    if (minimumIdle < 0) {
      throw new IllegalArgumentException("minimumIdle must be non-negative");
    }
    if (minimumIdle > maximumPoolSize) {
      throw new IllegalArgumentException("minimumIdle must not exceed maximumPoolSize");
    }
  }

  private static void validateHikariTimeoutRange(String propertyName, long timeoutMs) {
    if (timeoutMs < MIN_TIMEOUT_MS || timeoutMs > MAX_TIMEOUT_MS) {
      throw new IllegalArgumentException(
          propertyName + " must be between " + MIN_TIMEOUT_MS + " and " + MAX_TIMEOUT_MS);
    }
  }

  private static String stripQueryAndFragment(String jdbcUrl) {
    var queryIndex = jdbcUrl.indexOf('?');
    var fragmentIndex = jdbcUrl.indexOf('#');
    var cutIndex =
        queryIndex < 0
            ? fragmentIndex
            : (fragmentIndex < 0 ? queryIndex : Math.min(queryIndex, fragmentIndex));
    return cutIndex < 0 ? jdbcUrl : jdbcUrl.substring(0, cutIndex);
  }

  private static void validateJdbcAuthority(String jdbcUrl) {
    var authorityStart = JDBC_POSTGRESQL_PREFIX.length();
    var slashIndex = jdbcUrl.indexOf('/', authorityStart);
    var queryIndex = jdbcUrl.indexOf('?', authorityStart);
    var authorityEnd =
        slashIndex < 0
            ? (queryIndex < 0 ? jdbcUrl.length() : queryIndex)
            : (queryIndex < 0 ? slashIndex : Math.min(slashIndex, queryIndex));
    var authority = jdbcUrl.substring(authorityStart, authorityEnd);
    if (authority.isEmpty()) {
      throw new IllegalArgumentException("jdbcUrl must include a host");
    }
    if (authority.indexOf('@') >= 0) {
      throw new IllegalArgumentException(
          "jdbcUrl must not embed userinfo credentials: " + sanitizeJdbcUrl(jdbcUrl));
    }
  }

  private static void validateJdbcQueryParameters(String query) {
    var start = 0;
    while (start <= query.length()) {
      var end = nextQuerySeparator(query, start);
      var pair = query.substring(start, end);
      if (!pair.isEmpty()) {
        var eqIndex = pair.indexOf('=');
        var rawKey = eqIndex < 0 ? pair : pair.substring(0, eqIndex);
        var normalizedKey = rawKey.trim().toLowerCase(Locale.ROOT);
        if (FORBIDDEN_JDBC_QUERY_PARAMS.contains(normalizedKey)) {
          throw new IllegalArgumentException(
              "jdbcUrl must not specify forbidden query parameter: " + normalizedKey);
        }
      }
      if (end == query.length()) {
        return;
      }
      start = end + 1;
    }
  }

  private static int nextQuerySeparator(String query, int fromIndex) {
    for (var i = fromIndex; i < query.length(); i++) {
      var ch = query.charAt(i);
      if (ch == '&' || ch == ';') {
        return i;
      }
    }
    return query.length();
  }
}
