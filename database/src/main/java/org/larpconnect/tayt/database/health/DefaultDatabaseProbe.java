package org.larpconnect.tayt.database.health;

import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Default {@link DatabaseProbe} executing {@code SELECT 1} over JDBC. */
final class DefaultDatabaseProbe implements DatabaseProbe {
  private static final String HEALTH_QUERY = "SELECT 1";
  private static final int EXPECTED_RESULT = 1;

  private final Logger logger = LoggerFactory.getLogger(DefaultDatabaseProbe.class);
  private final JdbcClient jdbcClient;

  private DefaultDatabaseProbe(JdbcClient jdbcClient) {
    this.jdbcClient = jdbcClient;
  }

  static DefaultDatabaseProbe create(JdbcClient jdbcClient) {
    return new DefaultDatabaseProbe(jdbcClient);
  }

  @Override
  public boolean isAvailable() {
    var probeValue = queryProbeValue();
    return isExpectedProbeValue(probeValue);
  }

  private Optional<Integer> queryProbeValue() {
    try {
      return jdbcClient.sql(HEALTH_QUERY).query(Integer.class).optional();
    } catch (DataAccessException ex) {
      logger.warn("Database health probe query failed", ex);
      return Optional.empty();
    }
  }

  boolean isExpectedProbeValue(Optional<Integer> probeValue) {
    return Optional.of(EXPECTED_RESULT).equals(probeValue);
  }
}
