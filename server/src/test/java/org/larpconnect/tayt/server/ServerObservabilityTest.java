package org.larpconnect.tayt.server;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.slf4j.Logger.ROOT_LOGGER_NAME;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.database.AdminDatabase;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.auth.OauthProviderResolution;
import org.larpconnect.tayt.server.auth.GoogleOidcClient;
import org.larpconnect.tayt.server.auth.IdTokenVerificationResult;
import org.larpconnect.tayt.server.auth.OidcClaimsValidator;
import org.larpconnect.tayt.server.auth.OidcDiscoveryClient;
import org.larpconnect.tayt.server.auth.OidcDiscoveryResult;
import org.larpconnect.tayt.server.auth.OidcIdTokenVerifier;
import org.larpconnect.tayt.server.auth.OidcTokenExchangeResult;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import org.mockito.Answers;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.task.TaskExecutionAutoConfiguration;
import org.springframework.boot.micrometer.tracing.test.autoconfigure.AutoConfigureTracing;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.env.Environment;
import org.springframework.core.task.AsyncTaskExecutor;
import org.springframework.core.task.support.ContextPropagatingTaskDecorator;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "management.server.port=0",
      "tayt.database.health-probe.cache-ttl=PT0S",
      "tayt.auth.google.client-id=obs-client-id",
      "tayt.auth.google.client-secret=obs-client-secret",
      "tayt.auth.public-base-url=http://localhost:8080"
    })
@AutoConfigureTracing
@ContextConfiguration(initializers = OidcTraceStub.Initializer.class)
@MockitoBean(
    name = "userJdbcClient",
    types = JdbcClient.class,
    answers = Answers.RETURNS_DEEP_STUBS)
@MockitoBean(
    name = "adminJdbcClient",
    types = JdbcClient.class,
    answers = Answers.RETURNS_DEEP_STUBS)
@MockitoBean(types = AdminAuthRepository.class)
final class ServerObservabilityTest {
  private static final String TRACE_ID_PATTERN = "^[0-9a-f]{32}$";
  private static final String SPAN_ID_PATTERN = "^[0-9a-f]{16}$";
  private static final String ZERO_TRACE_ID = "00000000000000000000000000000000";
  private static final String ZERO_SPAN_ID = "0000000000000000";
  private static final String INBOUND_TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
  private static final String INBOUND_PARENT_SPAN_ID = "00f067aa0ba902b7";
  private static final String INBOUND_TRACEPARENT =
      "00-" + INBOUND_TRACE_ID + "-" + INBOUND_PARENT_SPAN_ID + "-01";

  private final Environment environment;
  private final JdbcClient userJdbcClient;
  private final JdbcClient adminJdbcClient;
  private final AdminAuthRepository adminAuthRepository;
  private final ContextPropagatingTaskDecorator taskDecorator;
  private final AsyncTaskExecutor asyncTaskExecutor;
  private final ObservationRegistry observationRegistry;
  private final OidcDiscoveryClient oidcDiscoveryClient;
  private final GoogleOidcClient googleOidcClient;
  private final OidcIdTokenVerifier oidcIdTokenVerifier;
  private final OidcTraceStub oidcStub;
  private final RestTestClient publicClient;
  private final OpenApiContractValidator contractValidator =
      OpenApiContractValidator.fromDefaultClasspath();
  private final AtomicReference<@Nullable String> capturedMdcTraceId = new AtomicReference<>();
  private final AtomicReference<@Nullable String> capturedMdcSpanId = new AtomicReference<>();
  private ListAppender<ILoggingEvent> rootLogAppender = new ListAppender<>();

