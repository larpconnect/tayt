package org.larpconnect.tayt.server;

import static com.google.common.base.Preconditions.checkState;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import com.zaxxer.hikari.HikariDataSource;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLTransientConnectionException;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import javax.sql.DataSource;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.larpconnect.tayt.api.auth.AuthController;
import org.larpconnect.tayt.api.auth.AuthSessionService;
import org.larpconnect.tayt.api.health.HealthzController;
import org.larpconnect.tayt.api.profile.ProfileController;
import org.larpconnect.tayt.api.profile.ProfileService;
import org.larpconnect.tayt.api.profile.PronounPresetController;
import org.larpconnect.tayt.api.profile.PronounPresetService;
import org.larpconnect.tayt.common.crypto.OpaqueTokenGenerator;
import org.larpconnect.tayt.database.AdminDatabase;
import org.larpconnect.tayt.database.health.DatabaseHealthIndicator;
import org.larpconnect.tayt.database.health.DatabaseProbe;
import org.larpconnect.tayt.database.user.PronounPresetRepository;
import org.larpconnect.tayt.server.auth.AuthExpiredRecordCleanupJob;
import org.larpconnect.tayt.server.auth.GoogleOidcClient;
import org.larpconnect.tayt.server.auth.GoogleOidcSettings;
import org.larpconnect.tayt.server.auth.OidcDiscoveryClient;
import org.larpconnect.tayt.server.auth.OidcIdTokenVerifier;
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
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.LazyConnectionDataSourceProxy;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"management.server.port=0", "tayt.database.health-probe.cache-ttl=0s"})
@MockitoBean(
    name = "userJdbcClient",
    types = JdbcClient.class,
    answers = Answers.RETURNS_DEEP_STUBS)
@MockitoBean(
    name = "adminJdbcClient",
    types = JdbcClient.class,
    answers = Answers.RETURNS_DEEP_STUBS)
final class ServerApplicationTest {
  private static final String UNINITIALIZED_SENTINEL = "uninitialized-temp-dir";

  @TempDir private static Path tempDir = Path.of(UNINITIALIZED_SENTINEL);

