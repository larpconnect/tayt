package org.larpconnect.tayt.integration.cucumber;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import io.cucumber.datatable.DataTable;
import io.cucumber.java.After;
import io.cucumber.java.AfterAll;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;

/** Cucumber step definitions exercising the containerized serving infrastructure end-to-end. */
public final class HealthcheckStepDefinitions {

  private static final Duration TRANSITION_TIMEOUT = Duration.ofSeconds(30);
  private static final String JSON_MEDIA_TYPE = "application/json";
  private static final String HEALTHZ_PATH = "/healthz";
  private static final String LIVENESS_PATH = "/actuator/health/liveness";
  private static final String READINESS_PATH = "/actuator/health/readiness";

  private @Nullable HttpProbeResponse lastResponse;
  private ImmutableList<HttpProbeResponse> concurrentResponses = ImmutableList.of();
  private ImmutableList<HttpProbeResponse> sweptResponses = ImmutableList.of();
  private ImmutableSet<Integer> haproxyPublishedPorts = ImmutableSet.of();
  private ImmutableSet<Integer> frontendPublishedPorts = ImmutableSet.of();
  private ImmutableSet<Integer> serverPublishedPorts = ImmutableSet.of();
  private @Nullable DrainWorkflowResult drainWorkflowResult;
  private @Nullable OutageWorkflowResult outageWorkflowResult;
  private @Nullable ContractPairResult contractPairResult;
  private @Nullable OpenApiContractValidator contractValidator;

  /** Restores the serving stack to a healthy baseline after every scenario. */
  @After
  public void restoreServingStackBaseline() {
    if (ServingStackFixture.isStarted()) {
      ServingStackFixture.acquire().restoreHealthyBaseline();
    }
  }

  /** Shuts down the shared Compose serving stack after all scenarios complete. */
  @AfterAll
  public static void shutDownServingStack() {
    ServingStackFixture.shutdownIfStarted();
  }

  /** Ensures the shared Compose serving stack is started and ready behind the Front Door Proxy. */
  @Given("the serving stack is running and ready behind the Front Door Proxy")
  public void theServingStackIsRunningAndReady() {
    var fixture = ServingStackFixture.acquire();
    fixture.awaitHealthzStatus(200, TRANSITION_TIMEOUT);
  }

  /** Marks the live backend server as degraded and waits until public health reports HTTP 500. */
  @Given("the backend server is live but degraded")
  public void theBackendServerIsLiveButDegraded() {
    var fixture = ServingStackFixture.acquire();
    fixture.createDrainFile();
    fixture.awaitHealthzStatus(500, TRANSITION_TIMEOUT);
  }

  /** Applies live server degradation twice to verify idempotency of repeated drain activation. */
  @Given("the backend server has been marked degraded repeatedly")
  public void theBackendServerHasBeenMarkedDegradedRepeatedly() {
    var fixture = ServingStackFixture.acquire();
    fixture.createDrainFile();
    fixture.awaitHealthzStatus(500, TRANSITION_TIMEOUT);
    fixture.createDrainFile();
    fixture.awaitHealthzStatus(500, TRANSITION_TIMEOUT);
  }

  /** Clears live server degradation twice to verify idempotency of repeated drain removal. */
  @Given("backend server degradation has been cleared repeatedly")
  public void backendServerDegradationHasBeenClearedRepeatedly() {
    var fixture = ServingStackFixture.acquire();
    fixture.createDrainFile();
    fixture.awaitHealthzStatus(500, TRANSITION_TIMEOUT);
    fixture.removeDrainFile();
    fixture.awaitHealthzStatus(200, TRANSITION_TIMEOUT);
    fixture.removeDrainFile();
    fixture.awaitHealthzStatus(200, TRANSITION_TIMEOUT);
  }

  /** Transitions the backend server through live degradation and back to healthy recovery. */
  @Given("the backend server has recovered from live degradation")
  public void theBackendServerHasRecoveredFromLiveDegradation() {
    var fixture = ServingStackFixture.acquire();
    fixture.createDrainFile();
    var degraded = fixture.awaitHealthzStatus(500, TRANSITION_TIMEOUT);
    assertValidHealthResponse(degraded, 500, "DOWN");
    fixture.removeDrainFile();
    fixture.awaitHealthzStatus(200, TRANSITION_TIMEOUT);
  }

