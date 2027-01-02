package org.larpconnect.tayt.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.Location;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
final class FlywayMigrationExecutorTest {
  private static final MigrationConfig SAMPLE_CONFIG =
      new MigrationConfig("jdbc:postgresql://database:5432/tayt", "tayt", "top-secret", 15, 2);

  private final Flyway flyway;

  FlywayMigrationExecutorTest(@Mock Flyway flyway) {
    this.flyway = flyway;
  }

  @Test
  void execute_pendingMigrationSucceeds_configuresFlywayAndReturnsSucceededOutcome() {
    var migrateResult = new MigrateResult("12.11.0", "tayt", "tayt", "PostgreSQL");
    migrateResult.migrationsExecuted = 1;
    migrateResult.targetSchemaVersion = "1";
    when(flyway.migrate()).thenReturn(migrateResult);
    var configuration = stubRealConfiguration();
    var executor = FlywayMigrationExecutor.create(() -> configuration);

    var outcome = executor.execute(SAMPLE_CONFIG);

    assertThat(outcome).isEqualTo(new MigrationOutcome.Succeeded(1, "1"));
    assertThat(configuration.getDataSource()).isNotNull();
    assertThat(configuration.getDefaultSchema()).isEqualTo("tayt");
    assertThat(configuration.getSchemas()).containsExactly("tayt");
    assertThat(configuration.isCreateSchemas()).isTrue();
    assertThat(configuration.getLocations())
        .extracting(Location::getDescriptor)
        .containsExactly("classpath:db/migration");
    assertThat(configuration.getConnectRetries()).isEqualTo(15);
    assertThat(configuration.getConnectRetriesInterval()).isEqualTo(2);
    verify(flyway).migrate();
  }

  @Test
  void execute_alreadyMigratedIdempotently_returnsZeroExecutedAndVersion() {
    var migrateResult = new MigrateResult("12.11.0", "tayt", "tayt", "PostgreSQL");
    migrateResult.migrationsExecuted = 0;
    migrateResult.targetSchemaVersion = null;
    when(flyway.migrate()).thenReturn(migrateResult);
    var configuration = stubRealConfiguration();
    var executor = FlywayMigrationExecutor.create(() -> configuration);

    var outcome = executor.execute(SAMPLE_CONFIG);

    assertThat(outcome).isEqualTo(new MigrationOutcome.Succeeded(0, "none"));
  }

  @Test
  void execute_flywayExceptionWithMessage_returnsFailedOutcomeWithoutLeakingPassword() {
    var configuration = stubRealConfiguration();
    var configWithQuery =
        new MigrationConfig(
            "jdbc:postgresql://database:5432/tayt?sslmode=require&password=url-secret",
            "tayt",
            "top-secret",
            15,
            2);
    when(flyway.migrate()).thenThrow(new FlywayException("Checksum mismatch on V1"));
    var executor = FlywayMigrationExecutor.create(() -> configuration);

    var outcome = executor.execute(configWithQuery);

    assertThat(outcome).isEqualTo(new MigrationOutcome.Failed("Checksum mismatch on V1"));
  }

  @Test
  void execute_flywayExceptionWithoutMessage_fallsBackToExceptionClassName() {
    var configuration = stubRealConfiguration();
    when(flyway.migrate()).thenThrow(new FlywayException());
    var executor = FlywayMigrationExecutor.create(() -> configuration);

    var outcome = executor.execute(SAMPLE_CONFIG);

    assertThat(outcome).isEqualTo(new MigrationOutcome.Failed("FlywayException"));
  }

  @Test
  void execute_unexpectedRuntimeException_returnsFailedOutcome() {
    var configuration = stubRealConfiguration();
    when(flyway.migrate()).thenThrow(new IllegalStateException("Driver unavailable"));
    var executor = FlywayMigrationExecutor.create(() -> configuration);

    var outcome = executor.execute(SAMPLE_CONFIG);

    assertThat(outcome).isEqualTo(new MigrationOutcome.Failed("Driver unavailable"));
  }

  @Test
  void execute_unexpectedRuntimeExceptionWithoutMessage_fallsBackToClassName() {
    var configuration = stubRealConfiguration();
    when(flyway.migrate()).thenThrow(new IllegalStateException());
    var executor = FlywayMigrationExecutor.create(() -> configuration);

    var outcome = executor.execute(SAMPLE_CONFIG);

    assertThat(outcome).isEqualTo(new MigrationOutcome.Failed("IllegalStateException"));
  }

  @Test
  void execute_orderedV1ThroughV7ThenIdempotentRerun_reportsSevenExecutedThenZero() {
    var initialResult = new MigrateResult("12.11.0", "tayt", "tayt", "PostgreSQL");
    initialResult.migrationsExecuted = 7;
    initialResult.targetSchemaVersion = "7";
    var rerunResult = new MigrateResult("12.11.0", "tayt", "tayt", "PostgreSQL");
    rerunResult.migrationsExecuted = 0;
    rerunResult.targetSchemaVersion = "7";
    when(flyway.migrate()).thenReturn(initialResult, rerunResult);
    var configuration = stubRealConfiguration();
    var executor = FlywayMigrationExecutor.create(() -> configuration);

    var firstOutcome = executor.execute(SAMPLE_CONFIG);
    var secondOutcome = executor.execute(SAMPLE_CONFIG);

    assertThat(firstOutcome).isEqualTo(new MigrationOutcome.Succeeded(7, "7"));
    assertThat(secondOutcome).isEqualTo(new MigrationOutcome.Succeeded(0, "7"));
  }

  @Test
  void createDefault_defaultClasspath_returnsExecutorAndFindsMigrationResources() {
    var executor = FlywayMigrationExecutor.createDefault();
    var v1Resource =
        FlywayMigrationExecutorTest.class.getResource(
            "/db/migration/V1__initialize_schemas_and_privileges.sql");
    var v2Resource =
        FlywayMigrationExecutorTest.class.getResource(
            "/db/migration/V2__create_identity_and_oauth_tables.sql");
    var v3Resource =
        FlywayMigrationExecutorTest.class.getResource(
            "/db/migration/V3__add_profile_details_and_onboarding.sql");
    var v4Resource =
        FlywayMigrationExecutorTest.class.getResource(
            "/db/migration/V4__add_user_session_factors.sql");
    var v5Resource =
        FlywayMigrationExecutorTest.class.getResource(
            "/db/migration/V5__add_instance_admins_and_studios.sql");
    var v6Resource =
        FlywayMigrationExecutorTest.class.getResource("/db/migration/V6__add_studio_invites.sql");
    var v7Resource =
        FlywayMigrationExecutorTest.class.getResource("/db/migration/V7__add_studio_requests.sql");
    var logbackResource = FlywayMigrationExecutorTest.class.getResource("/logback.xml");

    assertThat(executor).isInstanceOf(DefaultFlywayMigrationExecutor.class);
    assertThat(v1Resource).isNotNull();
    assertThat(v2Resource).isNotNull();
    assertThat(v3Resource).isNotNull();
    assertThat(v4Resource).isNotNull();
    assertThat(v5Resource).isNotNull();
    assertThat(v6Resource).isNotNull();
    assertThat(v7Resource).isNotNull();
    assertThat(logbackResource).isNotNull();
  }

  private FluentConfiguration stubRealConfiguration() {
    var configuration = spy(Flyway.configure());
    doReturn(flyway).when(configuration).load();
    return configuration;
  }
}