  private final int serverPort;
  private final int managementPort;
  private final ApplicationEventPublisher eventPublisher;
  private final Environment environment;
  private final JdbcClient userJdbcClient;
  private final JdbcClient adminJdbcClient;
  private final DataSource userDataSource;
  private final DataSource adminDataSource;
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
      JdbcClient userJdbcClient,
      @AdminDatabase JdbcClient adminJdbcClient,
      DataSource userDataSource,
      @AdminDatabase DataSource adminDataSource) {
    this.serverPort = serverPort;
    this.managementPort = managementPort;
    this.eventPublisher = eventPublisher;
    this.environment = environment;
    this.userJdbcClient = userJdbcClient;
    this.adminJdbcClient = adminJdbcClient;
    this.userDataSource = userDataSource;
    this.adminDataSource = adminDataSource;
    this.publicClient =
        RestTestClient.bindToServer().baseUrl("http://localhost:" + serverPort).build();
    this.managementClient =
        RestTestClient.bindToServer().baseUrl("http://localhost:" + managementPort).build();
  }

  @DynamicPropertySource
  static void registerDrainFileProperty(DynamicPropertyRegistry registry) {
    checkState(
        Files.isDirectory(tempDir) && !tempDir.toString().contains(UNINITIALIZED_SENTINEL),
        "JUnit @TempDir was not initialized before Spring context");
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
  void environment_defaultConfiguration_usesSeparatePortsVirtualThreadsAndDualPools() {
    assertThat(serverPort).isPositive();
    assertThat(managementPort).isPositive().isNotEqualTo(serverPort);
    assertThat(userDataSource).isInstanceOf(LazyConnectionDataSourceProxy.class);
    assertThat(adminDataSource)
        .isInstanceOf(LazyConnectionDataSourceProxy.class)
        .isNotSameAs(userDataSource);
    assertThat(adminJdbcClient).isNotSameAs(userJdbcClient);
    assertThat(environment.getProperty("spring.threads.virtual.enabled", Boolean.class)).isTrue();
    var expected =
        Map.ofEntries(
            Map.entry("spring.application.name", "tayt-server"),
            Map.entry("tayt.database.url", "jdbc:postgresql://localhost:5432/tayt"),
            Map.entry("tayt.database.user.username", "tayt_user"),
            Map.entry("tayt.database.admin.username", "tayt_admin"),
            Map.entry("tayt.database.hikari.initialization-fail-timeout-ms", "-1"),
            Map.entry("tayt.database.hikari.connection-timeout", "2s"),
            Map.entry("tayt.database.hikari.validation-timeout", "1s"),
            Map.entry("tayt.database.query-timeout", "2s"),
            Map.entry("tayt.database.user.max-pool-size", "10"),
            Map.entry("tayt.database.admin.max-pool-size", "6"),
            Map.entry("management.health.db.enabled", "false"),
            Map.entry("tayt.public-base-url", "http://localhost:8080"),
            Map.entry("tayt.auth.google.client-id", ""),
            Map.entry("tayt.auth.google.client-secret", ""),
            Map.entry("tayt.auth.google.issuer-uri", "https://accounts.google.com"),
            Map.entry("server.error.include-stacktrace", "never"),
            Map.entry("server.error.include-message", "never"),
            Map.entry("server.error.include-exception", "false"),
            Map.entry("server.error.whitelabel.enabled", "false"),
            Map.entry("tayt.auth.login.max-concurrency", "3"),
            Map.entry("tayt.auth.admin.max-concurrency", "5"),
            Map.entry("tayt.auth.cleanup.interval", "PT5M"),
            Map.entry("tayt.auth.cleanup.initial-delay", "PT1M"),
            Map.entry("tayt.studios.registration.mode", "ADMIN_ONLY"),
            Map.entry("tayt.studios.registration.max-owned-studios-per-user", "3"),
            Map.entry("tayt.studios.registration.max-open-requests-per-user", "1"),
            Map.entry("tayt.studios.max-concurrency", "3"),
            Map.entry("tayt.studios.create.max-concurrency", "1"),
            Map.entry("tayt.studios.invites.max-concurrency", "1"),
            Map.entry("tayt.studios.invites.inspect.max-concurrency", "1"),
            Map.entry("tayt.studios.requests.max-concurrency", "1"));
    expected.forEach((key, value) -> assertThat(environment.getProperty(key)).isEqualTo(value));
  }

  @Test
  void healthz_healthyServer_returnsHttp200UpConformingToOpenApi() {
    assertHealthzUp();
    assertThat(managementStatus("/actuator/health/readiness")).isEqualTo(200);
    publicClient.post().uri("/healthz").exchange().expectStatus().isEqualTo(405);
  }

  @Test
  void healthz_drainFileCreated_returnsHttp500DownAndFailsReadiness() throws IOException {
    Files.createFile(drainFile());
    var body = assertHealthzDown();
    assertThat(body).doesNotContain("drain", "drainFile", drainFile().toString());
    assertThat(managementStatus("/actuator/health/liveness")).isEqualTo(200);
    assertThat(managementStatus("/actuator/health/readiness")).isEqualTo(503);
  }

  @Test
  void healthz_drainFileDeleted_recoversToHttp200UpAndRestoresReadiness() throws IOException {
    Files.createFile(drainFile());
    Files.delete(drainFile());
    assertHealthzUp();
    assertThat(managementStatus("/actuator/health/readiness")).isEqualTo(200);
  }

  @Test
  void healthz_readinessRefusingTraffic_returnsHttp500DownWhileLivenessStaysUp() {
    AvailabilityChangeEvent.publish(eventPublisher, this, ReadinessState.REFUSING_TRAFFIC);
    assertHealthzDown();
    assertThat(managementStatus("/actuator/health/readiness")).isEqualTo(503);
    assertThat(managementStatus("/actuator/health/liveness")).isEqualTo(200);
  }

  @Test
  void healthz_readinessAcceptingTrafficAfterRefusal_recoversToHttp200Up() {
    AvailabilityChangeEvent.publish(eventPublisher, this, ReadinessState.REFUSING_TRAFFIC);
    AvailabilityChangeEvent.publish(eventPublisher, this, ReadinessState.ACCEPTING_TRAFFIC);
    assertHealthzUp();
    assertThat(managementStatus("/actuator/health/readiness")).isEqualTo(200);
  }

  @Test
  void healthz_livenessBroken_returnsHttp500DownAndFailsLiveness() {
    AvailabilityChangeEvent.publish(eventPublisher, this, LivenessState.BROKEN);
    assertHealthzDown();
    assertThat(managementStatus("/actuator/health/liveness")).isEqualTo(503);
  }

  @Test
  void healthz_livenessRestored_recoversToHttp200Up() {
    AvailabilityChangeEvent.publish(eventPublisher, this, LivenessState.BROKEN);
    AvailabilityChangeEvent.publish(eventPublisher, this, LivenessState.CORRECT);
    assertHealthzUp();
    assertThat(managementStatus("/actuator/health/liveness")).isEqualTo(200);
  }

  @Test
  void actuator_managementPortOnly_exposesOnlyHealthProbes() {
    assertThat(managementStatus("/actuator/health/liveness")).isEqualTo(200);
    assertThat(managementStatus("/actuator/health/readiness")).isEqualTo(200);
    assertThat(managementStatus("/actuator/info")).isIn(401, 403, 404);
    assertThat(managementStatus("/actuator/env")).isIn(401, 403, 404);
  }

  @Test
  void actuator_publicPort_doesNotExposeActuatorEndpoints() {
    assertThat(publicStatus("/actuator/health")).isIn(401, 403, 404);
    assertThat(publicStatus("/actuator/health/liveness")).isIn(401, 403, 404);
    assertThat(publicStatus("/actuator/health/readiness")).isIn(401, 403, 404);
  }

  @Test
  void healthz_databaseOutagesAndRecovery_updateReadinessWhileKeepingLivenessUp() {
    stubDatabaseUnavailable(userJdbcClient);
    assertDatabaseOutageResponse();

    stubDatabaseAvailable(userJdbcClient);
    stubDatabaseUnavailable(adminJdbcClient);
    assertDatabaseOutageResponse();

    stubDatabaseUnavailable(userJdbcClient);
    stubDatabaseUnavailable(adminJdbcClient);
    assertDatabaseOutageResponse();

    stubDatabaseAvailable(userJdbcClient);
    assertDatabaseOutageResponse();

    stubDatabaseAvailable(adminJdbcClient);
    assertHealthzUp();
    assertThat(managementStatus("/actuator/health/readiness")).isEqualTo(200);
  }

  @Test
  void main_nonWebMode_startsActiveContextWithRequiredDualPoolBeans(@TempDir Path mainTempDir) {
    var capturedContext = new AtomicReference<@Nullable ConfigurableApplicationContext>();
    var runListener = new CapturingRunListener(capturedContext);
    HikariDataSource primaryHikari;
    HikariDataSource secondaryHikari;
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
      assertRequiredNonWebBeans(context);
      var primaryDataSource = context.getBean(DataSource.class);
      var secondaryDataSource = context.getBean("adminDataSource", DataSource.class);
      assertThat(secondaryDataSource).isNotSameAs(primaryDataSource);
      primaryHikari = unwrapHikariDataSource(primaryDataSource);
      secondaryHikari = unwrapHikariDataSource(secondaryDataSource);
      assertThat(primaryHikari.isClosed()).isFalse();
      assertThat(secondaryHikari.isClosed()).isFalse();
    } finally {
      var context = capturedContext.get();
      if (context != null) {
        context.close();
      }
    }

    assertThat(primaryHikari.isClosed()).isTrue();
    assertThat(secondaryHikari.isClosed()).isTrue();
  }

  @Test
  void authEndpoints_withoutGoogleCredentials_bootCleanlyAndFailClosedOnLoginAndCallback() {
    var sessionRes =
        publicClient.get().uri("/api/auth/session").exchange().expectBody().returnResult();
    assertThat(sessionRes.getStatus().value()).isEqualTo(200);
    assertThat(assertOpenApiResponse(sessionRes, "GET", "/api/auth/session", 200))
        .isEqualTo("{\"authenticated\":false,\"googleLoginEnabled\":false}");
    var xsrfCookie =
        requireNonNull(sessionRes.getResponseHeaders().get(HttpHeaders.SET_COOKIE)).stream()
            .filter(cookie -> cookie.startsWith("XSRF-TOKEN="))
            .findFirst()
            .orElseThrow();
    assertThat(xsrfCookie).contains("Path=/", "SameSite=Lax").doesNotContain("HttpOnly");

    var loginRes =
        publicClient.get().uri("/api/auth/login/google").exchange().expectBody().returnResult();
    assertThat(loginRes.getStatus().value()).isEqualTo(503);
    assertOpenApiResponse(loginRes, "GET", "/api/auth/login/google", 503);

    var callbackRes =
        publicClient.get().uri("/api/auth/callback/google").exchange().expectBody().returnResult();
    assertThat(callbackRes.getStatus().value()).isEqualTo(503);
    assertOpenApiResponse(callbackRes, "GET", "/api/auth/callback/google", 503);

    var missingCsrfLogoutRes =
        publicClient.post().uri("/api/auth/logout").exchange().expectBody().returnResult();
    assertThat(missingCsrfLogoutRes.getStatus().value()).isEqualTo(403);
    assertOpenApiResponse(missingCsrfLogoutRes, "POST", "/api/auth/logout", 403);

    var xsrfPair = xsrfCookie.split(";", 2)[0];
    var xsrfToken = xsrfPair.substring("XSRF-TOKEN=".length());
    var logoutRes =
        publicClient
            .post()
            .uri("/api/auth/logout")
            .header(HttpHeaders.COOKIE, xsrfPair)
            .header("X-XSRF-TOKEN", xsrfToken)
            .exchange()
            .expectBody()
            .returnResult();
    assertThat(logoutRes.getStatus().value()).isEqualTo(204);
    assertOpenApiResponse(logoutRes, "POST", "/api/auth/logout", 204);
  }

  private static void assertRequiredNonWebBeans(ConfigurableApplicationContext context) {
    assertThat(context.isActive()).isTrue();
    for (var beanType :
        List.of(
            HealthzController.class,
            AuthController.class,
            AuthSessionService.class,
            ProfileController.class,
            ProfileService.class,
            PronounPresetController.class,
            PronounPresetService.class,
            PronounPresetRepository.class,
            Clock.class,
            OpaqueTokenGenerator.class,
            GoogleOidcSettings.class,
            OidcDiscoveryClient.class,
            GoogleOidcClient.class,
            OidcIdTokenVerifier.class,
            AuthExpiredRecordCleanupJob.class,
            DrainFileHealthIndicator.class,
            DatabaseProbe.class,
            DatabaseHealthIndicator.class)) {
      assertThat(context.getBean(beanType)).isNotNull();
    }
    assertThat(context.getBeansOfType(HikariDataSource.class)).isEmpty();
    assertThat(context.getBeansOfType(DataSource.class))
        .containsOnlyKeys("userDataSource", "adminDataSource");
    var registry = context.getBean(HealthContributorRegistry.class);
    assertThat(registry.getContributor("database")).isNotNull();
    assertThat(registry.getContributor("db")).isNull();
  }

  private static HikariDataSource unwrapHikariDataSource(DataSource dataSource) {
    assertThat(dataSource).isInstanceOf(LazyConnectionDataSourceProxy.class);
    return (HikariDataSource)
        requireNonNull(((LazyConnectionDataSourceProxy) dataSource).getTargetDataSource());
  }

  private void assertDatabaseOutageResponse() {
    var body = assertHealthzDown();
    assertThat(body)
        .doesNotContain("sql", "SQL", "database", "postgres", "08001", "unreachable")
        .doesNotContain("tayt_user", "tayt_admin");
    assertThat(managementStatus("/actuator/health/readiness")).isEqualTo(503);
    assertThat(managementStatus("/actuator/health/liveness")).isEqualTo(200);
  }

  private void assertHealthzUp() {
    var result = publicClient.get().uri("/healthz").exchange().expectBody().returnResult();
    assertThat(result.getStatus().value()).isEqualTo(200);
    assertThat(assertOpenApiResponse(result, "GET", "/healthz", 200))
        .isEqualTo("{\"status\":\"UP\"}");
  }

  private String assertHealthzDown() {
    var result = publicClient.get().uri("/healthz").exchange().expectBody().returnResult();
    assertThat(result.getStatus().value()).isEqualTo(500);
    var body = assertOpenApiResponse(result, "GET", "/healthz", 500);
    assertThat(body).isEqualTo("{\"status\":\"DOWN\"}");
    return body;
  }

  private String assertOpenApiResponse(
      EntityExchangeResult<byte[]> result, String method, String path, int status) {
    var body = new String(result.getResponseBodyContent(), StandardCharsets.UTF_8);
    contractValidator.assertValidResponse(
        method,
        path,
        status,
        formatContentType(result.getResponseHeaders().getContentType()),
        body,
        OpenApiContractValidator.headerMap(result.getResponseHeaders().headerSet()));
    return body;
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
    stubDatabaseAvailable(userJdbcClient);
    stubDatabaseAvailable(adminJdbcClient);
    Files.deleteIfExists(drainFile());
    AvailabilityChangeEvent.publish(eventPublisher, this, LivenessState.CORRECT);
    AvailabilityChangeEvent.publish(eventPublisher, this, ReadinessState.ACCEPTING_TRAFFIC);
  }

  private void stubDatabaseAvailable(JdbcClient jdbcClient) {
    reset(jdbcClient);
    when(jdbcClient.sql("SELECT 1").query(Integer.class).optional()).thenReturn(Optional.of(1));
  }

  private void stubDatabaseUnavailable(JdbcClient jdbcClient) {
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