  @Autowired
  ServerObservabilityTest(
      @LocalServerPort int serverPort,
      Environment environment,
      JdbcClient userJdbcClient,
      @AdminDatabase JdbcClient adminJdbcClient,
      AdminAuthRepository adminAuthRepository,
      ContextPropagatingTaskDecorator taskDecorator,
      @Qualifier(TaskExecutionAutoConfiguration.APPLICATION_TASK_EXECUTOR_BEAN_NAME)
          AsyncTaskExecutor asyncTaskExecutor,
      ObservationRegistry observationRegistry,
      OidcDiscoveryClient oidcDiscoveryClient,
      GoogleOidcClient googleOidcClient,
      OidcIdTokenVerifier oidcIdTokenVerifier,
      OidcTraceStub oidcStub) {
    this.environment = environment;
    this.userJdbcClient = userJdbcClient;
    this.adminJdbcClient = adminJdbcClient;
    this.adminAuthRepository = adminAuthRepository;
    this.taskDecorator = taskDecorator;
    this.asyncTaskExecutor = asyncTaskExecutor;
    this.observationRegistry = observationRegistry;
    this.oidcDiscoveryClient = oidcDiscoveryClient;
    this.googleOidcClient = googleOidcClient;
    this.oidcIdTokenVerifier = oidcIdTokenVerifier;
    this.oidcStub = oidcStub;
    this.publicClient =
        RestTestClient.bindToServer().baseUrl("http://localhost:" + serverPort).build();
  }

  @BeforeEach
  void setUp() {
    capturedMdcTraceId.set(null);
    capturedMdcSpanId.set(null);
    oidcStub.clearCapturedHeaders();
    reset(adminAuthRepository);
    stubHealthyDatabasesWithMdcCapture();
    rootLogAppender = new ListAppender<>();
    rootLogAppender.start();
    rootLogger().addAppender(rootLogAppender);
  }

  @AfterEach
  void tearDown() {
    rootLogger().detachAppender(rootLogAppender);
    rootLogAppender.stop();
    MDC.clear();
  }

  @Test
  void observabilityConfiguration_defaults_disableOtlpExportAndWirePropagationBeans() {
    assertThat(environment.getProperty("logging.structured.format.console")).isEqualTo("ecs");
    assertThat(environment.getProperty("management.observations.conventions"))
        .isEqualTo("open-telemetry");
    assertThat(environment.getProperty("management.opentelemetry.tracing.sampler"))
        .isEqualTo("trace-id-ratio");
    assertThat(environment.getProperty("management.tracing.sampling.probability")).isEqualTo("1.0");
    assertThat(environment.getProperty("management.tracing.propagation.consume")).isEqualTo("w3c");
    assertThat(environment.getProperty("management.tracing.baggage.enabled")).isEqualTo("false");
    assertThat(environment.getProperty("management.tracing.export.otlp.enabled"))
        .isEqualTo("false");
    assertThat(environment.getProperty("management.otlp.metrics.export.enabled"))
        .isEqualTo("false");
    assertThat(environment.getProperty("management.logging.export.otlp.enabled"))
        .isEqualTo("false");
    assertThat(environment.getProperty("spring.task.execution.propagate-context"))
        .isEqualTo("true");
    assertThat(taskDecorator).isNotNull();
    assertThat(asyncTaskExecutor).isNotNull();
    assertThat(observationRegistry).isNotSameAs(ObservationRegistry.NOOP);

    publicClient.get().uri("/healthz").exchange().expectStatus().isOk();
    assertZeroOtlpExportErrors();
  }

  @Test
  void inboundRequests_withoutTraceparent_generateValidTraceIdHeaderAndPopulateMdc() {
    var healthzResult = exchangeGet("/healthz");
    assertThat(healthzResult.getStatus().value()).isEqualTo(200);
    assertOpenApiResponse(healthzResult, "GET", "/healthz", 200);
    var healthzTraceId = healthzResult.getResponseHeaders().getFirst("X-Trace-Id");
    assertValidGeneratedTraceId(healthzTraceId);
    assertThat(capturedMdcTraceId.get()).isEqualTo(healthzTraceId);
    assertValidChildSpan(ZERO_SPAN_ID);

    var sessionResult = exchangeGet("/api/auth/session");
    assertThat(sessionResult.getStatus().value()).isEqualTo(200);
    assertOpenApiResponse(sessionResult, "GET", "/api/auth/session", 200);
    var sessionTraceId = sessionResult.getResponseHeaders().getFirst("X-Trace-Id");
    assertValidGeneratedTraceId(sessionTraceId);
    assertThat(sessionTraceId).isNotEqualTo(healthzTraceId);
    assertZeroOtlpExportErrors();
  }

