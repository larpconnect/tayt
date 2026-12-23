package org.larpconnect.tayt.database.pool;

/** Shared validation and JDBC URL sanitization helpers for database pool settings records. */
final class DatabaseSettingsSupport {
  static final long MIN_TIMEOUT_MS = 250L;

  private DatabaseSettingsSupport() {}

  static String sanitizeJdbcUrl(String jdbcUrl) {
    var queryIndex = jdbcUrl.indexOf('?');
    return queryIndex < 0 ? jdbcUrl : jdbcUrl.substring(0, queryIndex);
  }

  static void validateTimeouts(
      long connectionTimeoutMs, long validationTimeoutMs, int queryTimeoutSeconds) {
    if (connectionTimeoutMs < MIN_TIMEOUT_MS) {
      throw new IllegalArgumentException("connectionTimeoutMs must be at least " + MIN_TIMEOUT_MS);
    }
    if (validationTimeoutMs < MIN_TIMEOUT_MS) {
      throw new IllegalArgumentException("validationTimeoutMs must be at least " + MIN_TIMEOUT_MS);
    }
    if (validationTimeoutMs >= connectionTimeoutMs) {
      throw new IllegalArgumentException(
          "validationTimeoutMs must be less than connectionTimeoutMs");
    }
    if (queryTimeoutSeconds < 0) {
      throw new IllegalArgumentException("queryTimeoutSeconds must be non-negative");
    }
  }

  static void validateMaxPoolSize(String propertyName, int maximumPoolSize) {
    if (maximumPoolSize < 1) {
      throw new IllegalArgumentException(propertyName + " must be at least 1");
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
}
