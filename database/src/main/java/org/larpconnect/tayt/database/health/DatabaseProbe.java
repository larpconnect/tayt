package org.larpconnect.tayt.database.health;

import org.springframework.jdbc.core.simple.JdbcClient;

/** Probes whether the configured relational database is reachable and responding to queries. */
public interface DatabaseProbe {
  /**
   * Creates the default {@link DatabaseProbe} backed by the given {@link JdbcClient}.
   *
   * @param jdbcClient Spring JDBC client used to run the {@code SELECT 1} connectivity probe
   * @return configured {@link DatabaseProbe}
   */
  static DatabaseProbe create(JdbcClient jdbcClient) {
    return DefaultDatabaseProbe.create(jdbcClient);
  }

  /**
   * Checks whether the database responds to a connectivity probe query.
   *
   * @return {@code true} when the probe query returns {@code 1}; {@code false} otherwise
   */
  boolean isAvailable();
}