  @Test
  void inboundRequests_withW3cTraceparent_preserveTraceIdAndCreateDistinctChildSpan() {
    var healthzResult = exchangeGet("/healthz", "traceparent", INBOUND_TRACEPARENT);
    assertThat(healthzResult.getStatus().value()).isEqualTo(200);
    assertOpenApiResponse(healthzResult, "GET", "/healthz", 200);
    assertThat(healthzResult.getResponseHeaders().getFirst("X-Trace-Id"))
        .isEqualTo(INBOUND_TRACE_ID);
    assertThat(capturedMdcTraceId.get()).isEqualTo(INBOUND_TRACE_ID);
    assertValidChildSpan(INBOUND_PARENT_SPAN_ID);

    var errorResult =
        exchangeGet(
            "/api/auth/callback/google?code=code&state=missing",
            "traceparent",
            INBOUND_TRACEPARENT);
    assertThat(errorResult.getStatus().value()).isEqualTo(401);
    assertOpenApiResponse(errorResult, "GET", "/api/auth/callback/google", 401);
    assertThat(errorResult.getResponseHeaders().getFirst("X-Trace-Id")).isEqualTo(INBOUND_TRACE_ID);
    assertZeroOtlpExportErrors();
  }

  @Test
  void asyncTaskExecutor_withContextPropagatingTaskDecorator_propagatesAndCleansUpMdc()
      throws Exception {
    var callerThread = Thread.currentThread().getName();
    var parentTraceId = new AtomicReference<@Nullable String>();
    var asyncResult = new AtomicReference<@Nullable AsyncMdcSnapshot>();

    Observation.createNotStarted("tayt.test.async.parent", observationRegistry)
        .observeChecked(() -> {
          parentTraceId.set(MDC.get("traceId"));
          var future =
              asyncTaskExecutor.submit(() ->
                  new AsyncMdcSnapshot(
                      Thread.currentThread().getName(), MDC.get("traceId"), MDC.get("spanId")));
          asyncResult.set(future.get(5, TimeUnit.SECONDS));
        });

    var snapshot = requireNonNull(asyncResult.get());
    assertValidGeneratedTraceId(parentTraceId.get());
    assertThat(snapshot.threadName()).isNotEqualTo(callerThread);
    assertThat(snapshot.traceId()).isEqualTo(parentTraceId.get());
    assertThat(snapshot.spanId()).isNotNull().matches(SPAN_ID_PATTERN).isNotEqualTo(ZERO_SPAN_ID);

    assertDecoratorCleansUpReusedThreadMdc();
    assertZeroOtlpExportErrors();
  }

  @Test
  void outboundOidcRestClients_underActiveTrace_doNotLeakTraceHeadersToExternalIdp()
      throws Exception {
    var parentTraceId = new AtomicReference<@Nullable String>();
    var signedJwt = oidcStub.signValidIdToken("obs-nonce");

    Observation.createNotStarted("tayt.test.oidc.outbound", observationRegistry)
        .observeChecked(() -> {
          parentTraceId.set(MDC.get("traceId"));
          assertThat(oidcDiscoveryClient.discover(oidcStub.issuerUri()))
              .isInstanceOf(OidcDiscoveryResult.Found.class);
          assertThat(
                  googleOidcClient.exchangeAuthorizationCode(
                      URI.create(oidcStub.issuerUri() + "/token"),
                      "obs-code",
                      "obs-verifier",
                      "http://localhost:8080/api/auth/callback/google"))
              .isInstanceOf(OidcTokenExchangeResult.Exchanged.class);
          var decoded =
              oidcIdTokenVerifier
                  .decoderFor(URI.create(oidcStub.issuerUri() + "/jwks"))
                  .decode(signedJwt);
          assertThat(OidcClaimsValidator.extractVerifiedIdentity(decoded))
              .isInstanceOf(IdTokenVerificationResult.Verified.class);
        });

    assertValidGeneratedTraceId(parentTraceId.get());
    for (var path : List.of("/.well-known/openid-configuration", "/token", "/jwks")) {
      assertThat(oidcStub.capturedTraceparent(path))
          .as("outbound traceparent must not leak to %s", path)
          .isNull();
      assertThat(oidcStub.capturedTracestate(path))
          .as("outbound tracestate must not leak to %s", path)
          .isNull();
    }
    assertZeroOtlpExportErrors();
  }