  /** Stops the backend server container so HAProxy sees an unreachable upstream backend. */
  @Given("the backend server is stopped")
  public void theBackendServerIsStopped() {
    var fixture = ServingStackFixture.acquire();
    fixture.stopServerContainer();
    fixture.awaitHealthzStatus(500, TRANSITION_TIMEOUT);
  }

  /** Stops and restarts the backend server container until HAProxy observes healthy recovery. */
  @Given("the backend server has recovered after an unexpected stop")
  public void theBackendServerHasRecoveredAfterAnUnexpectedStop() {
    var fixture = ServingStackFixture.acquire();
    fixture.stopServerContainer();
    var outage = fixture.awaitHealthzStatus(500, TRANSITION_TIMEOUT);
    assertValidHealthResponse(outage, 500, "DOWN");
    fixture.startServerContainer();
    fixture.awaitHealthzStatus(200, TRANSITION_TIMEOUT);
  }

  /** Sends an HTTP GET request for the given path through the Front Door Proxy. */
  @When("an external client requests GET {string} through the Front Door Proxy")
  public void anExternalClientRequestsGet(String path) {
    lastResponse = ServingStackFixture.acquire().sendRequest("GET", path);
  }

  /** Sends an HTTP request with the given method and path through the Front Door Proxy. */
  @When("an external client sends {word} {string} through the Front Door Proxy")
  public void anExternalClientSendsMethod(String method, String path) {
    lastResponse = ServingStackFixture.acquire().sendRequest(method, path);
  }

  /** Queries each path in the data table through the Front Door Proxy. */
  @When("an external client queries the following internal paths through the Front Door Proxy:")
  public void anExternalClientQueriesInternalPaths(DataTable pathsTable) {
    var fixture = ServingStackFixture.acquire();
    sweptResponses = queryAllPaths(fixture, pathsTable.asList());
  }

  /** Queries each path across both healthy and live-degraded backend server states. */
  @When("an external client sweeps internal paths across healthy and degraded server states:")
  public void anExternalClientSweepsInternalPathsAcrossStates(DataTable pathsTable) {
    var fixture = ServingStackFixture.acquire();
    var collected = ImmutableList.<HttpProbeResponse>builder();
    collected.addAll(queryAllPaths(fixture, pathsTable.asList()));
    fixture.createDrainFile();
    fixture.awaitHealthzStatus(500, TRANSITION_TIMEOUT);
    collected.addAll(queryAllPaths(fixture, pathsTable.asList()));
    sweptResponses = collected.build();
  }

  /** Inspects published Docker host ports for the HAProxy, frontend, and server containers. */
  @When("the running Compose stack port bindings are inspected")
  public void theRunningComposeStackPortBindingsAreInspected() {
    var fixture = ServingStackFixture.acquire();
    haproxyPublishedPorts = fixture.publishedHostPortsForService("haproxy");
    frontendPublishedPorts = fixture.publishedHostPortsForService("frontend");
    serverPublishedPorts = fixture.publishedHostPortsForService("server");
  }

  /** Executes a concurrent burst of virtual-thread GET requests through the Front Door Proxy. */
  @When("{int} external clients concurrently request GET {string} through the Front Door Proxy")
  public void externalClientsConcurrentlyRequestGet(int clientCount, String path) {
    concurrentResponses = ServingStackFixture.acquire().sendConcurrentGets(path, clientCount);
  }

  /** Runs a complete graceful-drain deployment workflow from steady UP through DOWN back to UP. */
  @When("an operator performs a graceful drain and recovery cycle on the backend server")
  public void anOperatorPerformsGracefulDrainAndRecoveryCycle() {
    var fixture = ServingStackFixture.acquire();
    var initial = fixture.sendRequest("GET", HEALTHZ_PATH);
    fixture.createDrainFile();
    var degraded = fixture.awaitHealthzStatus(500, TRANSITION_TIMEOUT);
    var internalLiveness = fixture.probeServerInternalHttpStatus(8081, LIVENESS_PATH);
    fixture.removeDrainFile();
    var recovered = fixture.awaitHealthzStatus(200, TRANSITION_TIMEOUT);
    drainWorkflowResult = new DrainWorkflowResult(initial, degraded, internalLiveness, recovered);
  }

  /** Runs a sudden backend outage and restart workflow from steady UP through DOWN back to UP. */
  @When("the backend server experiences a sudden outage and restarts")
  public void theBackendServerExperiencesSuddenOutageAndRestarts() {
    var fixture = ServingStackFixture.acquire();
    var initial = fixture.sendRequest("GET", HEALTHZ_PATH);
    fixture.stopServerContainer();
    var outage = fixture.awaitHealthzStatus(500, TRANSITION_TIMEOUT);
    fixture.startServerContainer();
    var recovered = fixture.awaitHealthzStatus(200, TRANSITION_TIMEOUT);
    outageWorkflowResult = new OutageWorkflowResult(initial, outage, recovered);
  }

