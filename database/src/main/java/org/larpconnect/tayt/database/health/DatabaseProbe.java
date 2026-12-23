package org.larpconnect.tayt.database.health;

import org.springframework.jdbc.core.simple.JdbcClient;

/** Probes whether the configured relational database is reachable and responding to queries. */
public interface DatabaseProbe {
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
   * Checks whether the database responds to a connectivity probe query.
   *
   * @return {@code true} when the probe query returns {@code 1}; {@code false} otherwise
   */
  boolean isAvailable();
}
