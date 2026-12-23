package org.larpconnect.tayt.server;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLTransientConnectionException;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.larpconnect.tayt.api.health.HealthzController;
import org.larpconnect.tayt.database.health.DatabaseHealthIndicator;
import org.larpconnect.tayt.database.health.DatabaseProbe;
import org.larpconnect.tayt.server.health.DrainFileHealthIndicator;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import org.mockito.Answers;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.SpringApplicationRunListener;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.LivenessState;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.boot.health.registry.HealthContributorRegistry;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalManagementPort;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.LazyConnectionDataSourceProxy;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.client.RestTestClient;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "management.server.port=0")
@MockitoBean(types = JdbcClient.class, answers = Answers.RETURNS_DEEP_STUBS)
final class ServerApplicationTest {
  private static final String UNINITIALIZED_SENTINEL = "uninitialized-temp-dir";

  @TempDir private static Path tempDir = Path.of(UNINITIALIZED_SENTINEL);

  private final int serverPort;
  private final int managementPort;
  private final ApplicationEventPublisher eventPublisher;
  private final Environment environment;
  private final JdbcClient jdbcClient;
  private final DataSource dataSource;
  private final RestTestClient publicClient;
  private final RestTestClient managementClient;
  private final OpenApiContractValidator contractValidator =
      OpenApiContractValidator.fromDefaultClasspath();

  @Autowired
  ServerApplicationTest(
      @LocalServerPort int serverPort,
      @LocalManagementPort int managementPort,
      ApplicationEventPublisher eventPublisher,
      Environment environment,
      JdbcClient jdbcClient,
      DataSource dataSource) {
    this.serverPort = serverPort;
    this.managementPort = managementPort;
    this.eventPublisher = eventPublisher;
    this.environment = environment;
    this.jdbcClient = jdbcClient;
    this.dataSource = dataSource;
    this.publicClient =
        RestTestClient.bindToServer().baseUrl("http://localhost:" + serverPort).build();
    this.managementClient =
        RestTestClient.bindToServer().baseUrl("http://localhost:" + managementPort).build();
  }

  @DynamicPropertySource
  static void registerDrainFileProperty(DynamicPropertyRegistry registry) {
    if (!Files.isDirectory(tempDir) || tempDir.toString().contains(UNINITIALIZED_SENTINEL)) {
      throw new IllegalStateException("JUnit @TempDir was not initialized before Spring context");
    }
    registry.add("tayt.health.drain-file", () -> drainFile().toString());
  }

  @BeforeEach
  void resetStateBeforeTest() throws IOException {
    restoreHealthyState();
  }

  @AfterEach
  void resetStateAfterTest() throws IOException {
    restoreHealthyState();
  }

  @Test
  void environment_defaultConfiguration_usesSeparatePortsAndVirtualThreads() {
    assertThat(serverPort).isPositive();
    assertThat(managementPort).isPositive().isNotEqualTo(serverPort);
    assertThat(dataSource).isInstanceOf(LazyConnectionDataSourceProxy.class);
    assertThat(environment.getProperty("spring.threads.virtual.enabled", Boolean.class)).isTrue();
    assertThat(environment.getProperty("spring.application.name")).isEqualTo("tayt-server");
    assertThat(environment.getProperty("spring.datasource.connection-fetch")).isEqualTo("lazy");
    assertThat(environment.getProperty("spring.datasource.hikari.initialization-fail-timeout"))
        .isEqualTo("-1");
    assertThat(environment.getProperty("spring.jdbc.template.query-timeout")).isEqualTo("2s");
    assertThat(environment.getProperty("management.health.db.enabled")).isEqualTo("false");
  }

  @Test
  void healthz_healthyServer_returnsHttp200UpConformingToOpenApi() {
    var result = publicClient.get().uri("/healthz").exchange().expectBody().returnResult();
    var body = new String(result.getResponseBodyContent(), StandardCharsets.UTF_8);

    assertThat(result.getStatus().value()).isEqualTo(200);
    assertThat(body).isEqualTo("{\"status\":\"UP\"}");
    contractValidator.assertValidResponse(
        "GET",
        "/healthz",
        200,
        formatContentType(result.getResponseHeaders().getContentType()),
        body);
  }

  @Test
  void healthz_drainFileCreated_returnsHttp500DownAndFailsReadiness() throws IOException {
    Files.createFile(drainFile());

    var result = publicClient.get().uri("/healthz").exchange().expectBody().returnResult();
    var body = new String(result.getResponseBodyContent(), StandardCharsets.UTF_8);

    assertThat(result.getStatus().value()).isEqualTo(500);
    assertThat(body)
        .isEqualTo("{\"status\":\"DOWN\"}")
        .doesNotContain("drain")
        .doesNotContain("drainFile")
        .doesNotContain(drainFile().toString());
    contractValidator.assertValidResponse(
        "GET",
        "/healthz",
        500,
        formatContentType(result.getResponseHeaders().getContentType()),
        body);
    assertThat(managementStatus("/actuator/health/liveness")).isEqualTo(200);
    assertThat(managementStatus("/actuator/health/readiness")).isEqualTo(503);
  }

