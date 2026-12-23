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

  private final Logger logger;
  private final JdbcClient jdbcClient;
  private final String poolLabel;

  private DefaultDatabaseProbe(JdbcClient jdbcClient, String poolLabel) {
    this(jdbcClient, poolLabel, LoggerFactory.getLogger(DefaultDatabaseProbe.class));
  }

  private DefaultDatabaseProbe(JdbcClient jdbcClient, String poolLabel, Logger logger) {
    if (poolLabel.isBlank()) {
      throw new IllegalArgumentException("poolLabel must not be blank");
    }
    this.jdbcClient = jdbcClient;
    this.poolLabel = poolLabel;
    this.logger = logger;
  }

  static DefaultDatabaseProbe create(JdbcClient jdbcClient, String poolLabel) {
    return new DefaultDatabaseProbe(jdbcClient, poolLabel);
  }

  static DefaultDatabaseProbe create(JdbcClient jdbcClient, String poolLabel, Logger logger) {
    return new DefaultDatabaseProbe(jdbcClient, poolLabel, logger);
  }

  @Override
  public boolean isAvailable() {
    var probeValue = queryProbeValue();
    return isExpectedProbeValue(probeValue);
  }

  String poolLabel() {
    return poolLabel;
  }

  private Optional<Integer> queryProbeValue() {
    try {
      return jdbcClient.sql(HEALTH_QUERY).query(Integer.class).optional();
    } catch (DataAccessException ex) {
      logger.warn("Database health probe query failed for pool {}", poolLabel, ex);
      return Optional.empty();
    }
  }

  boolean isExpectedProbeValue(Optional<Integer> probeValue) {
    return Optional.of(EXPECTED_RESULT).equals(probeValue);
  }
}