  /** Queries /healthz in both healthy and live-degraded states to check strict wire contracts. */
  @When("an external client queries {string} across healthy and degraded states")
  public void anExternalClientQueriesPathAcrossHealthyAndDegradedStates(String path) {
    var fixture = ServingStackFixture.acquire();
    var healthy = fixture.sendRequest("GET", path);
    fixture.createDrainFile();
    var degraded = fixture.awaitHealthzStatus(500, TRANSITION_TIMEOUT);
    contractPairResult = new ContractPairResult(healthy, degraded);
  }

  /** Clears live degradation on the backend server and waits until public health reports 200. */
  @When("live degradation is cleared on the backend server")
  public void liveDegradationIsClearedOnTheBackendServer() {
    var fixture = ServingStackFixture.acquire();
    fixture.removeDrainFile();
    fixture.awaitHealthzStatus(200, TRANSITION_TIMEOUT);
  }

  /** Asserts the last response has the expected HTTP status code and JSON media type. */
  @Then("the response status is {int} with JSON media type")
  public void theResponseStatusIsWithJsonMediaType(int expectedStatus) {
    var response = requireLastResponse();
    assertThat(response.statusCode()).as("HTTP status code").isEqualTo(expectedStatus);
    assertThat(response.normalizedMediaType())
        .as("normalized Content-Type media type")
        .isEqualTo(JSON_MEDIA_TYPE);
  }

  /** Asserts the last response has the expected HTTP status code. */
  @Then("the response status is {int}")
  public void theResponseStatusIs(int expectedStatus) {
    var response = requireLastResponse();
    assertThat(response.statusCode()).as("HTTP status code").isEqualTo(expectedStatus);
  }

  /** Asserts the Front Door Proxy denied the last request with the expected HTTP status code. */
  @Then("the Front Door Proxy denies the request with status {int}")
  public void theFrontDoorProxyDeniesTheRequest(int expectedStatus) {
    var response = requireLastResponse();
    assertThat(response.statusCode())
        .as("Front Door Proxy denial status for %s", response.path())
        .isEqualTo(expectedStatus);
  }

  /** Asserts every swept internal path request was denied with the expected HTTP status code. */
  @Then("every queried internal path is denied with status {int}")
  public void everyQueriedInternalPathIsDenied(int expectedStatus) {
    assertThat(sweptResponses).as("swept internal path responses").isNotEmpty();
    for (var response : sweptResponses) {
      assertThat(response.statusCode())
          .as("Front Door Proxy denial status for %s", response.path())
          .isEqualTo(expectedStatus);
    }
  }

  /** Asserts the last response conforms to the canonical OpenAPI 3.1 contract for GET path. */
  @Then("the response conforms to the OpenAPI 3.1 contract for GET {string}")
  public void theResponseConformsToOpenApiContract(String expectedPath) {
    var response = requireLastResponse();
    assertThat(response.path()).as("validated request path").isEqualTo(expectedPath);
    validator()
        .assertValidResponse(
            response.method(),
            response.path(),
            response.statusCode(),
            response.contentType(),
            response.body(),
            response.headers());
  }

  /** Asserts the response JSON contains exclusively the expected status field with no extras. */
  @Then("the reported health status is {string} with no extra fields")
  public void theReportedHealthStatusIsWithNoExtraFields(String expectedStatus) {
    var response = requireLastResponse();
    OpenApiContractValidator.assertExclusiveStringField(response.body(), "status", expectedStatus);
  }

  /** Asserts the response payload is JSON and does not contain an HTML gateway error page. */
  @Then("the response body is JSON rather than an HTML gateway error")
  public void theResponseBodyIsJsonRatherThanHtmlGatewayError() {
    var response = requireLastResponse();
    assertThat(response.normalizedMediaType()).isEqualTo(JSON_MEDIA_TYPE);
    assertThat(response.body().toLowerCase(Locale.ROOT)).doesNotContain("<html");
  }

  /** Asserts the Front Door Proxy publishes exclusively the expected port to the Docker host. */
  @Then("the Front Door Proxy publishes port {int} to the host")
  public void theFrontDoorProxyPublishesPortToHost(int expectedPort) {
    assertThat(haproxyPublishedPorts)
        .as("published host ports on haproxy service")
        .containsExactly(expectedPort);
  }