  @Test
  void healthz_drainFileDeleted_recoversToHttp200UpAndRestoresReadiness() throws IOException {
    Files.createFile(drainFile());
    Files.delete(drainFile());

    var result = publicClient.get().uri("/healthz").exchange().expectBody().returnResult();
    var body = new String(result.getResponseBodyContent(), StandardCharsets.UTF_8);

    assertThat(result.getStatus().value()).isEqualTo(200);
    assertThat(body).isEqualTo("{\"status\":\"UP\"}");
    contractValidator.assertValidResponse(
        "GET",
        "/healthz",
        200,
        formatContentType(result.getResponseHeaders().getContentType()),
        body);
    assertThat(managementStatus("/actuator/health/readiness")).isEqualTo(200);
  }

  @Test
  void healthz_readinessRefusingTraffic_returnsHttp500DownWhileLivenessStaysUp() {
    AvailabilityChangeEvent.publish(eventPublisher, this, ReadinessState.REFUSING_TRAFFIC);

    var result = publicClient.get().uri("/healthz").exchange().expectBody().returnResult();
    var body = new String(result.getResponseBodyContent(), StandardCharsets.UTF_8);

    assertThat(result.getStatus().value()).isEqualTo(500);
    assertThat(body).isEqualTo("{\"status\":\"DOWN\"}");
    contractValidator.assertValidResponse(
        "GET",
        "/healthz",
        500,
        formatContentType(result.getResponseHeaders().getContentType()),
        body);
    assertThat(managementStatus("/actuator/health/readiness")).isEqualTo(503);
    assertThat(managementStatus("/actuator/health/liveness")).isEqualTo(200);
  }

  @Test
  void healthz_readinessAcceptingTrafficAfterRefusal_recoversToHttp200Up() {
    AvailabilityChangeEvent.publish(eventPublisher, this, ReadinessState.REFUSING_TRAFFIC);
    AvailabilityChangeEvent.publish(eventPublisher, this, ReadinessState.ACCEPTING_TRAFFIC);

    var result = publicClient.get().uri("/healthz").exchange().expectBody().returnResult();
    var body = new String(result.getResponseBodyContent(), StandardCharsets.UTF_8);

    assertThat(result.getStatus().value()).isEqualTo(200);
    assertThat(body).isEqualTo("{\"status\":\"UP\"}");
    contractValidator.assertValidResponse(
        "GET",
        "/healthz",
        200,
        formatContentType(result.getResponseHeaders().getContentType()),
        body);
    assertThat(managementStatus("/actuator/health/readiness")).isEqualTo(200);
  }

  @Test
  void healthz_livenessBroken_returnsHttp500DownAndFailsLiveness() {
    AvailabilityChangeEvent.publish(eventPublisher, this, LivenessState.BROKEN);

    var result = publicClient.get().uri("/healthz").exchange().expectBody().returnResult();
    var body = new String(result.getResponseBodyContent(), StandardCharsets.UTF_8);

    assertThat(result.getStatus().value()).isEqualTo(500);
    assertThat(body).isEqualTo("{\"status\":\"DOWN\"}");
    contractValidator.assertValidResponse(
        "GET",
        "/healthz",
        500,
        formatContentType(result.getResponseHeaders().getContentType()),
        body);
    assertThat(managementStatus("/actuator/health/liveness")).isEqualTo(503);
  }

  @Test
  void healthz_livenessRestored_recoversToHttp200Up() {
    AvailabilityChangeEvent.publish(eventPublisher, this, LivenessState.BROKEN);
    AvailabilityChangeEvent.publish(eventPublisher, this, LivenessState.CORRECT);

    var result = publicClient.get().uri("/healthz").exchange().expectBody().returnResult();
    var body = new String(result.getResponseBodyContent(), StandardCharsets.UTF_8);

    assertThat(result.getStatus().value()).isEqualTo(200);
    assertThat(body).isEqualTo("{\"status\":\"UP\"}");
    contractValidator.assertValidResponse(
        "GET",
        "/healthz",
        200,
        formatContentType(result.getResponseHeaders().getContentType()),
        body);
    assertThat(managementStatus("/actuator/health/liveness")).isEqualTo(200);
  }

  @Test
  void actuator_managementPortOnly_exposesOnlyHealthProbes() {
    assertThat(managementStatus("/actuator/health/liveness")).isEqualTo(200);
    assertThat(managementStatus("/actuator/health/readiness")).isEqualTo(200);
    assertThat(managementStatus("/actuator/info")).isEqualTo(404);
    assertThat(managementStatus("/actuator/env")).isEqualTo(404);
  }

  @Test
  void actuator_publicPort_doesNotExposeActuatorEndpoints() {
    assertThat(publicStatus("/actuator/health")).isEqualTo(404);
    assertThat(publicStatus("/actuator/health/liveness")).isEqualTo(404);
    assertThat(publicStatus("/actuator/health/readiness")).isEqualTo(404);
  }

