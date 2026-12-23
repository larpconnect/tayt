package org.larpconnect.tayt.migration;

import org.flywaydb.core.Flyway;

/** Executes Flyway SQL schema migrations using the supplied {@link MigrationConfig}. */
interface FlywayMigrationExecutor {

  /** Creates the default executor backed by {@link Flyway#configure()}. */
  static FlywayMigrationExecutor createDefault() {
    return DefaultFlywayMigrationExecutor.create(Flyway::configure);
  }

  /** Creates an executor backed by the supplied {@link FlywayConfigurationSupplier}. */
  static FlywayMigrationExecutor create(FlywayConfigurationSupplier configurationSupplier) {
    return DefaultFlywayMigrationExecutor.create(configurationSupplier);
  }

  /** Applies pending Flyway migrations and returns a sealed {@link MigrationOutcome}. */
  MigrationOutcome execute(MigrationConfig config);
}
