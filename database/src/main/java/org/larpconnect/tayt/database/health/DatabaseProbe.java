package org.larpconnect.tayt.database.health;

import java.time.Duration;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Probes whether the configured relational database is reachable and responding to queries. */
public interface DatabaseProbe {
  /** Default TTL memoizing dual-pool {@code SELECT 1} probe outcomes. */
  Duration DEFAULT_CACHE_TTL = Duration.ofSeconds(1);

  /**
   * Creates the default {@link DatabaseProbe} backed by the given {@link JdbcClient} and logical
   * pool label.
   *
   * @param jdbcClient Spring JDBC client used to run the {@code SELECT 1} connectivity probe
   * @param poolLabel logical pool identifier included in failure logs
   * @return configured {@link DatabaseProbe}
   */
  static DatabaseProbe create(JdbcClient jdbcClient, String poolLabel) {
    return DefaultDatabaseProbe.create(jdbcClient, poolLabel);
  }

  /**
   * Creates a composite {@link DatabaseProbe} that reports available only when both constituent
   * probes report available, short-circuiting the secondary probe when the primary probe fails.
   *
   * @param primaryProbe first database connectivity probe
   * @param secondaryProbe second database connectivity probe
   * @return composite {@link DatabaseProbe}
   */
  static DatabaseProbe createComposite(DatabaseProbe primaryProbe, DatabaseProbe secondaryProbe) {
    return CompositeDatabaseProbe.create(primaryProbe, secondaryProbe);
  }

  /**
   * Creates a single-flight, short-TTL caching decorator over {@code delegate} using a monotonic
   * system ticker.
   *
   * @param delegate underlying database connectivity probe
   * @param cacheTtl non-negative memoization TTL ({@link Duration#ZERO} disables caching and
   *     returns {@code delegate} directly)
   * @return caching {@link DatabaseProbe}, or {@code delegate} when {@code cacheTtl} is zero
   */
  static DatabaseProbe createCaching(DatabaseProbe delegate, Duration cacheTtl) {
    return CachingDatabaseProbe.create(delegate, cacheTtl);
  }

  /**
   * Parses {@code rawCacheTtl}, falling back to {@link #DEFAULT_CACHE_TTL} when blank and rejecting
   * negative durations.
   *
   * @param rawCacheTtl ISO-8601 duration string
   * @return parsed non-negative {@link Duration}
   */
  static Duration parseCacheTtl(String rawCacheTtl) {
    var trimmed = rawCacheTtl.trim();
    var parsed = trimmed.isEmpty() ? DEFAULT_CACHE_TTL : Duration.parse(trimmed);
    if (parsed.isNegative()) {
      throw new IllegalArgumentException("health probe cacheTtl must not be negative: " + parsed);
    }
    return parsed;
  }

  /**
   * Checks whether the database responds to a connectivity probe query.
   *
   * @return {@code true} when the probe query returns {@code 1}; {@code false} otherwise
   */
  boolean isAvailable();
}
