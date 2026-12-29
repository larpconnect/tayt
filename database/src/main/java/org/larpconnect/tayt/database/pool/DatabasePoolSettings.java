package org.larpconnect.tayt.database.pool;

import com.google.errorprone.annotations.Immutable;

/**
 * Immutable settings used to configure a lazy HikariCP {@link javax.sql.DataSource} pool and
 * corresponding {@link org.springframework.jdbc.core.simple.JdbcClient}.
 *
 * @param poolName unique HikariCP pool name
 * @param jdbcUrl JDBC connection URL
 * @param username PostgreSQL role username
 * @param password PostgreSQL role password
 * @param initializationFailTimeout HikariCP {@code initializationFailTimeout} in milliseconds
 *     ({@code -1} disables startup failure when PostgreSQL is unreachable)
 * @param connectionTimeoutMs HikariCP connection acquisition timeout in milliseconds
 * @param validationTimeoutMs HikariCP connection validation timeout in milliseconds
 * @param queryTimeoutSeconds default JDBC statement query timeout in seconds
 * @param maximumPoolSize HikariCP maximum pool size
 * @param minimumIdle HikariCP minimum idle connection count
 */
@Immutable
public record DatabasePoolSettings(
    String poolName,
    String jdbcUrl,
    String username,
    String password,
    long initializationFailTimeout,
    long connectionTimeoutMs,
    long validationTimeoutMs,
    int queryTimeoutSeconds,
    int maximumPoolSize,
    int minimumIdle) {
  /** Validates JDBC URL, role username, timeout, and pool-sizing bounds. */
  public DatabasePoolSettings {
    DatabaseSettingsSupport.validateJdbcUrl(jdbcUrl);
    DatabaseSettingsSupport.validateRoleUsername("username", username);
    DatabaseSettingsSupport.validateTimeouts(
        connectionTimeoutMs, validationTimeoutMs, queryTimeoutSeconds);
    DatabaseSettingsSupport.validatePoolBounds(maximumPoolSize, minimumIdle);
  }

  /**
   * Returns a string representation with the database password redacted and any JDBC URL query
   * string stripped.
   *
   * @return redacted string representation
   */
  @Override
  public String toString() {
    return "DatabasePoolSettings[poolName="
        + poolName
        + ", jdbcUrl="
        + DatabaseSettingsSupport.sanitizeJdbcUrl(jdbcUrl)
        + ", username="
        + username
        + ", password=[REDACTED], initializationFailTimeout="
        + initializationFailTimeout
        + ", connectionTimeoutMs="
        + connectionTimeoutMs
        + ", validationTimeoutMs="
        + validationTimeoutMs
        + ", queryTimeoutSeconds="
        + queryTimeoutSeconds
        + ", maximumPoolSize="
        + maximumPoolSize
        + ", minimumIdle="
        + minimumIdle
        + "]";
  }
}