  /** Asserts the frontend container publishes zero ports to the Docker host. */
  @Then("the frontend service publishes no ports to the host")
  public void theFrontendServicePublishesNoPortsToHost() {
    assertThat(frontendPublishedPorts).as("published host ports on frontend service").isEmpty();
  }

  /** Asserts the backend server container publishes zero ports to the Docker host. */
  @Then("the backend server publishes no ports to the host")
  public void theBackendServerPublishesNoPortsToHost() {
    assertThat(serverPublishedPorts).as("published host ports on server service").isEmpty();
  }

  /** Asserts the internal liveness probe on the management port returns the expected status. */
  @Then("the internal liveness probe on management port {int} returns status {int}")
  public void theInternalLivenessProbeOnManagementPortReturns(int port, int expectedStatus) {
    var actualStatus =
        ServingStackFixture.acquire().probeServerInternalHttpStatus(port, LIVENESS_PATH);
    assertThat(actualStatus)
        .as("internal liveness status on server:%d%s", port, LIVENESS_PATH)
        .isEqualTo(expectedStatus);
  }

  /** Asserts the internal readiness probe on the management port returns the expected status. */
  @Then("the internal readiness probe on management port {int} returns status {int}")
  public void theInternalReadinessProbeOnManagementPortReturns(int port, int expectedStatus) {
    var actualStatus =
        ServingStackFixture.acquire().probeServerInternalHttpStatus(port, READINESS_PATH);
    assertThat(actualStatus)
        .as("internal readiness status on server:%d%s", port, READINESS_PATH)
        .isEqualTo(expectedStatus);
  }

  /** Asserts the internal public port does not expose Actuator liveness endpoints. */
  @Then("the internal public port {int} does not serve Actuator liveness probes")
  public void theInternalPublicPortDoesNotServeActuatorLivenessProbes(int port) {
    var actualStatus =
        ServingStackFixture.acquire().probeServerInternalHttpStatus(port, LIVENESS_PATH);
    assertThat(actualStatus)
        .as("internal public port status for server:%d%s", port, LIVENESS_PATH)
        .isBetween(400, 499);
  }

  /** Verifies a subsequent GET request for the given path is denied at the Front Door Proxy. */
  @Then("requesting GET {string} through the Front Door Proxy is denied with status {int}")
  public void requestingGetIsDeniedWithStatus(String path, int expectedStatus) {
    var response = ServingStackFixture.acquire().sendRequest("GET", path);
    assertThat(response.statusCode())
        .as("Front Door Proxy denial status for %s", path)
        .isEqualTo(expectedStatus);
  }

  /** Asserts every concurrent response carries the expected status and JSON media type. */
  @Then("every concurrent response has status {int} with JSON media type")
  public void everyConcurrentResponseHasStatusWithJsonMediaType(int expectedStatus) {
    assertThat(concurrentResponses).as("concurrent GET responses").isNotEmpty();
    for (var response : concurrentResponses) {
      assertThat(response.statusCode()).isEqualTo(expectedStatus);
      assertThat(response.normalizedMediaType()).isEqualTo(JSON_MEDIA_TYPE);
    }
  }

  /** Asserts every concurrent response conforms to the OpenAPI 3.1 contract for GET path. */
  @Then("every concurrent response conforms to the OpenAPI 3.1 contract for GET {string}")
  public void everyConcurrentResponseConformsToOpenApiContract(String expectedPath) {
    assertThat(concurrentResponses).as("concurrent GET responses").isNotEmpty();
    var activeValidator = validator();
    for (var response : concurrentResponses) {
      assertThat(response.path()).isEqualTo(expectedPath);
      activeValidator.assertValidResponse(
          response.method(),
          response.path(),
          response.statusCode(),
          response.contentType(),
          response.body(),
          response.headers());
    }
  }

  /** Asserts every concurrent response reports exclusively the expected health status value. */
  @Then("every concurrent response reports health status {string} with no extra fields")
  public void everyConcurrentResponseReportsHealthStatus(String expectedStatus) {
    assertThat(concurrentResponses).as("concurrent GET responses").isNotEmpty();
    for (var response : concurrentResponses) {
      OpenApiContractValidator.assertExclusiveStringField(
          response.body(), "status", expectedStatus);
    }
  }

