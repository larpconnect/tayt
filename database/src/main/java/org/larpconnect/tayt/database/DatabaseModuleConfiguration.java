package org.larpconnect.tayt.database;

import org.larpconnect.tayt.database.health.DatabaseHealthIndicator;
import org.larpconnect.tayt.database.health.DatabaseProbe;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Explicit Spring module configuration for the {@code :database} module. */
@Configuration(proxyBeanMethods = false)
public final class DatabaseModuleConfiguration {
  /** Registers the {@link DatabaseProbe} executing {@code SELECT 1} via {@link JdbcClient}. */
  @Bean
  public DatabaseProbe databaseProbe(JdbcClient jdbcClient) {
    return DatabaseProbe.create(jdbcClient);
  }

  /** Registers the {@link DatabaseHealthIndicator} contributed as {@code database}. */
  @Bean
  public DatabaseHealthIndicator databaseHealthIndicator(DatabaseProbe databaseProbe) {
    return DatabaseHealthIndicator.create(databaseProbe);
  }
}