  @Test
  void inboundRequests_withUnsampledW3cTraceparent_stillSampledUnderTraceIdRatio() {
    var unsampled = "00-" + INBOUND_TRACE_ID + "-" + INBOUND_PARENT_SPAN_ID + "-00";
    var result = exchangeGet("/healthz", "traceparent", unsampled);

    assertThat(result.getStatus().value()).isEqualTo(200);
    assertOpenApiResponse(result, "GET", "/healthz", 200);
    assertThat(result.getResponseHeaders().getFirst("X-Trace-Id")).isEqualTo(INBOUND_TRACE_ID);
    assertThat(capturedMdcTraceId.get()).isEqualTo(INBOUND_TRACE_ID);
    assertValidChildSpan(INBOUND_PARENT_SPAN_ID);
  }

  @Test
  void inboundRequests_withB3Headers_doNotConsumeB3TraceId() {
    var b3Single =
        exchangeGet("/healthz", "b3", INBOUND_TRACE_ID + "-" + INBOUND_PARENT_SPAN_ID + "-1");
    assertThat(b3Single.getStatus().value()).isEqualTo(200);
    var singleTraceId = b3Single.getResponseHeaders().getFirst("X-Trace-Id");
    assertValidGeneratedTraceId(singleTraceId);
    assertThat(singleTraceId).isNotEqualTo(INBOUND_TRACE_ID);

    var b3Multi =
        exchangeGet(
            "/healthz",
            "X-B3-TraceId",
            INBOUND_TRACE_ID,
            "X-B3-SpanId",
            INBOUND_PARENT_SPAN_ID,
            "X-B3-Sampled",
            "1");
    assertThat(b3Multi.getStatus().value()).isEqualTo(200);
    var multiTraceId = b3Multi.getResponseHeaders().getFirst("X-Trace-Id");
    assertValidGeneratedTraceId(multiTraceId);
    assertThat(multiTraceId).isNotEqualTo(INBOUND_TRACE_ID);
  }

  @Test
  void inboundRequests_withAllZeroW3cTraceparent_replacesWithValidTraceId() {
    var allZero = "00-" + ZERO_TRACE_ID + "-" + INBOUND_PARENT_SPAN_ID + "-01";
    var result = exchangeGet("/healthz", "traceparent", allZero);

    assertThat(result.getStatus().value()).isEqualTo(200);
    assertOpenApiResponse(result, "GET", "/healthz", 200);
    assertValidGeneratedTraceId(result.getResponseHeaders().getFirst("X-Trace-Id"));
  }

  @Test
  void inboundRequests_whenSessionLookupThrows_returnsSanitized500WithCorrelatedErrorLog() {
    when(adminAuthRepository.findActiveSession(any(), any()))
        .thenThrow(new IllegalStateException("simulated db error"));

    var result =
        exchangeGet(
            "/api/auth/session",
            "Cookie",
            "tayt_session=probe-session-token",
            "traceparent",
            INBOUND_TRACEPARENT);

    assertThat(result.getStatus().value()).isEqualTo(500);
    assertOpenApiResponse(result, "GET", "/api/auth/session", 500);
    assertThat(result.getResponseHeaders().getFirst("X-Trace-Id")).isEqualTo(INBOUND_TRACE_ID);
    assertThat(responseBody(result)).doesNotContain("simulated db error");
    assertCorrelatedErrorLog(INBOUND_TRACE_ID);
  }

  @Test
  void inboundRequests_whenProviderIssuerMismatches_returns503WithCorrelatedErrorLog() {
    when(adminAuthRepository.resolveEnabledProviderForIssuer(
            eq("google"), eq(oidcStub.issuerUri().toString())))
        .thenReturn(
            new OauthProviderResolution.IssuerMismatch(
                "https://persisted.example", oidcStub.issuerUri().toString()));

    var result = exchangeGet("/api/auth/login/google", "traceparent", INBOUND_TRACEPARENT);

    assertThat(result.getStatus().value()).isEqualTo(503);
    assertOpenApiResponse(result, "GET", "/api/auth/login/google", 503);
    assertThat(result.getResponseHeaders().getFirst("X-Trace-Id")).isEqualTo(INBOUND_TRACE_ID);
    assertCorrelatedErrorLog(INBOUND_TRACE_ID);
  }

