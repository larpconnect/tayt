package org.larpconnect.tayt.migration;

/** Loads and validates {@link MigrationConfig} from process environment settings. */
interface MigrationConfigLoader {

  /** Creates a loader backed by {@link System#getenv(String)}. */
  static MigrationConfigLoader createDefault() {
    return DefaultMigrationConfigLoader.create(System::getenv);
  }

  /** Creates a loader backed by the provided {@link EnvironmentLookup}. */
  static MigrationConfigLoader create(EnvironmentLookup environmentLookup) {
    return DefaultMigrationConfigLoader.create(environmentLookup);
  }

  /** Loads and validates migration settings from the environment. */
  ConfigLoadResult load();
}
