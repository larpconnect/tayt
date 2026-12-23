package org.larpconnect.tayt.migration;

import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.ToIntFunction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Standalone Spring-free Flyway database migration CLI entry point for Tayt. */
public final class MigrationApplication {
  static final int EXIT_SUCCESS = 0;
  static final int EXIT_FAILURE = 1;

  private final Logger logger = LoggerFactory.getLogger(MigrationApplication.class);
  private final MigrationConfigLoader configLoader;
  private final FlywayMigrationExecutor migrationExecutor;

  private MigrationApplication(
      MigrationConfigLoader configLoader, FlywayMigrationExecutor migrationExecutor) {
    this.configLoader = configLoader;
    this.migrationExecutor = migrationExecutor;
  }

  static MigrationApplication createDefault() {
    return create(MigrationConfigLoader.createDefault(), FlywayMigrationExecutor.createDefault());
  }

  static MigrationApplication create(
      MigrationConfigLoader configLoader, FlywayMigrationExecutor migrationExecutor) {
    return new MigrationApplication(configLoader, migrationExecutor);
  }

  /**
   * Executes pending Flyway database migrations and terminates with a non-zero exit code on
   * failure.
   *
   * @param args command-line arguments (unused)
   */
  public static void main(String[] args) {
    createDefault().runAndExit(System::exit);
  }

  void runAndExit(IntConsumer exitHandler) {
    var exitCode = run();
    terminateIfFailed(exitCode, exitHandler);
  }

  int run() {
    var configResult = configLoader.load();
    return dispatchConfigResult(configResult, this::executeLoadedConfig, this::reportInvalidConfig);
  }

  private int executeLoadedConfig(MigrationConfig config) {
    var outcome = migrationExecutor.execute(config);
    reportMigrationOutcome(outcome);
    return exitCodeFor(outcome);
  }

  private void reportMigrationOutcome(MigrationOutcome outcome) {
    dispatchOutcomeLogging(outcome, this::logMigrationSucceeded, this::logMigrationFailed);
  }

  int dispatchConfigResult(
      ConfigLoadResult configResult,
      ToIntFunction<MigrationConfig> onLoaded,
      ToIntFunction<String> onInvalid) {
    return switch (configResult) {
      case ConfigLoadResult.Loaded(var config) -> onLoaded.applyAsInt(config);
      case ConfigLoadResult.Invalid(var reason) -> onInvalid.applyAsInt(reason);
    };
  }

  void dispatchOutcomeLogging(
      MigrationOutcome outcome,
      Consumer<MigrationOutcome.Succeeded> onSucceeded,
      Consumer<MigrationOutcome.Failed> onFailed) {
    switch (outcome) {
      case MigrationOutcome.Succeeded succeeded -> onSucceeded.accept(succeeded);
      case MigrationOutcome.Failed failed -> onFailed.accept(failed);
    }
  }

  int exitCodeFor(MigrationOutcome outcome) {
    return switch (outcome) {
      case MigrationOutcome.Succeeded ignored -> EXIT_SUCCESS;
      case MigrationOutcome.Failed ignored -> EXIT_FAILURE;
    };
  }

  int reportInvalidConfig(String reason) {
    logger.error("Invalid migration configuration: {}", reason);
    return EXIT_FAILURE;
  }

  void logMigrationSucceeded(MigrationOutcome.Succeeded succeeded) {
    logger.info(
        "Database migration completed: migrationsExecuted={} targetSchemaVersion={}",
        succeeded.migrationsExecuted(),
        succeeded.targetSchemaVersion());
  }

  void logMigrationFailed(MigrationOutcome.Failed failed) {
    logger.debug("Database migration exited with failure: {}", failed.reason());
  }

  void terminateIfFailed(int exitCode, IntConsumer exitHandler) {
    if (exitCode != EXIT_SUCCESS) {
      exitHandler.accept(exitCode);
    }
  }
}
