package org.larpconnect.tayt.integration.cucumber;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.errorprone.annotations.Immutable;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;

/**
 * Cucumber step definitions verifying end-to-end ECS structured JSON logging, {@code X-Trace-Id}
 * response header correlation, inbound W3C {@code traceparent} propagation, and secret non-leakage
 * across the containerized serving stack.
 */
public final class ObservabilityStepDefinitions {

  private static final Duration LOG_CORRELATION_TIMEOUT = Duration.ofSeconds(5);
  private static final String JSON_MEDIA_TYPE = "application/json";
  private static final String PROBLEM_JSON_MEDIA_TYPE = "application/problem+json";
  private static final String X_TRACE_ID_HEADER = "X-Trace-Id";
  private static final String TRACEPARENT_HEADER = "traceparent";
  private static final String LOGOUT_PATH = "/api/auth/logout";
  private static final String CALLBACK_PATH = "/api/auth/callback/google";
  private static final String PROBE_CALLBACK_CODE = "secret-probe-code-918273";

  private @Nullable TracedResponsePair responsePair;
  private @Nullable HttpProbeResponse tracedWarningResponse;
  private @Nullable String tracedWarningOpenApiPath;
  private ComposeServerLogInspector.@Nullable ServerLogInspection lastLogInspection;
  private ImmutableList<String> probeSecrets = ImmutableList.of();
  private @Nullable OpenApiContractValidator contractValidator;

  /** Requests two public endpoints without a {@code traceparent} header through HAProxy. */
  @When("an external client requests GET {string} and GET {string} without a traceparent header")
  public void externalClientRequestsEndpointsWithoutTraceparent(
      String firstPath, String secondPath) {
    var fixture = ServingStackFixture.acquire();
    var first = fixture.sendRequest("GET", firstPath);
    var second = fixture.sendRequest("GET", secondPath);
    responsePair = new TracedResponsePair(first, second);
  }

  /** Requests two public endpoints carrying an inbound W3C {@code traceparent} header. */
  @When(
      "an external client requests GET {string} and GET {string} with W3C traceparent trace"
          + " {string} and parent span {string}")
  public void externalClientRequestsEndpointsWithTraceparent(
      String firstPath, String secondPath, String traceId, String parentSpanId) {
    var fixture = ServingStackFixture.acquire();
    var headers = ImmutableMap.of(TRACEPARENT_HEADER, buildTraceparent(traceId, parentSpanId));
    var first = fixture.sendRequestWithHeaders("GET", firstPath, headers);
    var second = fixture.sendRequestWithHeaders("GET", secondPath, headers);
    responsePair = new TracedResponsePair(first, second);
  }

  /** Sends a cross-site logout POST with a probe session cookie and W3C {@code traceparent}. */
  @When(
      "an external client triggers a cross-site logout warning with W3C traceparent trace"
          + " {string} and parent span {string} carrying probe session cookie {string}")
  public void externalClientTriggersCrossSiteLogoutWarning(
      String traceId, String parentSpanId, String probeSessionCookie) {
    var fixture = ServingStackFixture.acquire();
    probeSecrets = ImmutableList.of(probeSessionCookie);
    var headers =
        ImmutableMap.of(
            TRACEPARENT_HEADER,
            buildTraceparent(traceId, parentSpanId),
            "Origin",
            "https://evil.example",
            "Cookie",
            ComposeAuthBrowserSupport.SESSION_COOKIE_NAME + "=" + probeSessionCookie);
    tracedWarningResponse = fixture.sendRequestWithHeaders("POST", LOGOUT_PATH, headers);
    tracedWarningOpenApiPath = LOGOUT_PATH;
  }