  private void assertDecoratorCleansUpReusedThreadMdc() throws Exception {
    try (var singleThread = Executors.newSingleThreadExecutor()) {
      var expectedTraceId = new AtomicReference<@Nullable String>();
      var propagatedTrace = new AtomicReference<@Nullable String>();
      var decoratedRef = new AtomicReference<@Nullable Runnable>();
      Observation.createNotStarted("tayt.test.async.reused", observationRegistry)
          .observe(() -> {
            expectedTraceId.set(MDC.get("traceId"));
            decoratedRef.set(taskDecorator.decorate(() -> propagatedTrace.set(MDC.get("traceId"))));
          });
      singleThread.submit(requireNonNull(decoratedRef.get())).get(5, TimeUnit.SECONDS);
      var afterCleanup = singleThread.submit(() -> MDC.get("traceId")).get(5, TimeUnit.SECONDS);
      assertValidGeneratedTraceId(expectedTraceId.get());
      assertThat(propagatedTrace.get()).isEqualTo(expectedTraceId.get());
      assertThat(afterCleanup).isNull();
    }
  }

  private EntityExchangeResult<byte[]> exchangeGet(String uri, String... headerPairs) {
    var spec = publicClient.get().uri(uri);
    for (int index = 0; index < headerPairs.length; index += 2) {
      spec.header(headerPairs[index], headerPairs[index + 1]);
    }
    return spec.exchange().expectBody().returnResult();
  }

  private void assertValidGeneratedTraceId(@Nullable String traceId) {
    assertThat(traceId).isNotNull().matches(TRACE_ID_PATTERN).isNotEqualTo(ZERO_TRACE_ID);
  }

  private void assertValidChildSpan(String parentSpanId) {
    assertThat(capturedMdcSpanId.get())
        .isNotNull()
        .matches(SPAN_ID_PATTERN)
        .isNotEqualTo(ZERO_SPAN_ID)
        .isNotEqualTo(parentSpanId);
  }

  private void stubHealthyDatabasesWithMdcCapture() {
    reset(userJdbcClient);
    when(userJdbcClient.sql("SELECT 1").query(Integer.class).optional())
        .thenAnswer(ignored -> {
          capturedMdcTraceId.set(MDC.get("traceId"));
          capturedMdcSpanId.set(MDC.get("spanId"));
          return Optional.of(1);
        });
    reset(adminJdbcClient);
    when(adminJdbcClient.sql("SELECT 1").query(Integer.class).optional())
        .thenReturn(Optional.of(1));
  }

  private void assertOpenApiResponse(
      EntityExchangeResult<byte[]> result, String method, String path, int status) {
    contractValidator.assertValidResponse(
        method,
        path,
        status,
        formatContentType(result.getResponseHeaders().getContentType()),
        responseBody(result),
        OpenApiContractValidator.headerMap(result.getResponseHeaders().headerSet()));
  }

  private void assertCorrelatedErrorLog(String expectedTraceId) {
    assertThat(rootLogAppender.list)
        .anySatisfy(event -> {
          assertThat(event.getLevel()).isEqualTo(Level.ERROR);
          assertThat(event.getMDCPropertyMap().get("traceId")).isEqualTo(expectedTraceId);
        });
  }

  private static String responseBody(EntityExchangeResult<byte[]> result) {
    var bytes = result.getResponseBodyContent();
    return bytes == null ? "" : new String(bytes, StandardCharsets.UTF_8);
  }

  private void assertZeroOtlpExportErrors() {
    assertThat(rootLogAppender.list)
        .allSatisfy(event -> {
          var message = event.getFormattedMessage();
          var throwable = event.getThrowableProxy();
          assertThat(message)
              .doesNotContain("ConnectException")
              .doesNotContain("localhost:4317")
              .doesNotContain("localhost:4318");
          if (throwable != null) {
            assertThat(throwable.getClassName()).doesNotContain("ConnectException");
          }
        });
  }

  private static Logger rootLogger() {
    return (Logger) LoggerFactory.getLogger(ROOT_LOGGER_NAME);
  }

  private static @Nullable String formatContentType(@Nullable MediaType mediaType) {
    return mediaType == null ? null : mediaType.toString();
  }

  private record AsyncMdcSnapshot(
      String threadName, @Nullable String traceId, @Nullable String spanId) {}
}
