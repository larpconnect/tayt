package org.larpconnect.tayt.database.health;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;

/**
 * Spring {@link HealthIndicator} reporting database connectivity as {@code UP} or {@code DOWN}
 * without exposing internal SQL errors or connection details.
 */
public final class DatabaseHealthIndicator implements HealthIndicator {
  private final DatabaseProbe databaseProbe;

  private DatabaseHealthIndicator(DatabaseProbe databaseProbe) {
    this.databaseProbe = databaseProbe;
  }

  /**
   * Creates a new {@link DatabaseHealthIndicator} backed by the given probe.
   *
   * @param databaseProbe probe verifying database connectivity
   * @return configured {@link DatabaseHealthIndicator}
   */
  public static DatabaseHealthIndicator create(DatabaseProbe databaseProbe) {
    return new DatabaseHealthIndicator(databaseProbe);
  }

  @Override
  public Health health() {
    var available = databaseProbe.isAvailable();
    return evaluateProbeResult(available);
  }

  Health evaluateProbeResult(boolean available) {
    return available ? Health.up().build() : Health.down().build();
  }
}