  /** Sends an invalid OIDC callback GET with probe secrets and W3C {@code traceparent}. */
  @When(
      "an external client triggers an invalid OIDC callback warning with W3C traceparent trace"
          + " {string} and parent span {string} carrying probe state {string} and binding cookie"
          + " {string}")
  public void externalClientTriggersInvalidOidcCallbackWarning(
      String traceId, String parentSpanId, String probeState, String probeBindingCookie) {
    var fixture = ServingStackFixture.acquire();
    probeSecrets = ImmutableList.of(PROBE_CALLBACK_CODE, probeState, probeBindingCookie);
    var headers =
        ImmutableMap.of(
            TRACEPARENT_HEADER,
            buildTraceparent(traceId, parentSpanId),
            "Cookie",
            "tayt_oauth_state=" + probeBindingCookie);
    var pathWithQuery = CALLBACK_PATH + "?code=" + PROBE_CALLBACK_CODE + "&state=" + probeState;
    tracedWarningResponse = fixture.sendRequestWithHeaders("GET", pathWithQuery, headers);
    tracedWarningOpenApiPath = CALLBACK_PATH;
  }

  /** Inspects the running server container stdout log stream after pre-launch migration. */
  @When("the server container stdout log stream is inspected after pre-launch migration completes")
  public void serverContainerStdoutLogStreamIsInspected() {
    var fixture = ServingStackFixture.acquire();
    lastLogInspection =
        ComposeServerLogInspector.inspectCurrentServerStdout(fixture.serverContainer());
  }

  /** Asserts both uncorrelated responses are OpenAPI-valid 200 with distinct 32-hex trace IDs. */
  @Then(
      "both uncorrelated responses return OpenAPI-valid HTTP 200 with distinct 32-hex lowercase"
          + " X-Trace-Id headers")
  public void bothUncorrelatedResponsesReturnValidDistinctTraceIds() {
    var pair = requireResponsePair();
    assertValidOpenApiResponse(pair.first(), pair.first().path(), 200, JSON_MEDIA_TYPE);
    assertValidOpenApiResponse(pair.second(), pair.second().path(), 200, JSON_MEDIA_TYPE);

    var firstTraceId = requireValidTraceIdHeader(pair.first());
    var secondTraceId = requireValidTraceIdHeader(pair.second());
    assertThat(secondTraceId)
        .as("independent uncorrelated requests must receive distinct X-Trace-Id values")
        .isNotEqualTo(firstTraceId);
  }

  /** Asserts both correlated responses are OpenAPI-valid 200 echoing the caller trace ID. */
  @Then("both correlated responses return OpenAPI-valid HTTP 200 echoing X-Trace-Id {string}")
  public void bothCorrelatedResponsesEchoTraceId(String expectedTraceId) {
    var pair = requireResponsePair();
    assertValidOpenApiResponse(pair.first(), pair.first().path(), 200, JSON_MEDIA_TYPE);
    assertValidOpenApiResponse(pair.second(), pair.second().path(), 200, JSON_MEDIA_TYPE);
    assertThat(requireValidTraceIdHeader(pair.first())).isEqualTo(expectedTraceId);
    assertThat(requireValidTraceIdHeader(pair.second())).isEqualTo(expectedTraceId);
  }

  /** Asserts the traced warning response returns OpenAPI-valid problem details and trace ID. */
  @Then(
      "the traced warning response returns OpenAPI-valid HTTP {int} problem details echoing"
          + " X-Trace-Id {string}")
  public void tracedWarningResponseReturnsValidProblemDetailsEchoingTraceId(
      int expectedStatus, String expectedTraceId) {
    var response = requireTracedWarningResponse();
    var openApiPath = requireTracedWarningOpenApiPath();
    assertValidOpenApiResponse(response, openApiPath, expectedStatus, PROBLEM_JSON_MEDIA_TYPE);
    assertThat(requireValidTraceIdHeader(response)).isEqualTo(expectedTraceId);
  }

  /** Verifies a correlated ECS JSON record appears on server stdout with a distinct child span. */
  @Then(
      "the server container stdout contains a correlated ECS JSON {string} record for trace"
          + " {string} with a child span distinct from {string}")
  public void serverContainerStdoutContainsCorrelatedEcsRecord(
      String expectedLevel, String expectedTraceId, String inboundParentSpanId) {
    var fixture = ServingStackFixture.acquire();
    var result =
        ComposeServerLogInspector.awaitCorrelatedRecord(
            fixture.serverContainer(),
            expectedTraceId,
            expectedLevel,
            inboundParentSpanId,
            LOG_CORRELATION_TIMEOUT);
    lastLogInspection = result.inspection();
  }