  /**
   * Asserts all phases of the graceful-drain deployment workflow met OpenAPI and liveness rules.
   */
  @Then(
      "the graceful drain workflow observes OpenAPI-valid 200 UP, 500 DOWN with healthy liveness,"
          + " and 200 UP recovery")
  public void theGracefulDrainWorkflowObservesExpectedPhases() {
    var result = requireDrainWorkflowResult();
    assertValidHealthResponse(result.initial(), 200, "UP");
    assertValidHealthResponse(result.degraded(), 500, "DOWN");
    assertThat(result.internalLivenessStatus())
        .as("internal management liveness during graceful drain")
        .isEqualTo(200);
    assertValidHealthResponse(result.recovered(), 200, "UP");
  }

  /** Asserts all phases of the sudden backend outage and restart workflow met OpenAPI rules. */
  @Then(
      "the outage recovery workflow observes OpenAPI-valid 200 UP, JSON 500 DOWN, and 200 UP"
          + " recovery")
  public void theOutageRecoveryWorkflowObservesExpectedPhases() {
    var result = requireOutageWorkflowResult();
    assertValidHealthResponse(result.initial(), 200, "UP");
    assertValidHealthResponse(result.outage(), 500, "DOWN");
    assertThat(result.outage().body().toLowerCase(Locale.ROOT)).doesNotContain("<html");
    assertValidHealthResponse(result.recovered(), 200, "UP");
  }

  /**
   * Asserts both healthy 200 and degraded 500 responses enforce JSON media type and closed schema.
   */
  @Then(
      "both healthy and degraded responses enforce JSON media type and closed OpenAPI 3.1 schemas")
  public void bothHealthyAndDegradedResponsesEnforceJsonMediaTypeAndClosedSchemas() {
    var result = requireContractPairResult();
    assertValidHealthResponse(result.healthy(), 200, "UP");
    assertThat(result.healthy().body().toLowerCase(Locale.ROOT)).doesNotContain("<html");
    assertValidHealthResponse(result.degraded(), 500, "DOWN");
    assertThat(result.degraded().body().toLowerCase(Locale.ROOT)).doesNotContain("<html");
  }

  private void assertValidHealthResponse(
      HttpProbeResponse response, int expectedStatus, String expectedHealthStatus) {
    assertThat(response.statusCode()).isEqualTo(expectedStatus);
    assertThat(response.normalizedMediaType()).isEqualTo(JSON_MEDIA_TYPE);
    validator()
        .assertValidResponse(
            response.method(),
            response.path(),
            response.statusCode(),
            response.contentType(),
            response.body(),
            response.headers());
    OpenApiContractValidator.assertExclusiveStringField(
        response.body(), "status", expectedHealthStatus);
  }

  private static ImmutableList<HttpProbeResponse> queryAllPaths(
      ServingStackFixture fixture, List<@Nullable String> paths) {
    var results = ImmutableList.<HttpProbeResponse>builder();
    for (@Nullable String path : paths) {
      if (path == null) {
        throw new AssertionError("Internal path table entry must not be null");
      }
      results.add(fixture.sendRequest("GET", path));
    }
    return results.build();
  }

  private HttpProbeResponse requireLastResponse() {
    if (lastResponse == null) {
      throw new AssertionError("No HTTP probe response has been recorded in this scenario");
    }
    return lastResponse;
  }

  private DrainWorkflowResult requireDrainWorkflowResult() {
    if (drainWorkflowResult == null) {
      throw new AssertionError("No graceful drain workflow result has been recorded");
    }
    return drainWorkflowResult;
  }

  private OutageWorkflowResult requireOutageWorkflowResult() {
    if (outageWorkflowResult == null) {
      throw new AssertionError("No outage recovery workflow result has been recorded");
    }
    return outageWorkflowResult;
  }

  private ContractPairResult requireContractPairResult() {
    if (contractPairResult == null) {
      throw new AssertionError("No healthy/degraded contract pair result has been recorded");
    }
    return contractPairResult;
  }

  private OpenApiContractValidator validator() {
    if (contractValidator == null) {
      contractValidator = OpenApiContractValidator.fromDefaultClasspath();
    }
    return contractValidator;
  }

  private record DrainWorkflowResult(
      HttpProbeResponse initial,
      HttpProbeResponse degraded,
      int internalLivenessStatus,
      HttpProbeResponse recovered) {}

  private record OutageWorkflowResult(
      HttpProbeResponse initial, HttpProbeResponse outage, HttpProbeResponse recovered) {}

  private record ContractPairResult(HttpProbeResponse healthy, HttpProbeResponse degraded) {}
}
