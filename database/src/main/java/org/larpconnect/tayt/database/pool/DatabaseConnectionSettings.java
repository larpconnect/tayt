package org.larpconnect.tayt.database.pool;

import com.google.errorprone.annotations.Immutable;

/**
 * Immutable dual-pool connection settings bound from {@code tayt.database.*} application
 * properties.
 *
 * @param jdbcUrl shared PostgreSQL JDBC URL
 * @param userUsername PostgreSQL userland role username ({@code tayt_user})
 * @param userPassword PostgreSQL userland role password
 * @param adminUsername PostgreSQL administration role username ({@code tayt_admin})
 * @param adminPassword PostgreSQL administration role password
 * @param initializationFailTimeout HikariCP {@code initializationFailTimeout} in milliseconds
 * @param connectionTimeoutMs HikariCP connection acquisition timeout in milliseconds
 * @param validationTimeoutMs HikariCP connection validation timeout in milliseconds
 * @param queryTimeoutSeconds default JDBC statement query timeout in seconds
 * @param userMaxPoolSize maximum HikariCP pool size for {@code tayt_user}
 * @param adminMaxPoolSize maximum HikariCP pool size for {@code tayt_admin}
 */
@Immutable
public record DatabaseConnectionSettings(
    String jdbcUrl,
    String userUsername,
    String userPassword,
    String adminUsername,
    String adminPassword,
    long initializationFailTimeout,
    long connectionTimeoutMs,
    long validationTimeoutMs,
    int queryTimeoutSeconds,
    int userMaxPoolSize,
    int adminMaxPoolSize) {
  static final String USER_POOL_NAME = "tayt-user-pool";
  static final String ADMIN_POOL_NAME = "tayt-admin-pool";

  /** Validates JDBC URL, role separation, timeout, and pool-sizing bounds for both pools. */
  public DatabaseConnectionSettings {
    DatabaseSettingsSupport.validateJdbcUrl(jdbcUrl);
    DatabaseSettingsSupport.validateRoleUsernames(userUsername, adminUsername);
    DatabaseSettingsSupport.validateTimeouts(
        connectionTimeoutMs, validationTimeoutMs, queryTimeoutSeconds);
    DatabaseSettingsSupport.validateMaxPoolSize("userMaxPoolSize", userMaxPoolSize);
    DatabaseSettingsSupport.validateMaxPoolSize("adminMaxPoolSize", adminMaxPoolSize);
  }

  /**
   * Sanitizes a JDBC URL for logs and {@code toString()} output by redacting embedded authority
   * userinfo and stripping query strings and fragments.
   *
   * @param jdbcUrl raw JDBC URL
   * @return sanitized JDBC URL safe for logging
   */
  public static String sanitizeJdbcUrl(String jdbcUrl) {
    return DatabaseSettingsSupport.sanitizeJdbcUrl(jdbcUrl);
  }

  /**
   * Projects the userland ({@code tayt_user}) pool settings.
   *
   * @return immutable userland {@link DatabasePoolSettings}
   */
  public DatabasePoolSettings userPoolSettings() {
    return new DatabasePoolSettings(
        USER_POOL_NAME,
        jdbcUrl,
        userUsername,
        userPassword,
        initializationFailTimeout,
        connectionTimeoutMs,
        validationTimeoutMs,
        queryTimeoutSeconds,
        userMaxPoolSize,
        userMaxPoolSize);
  }

  /**
   * Projects the administration ({@code tayt_admin}) pool settings.
   *
   * @return immutable administration {@link DatabasePoolSettings}
   */
  public DatabasePoolSettings adminPoolSettings() {
    return new DatabasePoolSettings(
        ADMIN_POOL_NAME,
        jdbcUrl,
        adminUsername,
        adminPassword,
        initializationFailTimeout,
        connectionTimeoutMs,
        validationTimeoutMs,
        queryTimeoutSeconds,
        adminMaxPoolSize,
        adminMaxPoolSize);
  }

  /**
   * Returns a string representation with both database passwords redacted and any JDBC URL query
   * string stripped.
   *
   * @return redacted string representation
   */
  @Override
  public String toString() {
    return "DatabaseConnectionSettings[jdbcUrl="
        + DatabaseSettingsSupport.sanitizeJdbcUrl(jdbcUrl)
        + ", userUsername="
        + userUsername
        + ", userPassword=[REDACTED], adminUsername="
        + adminUsername
        + ", adminPassword=[REDACTED], initializationFailTimeout="
        + initializationFailTimeout
        + ", connectionTimeoutMs="
        + connectionTimeoutMs
        + ", validationTimeoutMs="
        + validationTimeoutMs
        + ", queryTimeoutSeconds="
        + queryTimeoutSeconds
        + ", userMaxPoolSize="
        + userMaxPoolSize
        + ", adminMaxPoolSize="
        + adminMaxPoolSize
        + "]";
  }
}
