package org.larpconnect.tayt.database;

import com.google.errorprone.annotations.Immutable;
import java.time.Duration;
import org.larpconnect.tayt.database.pool.DatabaseConnectionSettings;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Bound {@code tayt.database.*} runtime configuration properties projected into {@link
 * DatabaseConnectionSettings} and {@link org.larpconnect.tayt.database.health.DatabaseProbe}.
 *
 * @param url shared PostgreSQL JDBC URL
 * @param user userland ({@code tayt_user}) role credentials and pool sizing
 * @param admin administration ({@code tayt_admin}) role credentials and pool sizing
 * @param hikari HikariCP initialization, connection, and validation timeout settings
 * @param queryTimeout default JDBC statement query timeout (whole seconds, at least {@code 1s})
 * @param healthProbe dual-pool {@code SELECT 1} health probe cache settings
 */
@Immutable
@ConfigurationProperties(prefix = "tayt.database", ignoreUnknownFields = false)
public record DatabaseProperties(
    @DefaultValue("jdbc:postgresql://localhost:5432/tayt") String url,
    @DefaultValue UserPool user,
    @DefaultValue AdminPool admin,
    @DefaultValue Hikari hikari,
    @DefaultValue("2s") Duration queryTimeout,
    @DefaultValue HealthProbe healthProbe) {
  private static final Duration MIN_HIKARI_TIMEOUT = Duration.ofMillis(250);
  private static final Duration MAX_HIKARI_TIMEOUT = Duration.ofMinutes(5);
  private static final Duration MIN_QUERY_TIMEOUT = Duration.ofSeconds(1);
  private static final Duration MAX_QUERY_TIMEOUT = Duration.ofMinutes(5);
  private static final Duration MAX_HEALTH_PROBE_CACHE_TTL = Duration.ofMinutes(1);
  private static final int NANOS_PER_MILLI = 1_000_000;

  /**
   * Projects these bound properties into a validated, Spring-free {@link
   * DatabaseConnectionSettings} record.
   *
   * @return immutable validated {@link DatabaseConnectionSettings}
   */
  public DatabaseConnectionSettings toConnectionSettings() {
    var connectionTimeoutMs =
        toTimeoutMillis("hikari.connection-timeout", hikari.connectionTimeout());
    var validationTimeoutMs =
        toTimeoutMillis("hikari.validation-timeout", hikari.validationTimeout());
    var queryTimeoutSeconds = toQueryTimeoutSeconds(queryTimeout);
    return new DatabaseConnectionSettings(
        url,
        user.username(),
        user.password(),
        admin.username(),
        admin.password(),
        hikari.initializationFailTimeoutMs(),
        connectionTimeoutMs,
        validationTimeoutMs,
        queryTimeoutSeconds,
        user.maxPoolSize(),
        admin.maxPoolSize());
  }

  /**
   * Returns the validated non-negative health-probe cache TTL bounded at {@code 1m}.
   *
   * @return validated {@link Duration}
   */
  public Duration validatedHealthProbeCacheTtl() {
    var cacheTtl = healthProbe.cacheTtl();
    if (cacheTtl.isNegative() || cacheTtl.compareTo(MAX_HEALTH_PROBE_CACHE_TTL) > 0) {
      throw new IllegalArgumentException(
          "healthProbe.cacheTtl must be between 0s and 1m: " + cacheTtl);
    }
    return cacheTtl;
  }

  private static long toTimeoutMillis(String fieldName, Duration duration) {
    if (duration.toNanosPart() % NANOS_PER_MILLI != 0) {
      throw new IllegalArgumentException(
          fieldName + " must be a whole number of milliseconds: " + duration);
    }
    if (duration.compareTo(MIN_HIKARI_TIMEOUT) < 0 || duration.compareTo(MAX_HIKARI_TIMEOUT) > 0) {
      throw new IllegalArgumentException(fieldName + " must be between 250ms and 5m: " + duration);
    }
    return duration.toMillis();
  }

  private static int toQueryTimeoutSeconds(Duration queryTimeout) {
    if (queryTimeout.compareTo(MIN_QUERY_TIMEOUT) < 0
        || queryTimeout.compareTo(MAX_QUERY_TIMEOUT) > 0) {
      throw new IllegalArgumentException("queryTimeout must be between 1s and 5m: " + queryTimeout);
    }
    if (queryTimeout.toNanosPart() != 0) {
      throw new IllegalArgumentException(
          "queryTimeout must be a whole number of seconds: " + queryTimeout);
    }
    return Math.toIntExact(queryTimeout.toSeconds());
  }

  @Override
  public String toString() {
    return "DatabaseProperties[url="
        + DatabaseConnectionSettings.sanitizeJdbcUrl(url)
        + ", user="
        + user
        + ", admin="
        + admin
        + ", hikari="
        + hikari
        + ", queryTimeout="
        + queryTimeout
        + ", healthProbe="
        + healthProbe
        + "]";
  }

  /**
   * Bound {@code tayt.database.user.*} pool credentials and sizing.
   *
   * @param username userland PostgreSQL role username
   * @param password userland PostgreSQL role password
   * @param maxPoolSize maximum HikariCP pool size for {@code tayt_user}
   */
  @Immutable
  public record UserPool(
      @DefaultValue("tayt_user") String username,
      @DefaultValue("") String password,
      @DefaultValue("10") int maxPoolSize) {
    @Override
    public String toString() {
      return "UserPool[username="
          + username
          + ", password=[REDACTED], maxPoolSize="
          + maxPoolSize
          + "]";
    }
  }

  /**
   * Bound {@code tayt.database.admin.*} pool credentials and sizing.
   *
   * @param username administration PostgreSQL role username
   * @param password administration PostgreSQL role password
   * @param maxPoolSize maximum HikariCP pool size for {@code tayt_admin}
   */
  @Immutable
  public record AdminPool(
      @DefaultValue("tayt_admin") String username,
      @DefaultValue("") String password,
      @DefaultValue("5") int maxPoolSize) {
    @Override
    public String toString() {
      return "AdminPool[username="
          + username
          + ", password=[REDACTED], maxPoolSize="
          + maxPoolSize
          + "]";
    }
  }

  /**
   * Bound {@code tayt.database.hikari.*} pool lifecycle and timeout settings.
   *
   * @param initializationFailTimeoutMs HikariCP startup failure timeout sentinel in milliseconds
   *     ({@code -1} disables fail-fast pool startup)
   * @param connectionTimeout HikariCP connection acquisition timeout
   * @param validationTimeout HikariCP connection validation timeout
   */
  @Immutable
  public record Hikari(
      @DefaultValue("-1") long initializationFailTimeoutMs,
      @DefaultValue("2s") Duration connectionTimeout,
      @DefaultValue("1s") Duration validationTimeout) {}

  /**
   * Bound {@code tayt.database.health-probe.*} probe memoization settings.
   *
   * @param cacheTtl non-negative memoization TTL ({@code 0s} disables caching)
   */
  @Immutable
  public record HealthProbe(@DefaultValue("1s") Duration cacheTtl) {}
}