  /** Asserts every post-migration server stdout line is valid single-line ECS JSON. */
  @Then(
      "every post-migration server stdout line parses as a single-line ECS JSON object for"
          + " service {string}")
  public void everyPostMigrationServerStdoutLineParsesAsEcsJson(String expectedServiceName) {
    ComposeServerLogInspector.assertAllActiveServerLinesValidEcs(
        requireLogInspection(), expectedServiceName);
  }

  /** Asserts server container stdout has zero OTLP collector errors and zero test fallback. */
  @Then(
      "the server container stdout contains zero OTLP collector connection errors and zero"
          + " plain-text test logback fallback lines")
  public void serverContainerStdoutContainsZeroOtlpErrorsAndZeroTestFallback() {
    ComposeServerLogInspector.assertNoOtlpErrorsOrTestLogbackFallback(requireLogInspection());
  }

  /** Asserts neither scenario probe secrets nor ephemeral database credentials appear in logs. */
  @Then("the inspected server ECS JSON logs leak neither probe secrets nor database credentials")
  public void inspectedServerEcsJsonLogsLeakNoSecrets() {
    var fixture = ServingStackFixture.acquire();
    var credentials = fixture.databaseCredentials();
    var forbiddenSecrets =
        ImmutableList.<String>builder()
            .addAll(probeSecrets)
            .add(credentials.superuserPassword())
            .add(credentials.migrationPassword())
            .add(credentials.adminPassword())
            .add(credentials.userPassword())
            .build();
    ComposeServerLogInspector.assertNoSecretLeakage(requireLogInspection(), forbiddenSecrets);
  }

  private void assertValidOpenApiResponse(
      HttpProbeResponse response,
      String openApiPath,
      int expectedStatus,
      String expectedMediaType) {
    assertThat(response.statusCode())
        .as("HTTP status for %s %s", response.method(), response.path())
        .isEqualTo(expectedStatus);
    assertThat(response.normalizedMediaType())
        .as("normalized media type for %s %s", response.method(), response.path())
        .isEqualTo(expectedMediaType);
    validator()
        .assertValidResponse(
            response.method(),
            openApiPath,
            response.statusCode(),
            response.contentType(),
            response.body(),
            response.headers());
  }

  private static String requireValidTraceIdHeader(HttpProbeResponse response) {
    var traceId = response.header(X_TRACE_ID_HEADER);
    if (traceId == null) {
      throw new AssertionError(
          "Missing X-Trace-Id header for " + response.method() + " " + response.path());
    }
    assertThat(traceId)
        .as("X-Trace-Id header for %s %s", response.method(), response.path())
        .matches(ComposeServerLogInspector.TRACE_ID_PATTERN)
        .isNotEqualTo(ComposeServerLogInspector.ZERO_TRACE_ID);
    return traceId;
  }

  private static String buildTraceparent(String traceId, String parentSpanId) {
    return "00-" + traceId + "-" + parentSpanId + "-01";
  }

  private TracedResponsePair requireResponsePair() {
    if (responsePair == null) {
      throw new AssertionError("No traced response pair has been recorded in this scenario");
    }
    return responsePair;
  }

  private HttpProbeResponse requireTracedWarningResponse() {
    if (tracedWarningResponse == null) {
      throw new AssertionError("No traced warning response has been recorded in this scenario");
    }
    return tracedWarningResponse;
  }

  private String requireTracedWarningOpenApiPath() {
    if (tracedWarningOpenApiPath == null) {
      throw new AssertionError("No traced warning OpenAPI path has been recorded in this scenario");
    }
    return tracedWarningOpenApiPath;
  }

  private ComposeServerLogInspector.ServerLogInspection requireLogInspection() {
    if (lastLogInspection == null) {
      throw new AssertionError(
          "No server stdout log inspection has been recorded in this scenario");
    }
    return lastLogInspection;
  }

  private OpenApiContractValidator validator() {
    if (contractValidator == null) {
      contractValidator = OpenApiContractValidator.fromDefaultClasspath();
    }
    return contractValidator;
  }

  @Immutable
  private record TracedResponsePair(HttpProbeResponse first, HttpProbeResponse second) {}
}