  @Test
  void healthz_databaseUnavailable_returnsHttp500DownAndFailsReadinessWhileLivenessStaysUp() {
    stubDatabaseUnavailable();

    var result = publicClient.get().uri("/healthz").exchange().expectBody().returnResult();
    var body = new String(result.getResponseBodyContent(), StandardCharsets.UTF_8);

    assertThat(result.getStatus().value()).isEqualTo(500);
    assertThat(body)
        .isEqualTo("{\"status\":\"DOWN\"}")
        .doesNotContain("sql")
        .doesNotContain("SQL")
        .doesNotContain("database")
        .doesNotContain("postgres")
        .doesNotContain("08001")
        .doesNotContain("unreachable");
    contractValidator.assertValidResponse(
        "GET",
        "/healthz",
        500,
        formatContentType(result.getResponseHeaders().getContentType()),
        body);
    assertThat(managementStatus("/actuator/health/readiness")).isEqualTo(503);
    assertThat(managementStatus("/actuator/health/liveness")).isEqualTo(200);
  }

  @Test
  void healthz_databaseRestored_recoversToHttp200UpAndRestoresReadiness() {
    stubDatabaseUnavailable();
    assertThat(publicStatus("/healthz")).isEqualTo(500);
    assertThat(managementStatus("/actuator/health/readiness")).isEqualTo(503);

    stubDatabaseAvailable();

    var result = publicClient.get().uri("/healthz").exchange().expectBody().returnResult();
    var body = new String(result.getResponseBodyContent(), StandardCharsets.UTF_8);

    assertThat(result.getStatus().value()).isEqualTo(200);
    assertThat(body).isEqualTo("{\"status\":\"UP\"}");
    contractValidator.assertValidResponse(
        "GET",
        "/healthz",
        200,
        formatContentType(result.getResponseHeaders().getContentType()),
        body);
    assertThat(managementStatus("/actuator/health/readiness")).isEqualTo(200);
  }

  @Test
  void main_nonWebMode_startsActiveContextWithRequiredBeans(@TempDir Path mainTempDir) {
    var capturedContext = new AtomicReference<@Nullable ConfigurableApplicationContext>();
    var runListener = new CapturingRunListener(capturedContext);
    try {
      SpringApplication.withHook(
          application -> runListener,
          () ->
              ServerApplication.main(
                  new String[] {
                    "--spring.main.web-application-type=none",
                    "--spring.main.register-shutdown-hook=false",
                    "--spring.main.banner-mode=off",
                    "--tayt.health.drain-file=" + mainTempDir.resolve("main-drain")
                  }));
      var context = requireNonNull(capturedContext.get());
      assertThat(context.isActive()).isTrue();
      assertThat(context.getBean(HealthzController.class)).isNotNull();
      assertThat(context.getBean(DrainFileHealthIndicator.class)).isNotNull();
      assertThat(context.getBean(DatabaseProbe.class)).isNotNull();
      assertThat(context.getBean(DatabaseHealthIndicator.class)).isNotNull();
      assertThat(context.getBean(DataSource.class))
          .isInstanceOf(LazyConnectionDataSourceProxy.class);
      var registry = context.getBean(HealthContributorRegistry.class);
      assertThat(registry.getContributor("database")).isNotNull();
      assertThat(registry.getContributor("db")).isNull();
    } finally {
      var context = capturedContext.get();
      if (context != null) {
        context.close();
      }
    }
  }

  private int publicStatus(String uri) {
    return publicClient.get().uri(uri).exchange().expectBody().returnResult().getStatus().value();
  }

  private int managementStatus(String uri) {
    return managementClient
        .get()
        .uri(uri)
        .exchange()
        .expectBody()
        .returnResult()
        .getStatus()
        .value();
  }

  private @Nullable String formatContentType(@Nullable MediaType mediaType) {
    return mediaType == null ? null : mediaType.toString();
  }

  private void restoreHealthyState() throws IOException {
    stubDatabaseAvailable();
    Files.deleteIfExists(drainFile());
    AvailabilityChangeEvent.publish(eventPublisher, this, LivenessState.CORRECT);
    AvailabilityChangeEvent.publish(eventPublisher, this, ReadinessState.ACCEPTING_TRAFFIC);
  }

  private void stubDatabaseAvailable() {
    reset(jdbcClient);
    when(jdbcClient.sql("SELECT 1").query(Integer.class).optional()).thenReturn(Optional.of(1));
  }

  private void stubDatabaseUnavailable() {
    reset(jdbcClient);
    when(jdbcClient.sql("SELECT 1").query(Integer.class).optional())
        .thenThrow(
            new DataAccessResourceFailureException(
                "Database unreachable",
                new SQLTransientConnectionException("Database unreachable", "08001")));
  }

  private static Path drainFile() {
    return tempDir.resolve("tayt-drain");
  }

  private static final class CapturingRunListener implements SpringApplicationRunListener {
    private final AtomicReference<@Nullable ConfigurableApplicationContext> capturedContext;

    private CapturingRunListener(
        AtomicReference<@Nullable ConfigurableApplicationContext> capturedContext) {
      this.capturedContext = capturedContext;
    }

    @Override
    public void contextPrepared(ConfigurableApplicationContext context) {
      capturedContext.set(context);
    }
  }
}
