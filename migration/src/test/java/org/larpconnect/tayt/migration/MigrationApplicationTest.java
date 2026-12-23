package org.larpconnect.tayt.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
final class MigrationApplicationTest {
  private static final MigrationConfig SAMPLE_CONFIG =
      new MigrationConfig("jdbc:postgresql://database:5432/tayt", "tayt", "ephemeral-pass", 15, 1);

  private final MigrationConfigLoader configLoader;
  private final FlywayMigrationExecutor migrationExecutor;

  MigrationApplicationTest(
      @Mock MigrationConfigLoader configLoader, @Mock FlywayMigrationExecutor migrationExecutor) {
    this.configLoader = configLoader;
    this.migrationExecutor = migrationExecutor;
  }

  @Test
  void run_validConfigAndSuccessfulMigration_returnsZero() {
    when(configLoader.load()).thenReturn(new ConfigLoadResult.Loaded(SAMPLE_CONFIG));
    when(migrationExecutor.execute(SAMPLE_CONFIG))
        .thenReturn(new MigrationOutcome.Succeeded(1, "1"));
    var application = MigrationApplication.create(configLoader, migrationExecutor);

    var exitCode = application.run();

    assertThat(exitCode).isZero();
    verify(migrationExecutor).execute(SAMPLE_CONFIG);
  }

  @Test
  void run_invalidConfig_returnsNonZeroWithoutInvokingFlyway() {
    when(configLoader.load())
        .thenReturn(
            new ConfigLoadResult.Invalid(
                "Required environment variable TAYT_DATABASE_MIGRATION_PASSWORD is missing"));
    var application = MigrationApplication.create(configLoader, migrationExecutor);

    var exitCode = application.run();

    assertThat(exitCode).isEqualTo(MigrationApplication.EXIT_FAILURE);
    verifyNoInteractions(migrationExecutor);
  }

  @Test
  void run_flywayFailure_returnsNonZero() {
    when(configLoader.load()).thenReturn(new ConfigLoadResult.Loaded(SAMPLE_CONFIG));
    when(migrationExecutor.execute(SAMPLE_CONFIG))
        .thenReturn(new MigrationOutcome.Failed("Connection refused"));
    var application = MigrationApplication.create(configLoader, migrationExecutor);

    var exitCode = application.run();

    assertThat(exitCode).isEqualTo(MigrationApplication.EXIT_FAILURE);
    verify(migrationExecutor).execute(SAMPLE_CONFIG);
  }

  @Test
  void runAndExit_onSuccess_doesNotInvokeExitHandler() {
    when(configLoader.load()).thenReturn(new ConfigLoadResult.Loaded(SAMPLE_CONFIG));
    when(migrationExecutor.execute(SAMPLE_CONFIG))
        .thenReturn(new MigrationOutcome.Succeeded(0, "1"));
    var application = MigrationApplication.create(configLoader, migrationExecutor);
    var recordedExit = new AtomicInteger(-1);

    application.runAndExit(recordedExit::set);

    assertThat(recordedExit.get()).isEqualTo(-1);
  }

  @Test
  void runAndExit_onFailure_invokesExitHandlerWithFailureCode() {
    when(configLoader.load()).thenReturn(new ConfigLoadResult.Invalid("Missing password"));
    var application = MigrationApplication.create(configLoader, migrationExecutor);
    var recordedExit = new AtomicInteger(-1);

    application.runAndExit(recordedExit::set);

    assertThat(recordedExit.get()).isEqualTo(MigrationApplication.EXIT_FAILURE);
    verifyNoInteractions(migrationExecutor);
  }

  @Test
  void exitCodeFor_succeededOutcome_returnsZero() {
    var application = MigrationApplication.create(configLoader, migrationExecutor);

    assertThat(application.exitCodeFor(new MigrationOutcome.Succeeded(1, "1")))
        .isEqualTo(MigrationApplication.EXIT_SUCCESS);
  }

  @Test
  void exitCodeFor_failedOutcome_returnsFailureCode() {
    var application = MigrationApplication.create(configLoader, migrationExecutor);

    assertThat(application.exitCodeFor(new MigrationOutcome.Failed("boom")))
        .isEqualTo(MigrationApplication.EXIT_FAILURE);
  }
}
