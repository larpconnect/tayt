package org.larpconnect.tayt.integration.cucumber;

import static org.assertj.core.api.Assertions.assertThat;

import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.time.Duration;
import org.jspecify.annotations.Nullable;

/**
 * Cucumber step definitions verifying PostgreSQL 19+, PostGIS, credentials, and outage recovery.
 */
public final class DatabaseStepDefinitions {

  private static final Duration TRANSITION_TIMEOUT = Duration.ofSeconds(30);
  private static final int VERSION_NUM_MAJOR_FACTOR = 10_000;

  private int postgresVersionNumber;
  private @Nullable String postgisVersion;
  private ComposeDatabaseSupport.@Nullable CommandOutcome composeConfigOutcome;

  /** Stops the database container and waits until public health degrades to HTTP 500. */
  @Given("the database container is stopped")
  public void theDatabaseContainerIsStopped() {
    var fixture = ServingStackFixture.acquire();
    fixture.stopDatabaseContainer();
    fixture.awaitHealthzStatus(500, TRANSITION_TIMEOUT);
  }

  /** Restarts the database container and waits until public health recovers to HTTP 200. */
  @When("the database container is started again")
  public void theDatabaseContainerIsStartedAgain() {
    var fixture = ServingStackFixture.acquire();
    fixture.startDatabaseContainer();
    fixture.awaitHealthzStatus(200, TRANSITION_TIMEOUT);
  }

  /**
   * Queries PostgreSQL version and PostGIS extension availability inside the database container.
   */
  @When("the running database engine and PostGIS extension are queried")
  public void theRunningDatabaseEngineAndPostgisExtensionAreQueried() {
    var fixture = ServingStackFixture.acquire();
    postgresVersionNumber = fixture.queryPostgresVersionNumber();
    postgisVersion = fixture.queryPostgisVersion();
  }

  /** Evaluates compose.yaml with TAYT_DATABASE_PASSWORD unset in the environment. */
  @When("Docker Compose evaluates compose.yaml without TAYT_DATABASE_PASSWORD")
  public void dockerComposeEvaluatesWithoutDatabasePassword() {
    composeConfigOutcome =
        ComposeDatabaseSupport.runComposeConfigWithoutPassword(
            ServingStackFixture.resolveComposeFile(), null);
  }

  /** Evaluates compose.yaml with TAYT_DATABASE_PASSWORD set to an empty string. */
  @When("Docker Compose evaluates compose.yaml with an empty TAYT_DATABASE_PASSWORD")
  public void dockerComposeEvaluatesWithEmptyDatabasePassword() {
    composeConfigOutcome =
        ComposeDatabaseSupport.runComposeConfigWithoutPassword(
            ServingStackFixture.resolveComposeFile(), "");
  }

  /** Asserts the database container publishes zero ports to the Docker host. */
  @Then("the database service publishes no ports to the host")
  public void theDatabaseServicePublishesNoPortsToHost() {
    var publishedPorts = ServingStackFixture.acquire().publishedHostPortsForService("database");
    assertThat(publishedPorts).as("published host ports on database service").isEmpty();
  }

  /** Asserts the running PostgreSQL major version meets or exceeds the expected minimum. */
  @Then("the database reports PostgreSQL major version {int} or higher")
  public void theDatabaseReportsPostgresMajorVersionOrHigher(int minimumMajor) {
    assertThat(postgresVersionNumber)
        .as("PostgreSQL server_version_num")
        .isGreaterThanOrEqualTo(minimumMajor * VERSION_NUM_MAJOR_FACTOR);
  }

  /** Asserts PostGIS is installed and reports a numeric version string. */
  @Then("PostGIS is installed and reports a valid version")
  public void postgisIsInstalledAndReportsValidVersion() {
    assertThat(postgisVersion)
        .as("PostGIS_Version() output")
        .isNotNull()
        .isNotBlank()
        .matches("^\\d+\\.\\d+.*");
  }

  /** Asserts Compose configuration evaluation exited non-zero naming the missing variable. */
  @Then("Compose configuration fails closed referencing {string}")
  public void composeConfigurationFailsClosedReferencing(String variableName) {
    var outcome = composeConfigOutcome;
    if (outcome == null) {
      throw new AssertionError("No Compose config evaluation outcome has been recorded");
    }
    assertThat(outcome.exitCode()).as("docker compose config exit code").isNotZero();
    assertThat(outcome.stderr()).as("docker compose config stderr").contains(variableName);
  }
}
