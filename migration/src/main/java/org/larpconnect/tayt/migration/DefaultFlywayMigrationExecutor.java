package org.larpconnect.tayt.migration;

import static java.util.Objects.requireNonNullElse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Default {@link FlywayMigrationExecutor} invoking Flyway directly without Spring. */
final class DefaultFlywayMigrationExecutor implements FlywayMigrationExecutor {
  static final String MIGRATION_SCHEMA = "tayt";
  static final String MIGRATION_LOCATION = "classpath:db/migration";

  private final Logger logger = LoggerFactory.getLogger(DefaultFlywayMigrationExecutor.class);
  private final FlywayConfigurationSupplier configurationSupplier;

  private DefaultFlywayMigrationExecutor(FlywayConfigurationSupplier configurationSupplier) {
    this.configurationSupplier = configurationSupplier;
  }

  static DefaultFlywayMigrationExecutor create(FlywayConfigurationSupplier configurationSupplier) {
    return new DefaultFlywayMigrationExecutor(configurationSupplier);
  }

  @Override
  public MigrationOutcome execute(MigrationConfig config) {
    try {
      var result =
          configurationSupplier
              .configure()
              .dataSource(config.url(), config.username(), config.password())
              .defaultSchema(MIGRATION_SCHEMA)
              .schemas(MIGRATION_SCHEMA)
              .createSchemas(true)
              .locations(MIGRATION_LOCATION)
              .connectRetries(config.connectRetries())
              .connectRetriesInterval(config.connectRetriesIntervalSeconds())
              .load()
              .migrate();
      var targetVersion = requireNonNullElse(result.targetSchemaVersion, "none");
      return new MigrationOutcome.Succeeded(result.migrationsExecuted, targetVersion);
    } catch (RuntimeException ex) {
      logger.error(
          "Flyway migration failed for url={} username={}",
          config.sanitizedUrl(),
          config.username(),
          ex);
      return new MigrationOutcome.Failed(
          requireNonNullElse(ex.getMessage(), ex.getClass().getSimpleName()));
    }
  }
}
