package org.larpconnect.tayt.api.web;

import static com.google.common.collect.ImmutableList.toImmutableList;
import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.api.ApiModuleConfiguration;
import org.larpconnect.tayt.api.auth.AuthService;
import org.larpconnect.tayt.api.auth.CallbackResult;
import org.larpconnect.tayt.api.auth.LoginStartResult;
import org.larpconnect.tayt.api.auth.SessionLookupResult;
import org.larpconnect.tayt.api.profile.ProfileService;
import org.larpconnect.tayt.api.profile.PronounPresetService;
import org.larpconnect.tayt.api.profile.TestProfileStubs;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.availability.ApplicationAvailabilityBean;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthContributors;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.registry.DefaultHealthContributorRegistry;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.resilience.InvocationRejectedException;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

@WebMvcTest
@AutoConfigureRestTestClient
@ContextConfiguration(classes = ApiTraceIdWebMvcTest.SliceConfiguration.class)
final class ApiTraceIdWebMvcTest {
  private static final String VALID_TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

  private final RestTestClient restTestClient;
  private final DefaultHealthContributorRegistry healthContributorRegistry;
  private final ApplicationEventPublisher eventPublisher;
  private final ConfigurableAuthService authService;
  private final OpenApiContractValidator contractValidator =
      OpenApiContractValidator.fromDefaultClasspath();

  @Autowired
  ApiTraceIdWebMvcTest(
      RestTestClient restTestClient,
      DefaultHealthContributorRegistry healthContributorRegistry,
      ApplicationEventPublisher eventPublisher,
      ConfigurableAuthService authService) {
    this.restTestClient = restTestClient;
    this.healthContributorRegistry = healthContributorRegistry;
    this.eventPublisher = eventPublisher;
    this.authService = authService;
  }

  @BeforeEach
  void resetSliceState() {
    MDC.clear();
    authService.reset();
    var registeredNames =
        healthContributorRegistry.stream()
            .map(HealthContributors.Entry::name)
            .collect(toImmutableList());
    for (var name : registeredNames) {
      healthContributorRegistry.unregisterContributor(name);
    }
    healthContributorRegistry.registerContributor(
        "ping", (HealthIndicator) () -> Health.up().build());
    AvailabilityChangeEvent.publish(eventPublisher, this, ReadinessState.ACCEPTING_TRAFFIC);
  }

  @AfterEach
  void clearMdc() {
    MDC.clear();
  }

  @Test
  void healthz_populatedMdcTraceId_emitsValidOpenApiTraceHeaderOn200And500() {
    MDC.put(ApiTraceIdFilter.MDC_TRACE_ID_KEY, VALID_TRACE_ID);

    var okResult = restTestClient.get().uri("/healthz").exchange().expectBody().returnResult();
    assertOpenApiResponseWithTraceId("GET", "/healthz", 200, okResult, VALID_TRACE_ID);

    AvailabilityChangeEvent.publish(eventPublisher, this, ReadinessState.REFUSING_TRAFFIC);
    var downResult = restTestClient.get().uri("/healthz").exchange().expectBody().returnResult();
    assertOpenApiResponseWithTraceId("GET", "/healthz", 500, downResult, VALID_TRACE_ID);
  }

  @Test
  void healthz_absentMdcTraceId_omitsTraceHeaderAndPassesOpenApi() {
    var result = restTestClient.get().uri("/healthz").exchange().expectBody().returnResult();

    assertOpenApiResponseWithoutTraceId("GET", "/healthz", 200, result);
  }

  @Test
  void authEndpoints_populatedMdcTraceId_emitValidOpenApiTraceHeaderAcrossAllRoutes() {
    MDC.put(ApiTraceIdFilter.MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    authService.sessionResult = new SessionLookupResult.Unauthenticated(true, false);
    authService.loginResult =
        new LoginStartResult.Redirect(
            URI.create("https://accounts.google.com/o/oauth2/v2/auth"),
            "binding-1",
            Duration.ofMinutes(10));
    authService.callbackResult =
        new CallbackResult.Authenticated("fresh-token", Duration.ofHours(24));

    var sessionResult =
        restTestClient.get().uri("/api/auth/session").exchange().expectBody().returnResult();
    assertOpenApiResponseWithTraceId(
        "GET", "/api/auth/session", 200, sessionResult, VALID_TRACE_ID);

    var loginResult =
        restTestClient.get().uri("/api/auth/login/google").exchange().expectBody().returnResult();
    assertOpenApiResponseWithTraceId(
        "GET", "/api/auth/login/google", 302, loginResult, VALID_TRACE_ID);

    var callbackResult =
        restTestClient
            .get()
            .uri("/api/auth/callback/google?code=c&state=s")
            .header(HttpHeaders.COOKIE, "tayt_oauth_state=binding-1")
            .exchange()
            .expectBody()
            .returnResult();
    assertOpenApiResponseWithTraceId(
        "GET", "/api/auth/callback/google", 302, callbackResult, VALID_TRACE_ID);

    var logoutResult =
        restTestClient
            .post()
            .uri("/api/auth/logout")
            .header(HttpHeaders.ORIGIN, "http://localhost:8080")
            .header("Sec-Fetch-Site", "same-origin")
            .exchange()
            .expectBody()
            .returnResult();
    assertOpenApiResponseWithTraceId("POST", "/api/auth/logout", 204, logoutResult, VALID_TRACE_ID);
  }

  @Test
  void authEndpoints_absentMdcTraceId_omitTraceHeaderAndPassOpenApi() {
    authService.sessionResult = new SessionLookupResult.Unauthenticated(false, false);

    var sessionResult =
        restTestClient.get().uri("/api/auth/session").exchange().expectBody().returnResult();

    assertOpenApiResponseWithoutTraceId("GET", "/api/auth/session", 200, sessionResult);
  }

  @Test
  void apiExceptionHandler_500And503ProblemResponses_emitOpenApiValidTraceHeaderWhenMdcPopulated() {
    MDC.put(ApiTraceIdFilter.MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    authService.throwOnSession = new IllegalStateException("internal-db-error");
    authService.throwOnLogin = new InvocationRejectedException("busy", authService);

    var error500 =
        restTestClient.get().uri("/api/auth/session").exchange().expectBody().returnResult();
    assertThat(readUtf8(error500.getResponseBodyContent())).doesNotContain("internal-db-error");
    assertOpenApiResponseWithTraceId("GET", "/api/auth/session", 500, error500, VALID_TRACE_ID);

    var error503 =
        restTestClient.get().uri("/api/auth/login/google").exchange().expectBody().returnResult();
    assertThat(error503.getResponseHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
    assertOpenApiResponseWithTraceId(
        "GET", "/api/auth/login/google", 503, error503, VALID_TRACE_ID);
  }

  @Test
  void apiExceptionHandler_500And503ProblemResponses_omitTraceHeaderWhenMdcAbsent() {
    authService.throwOnSession = new IllegalStateException("internal-db-error");
    authService.throwOnLogin = new InvocationRejectedException("busy", authService);

    var error500 =
        restTestClient.get().uri("/api/auth/session").exchange().expectBody().returnResult();
    assertOpenApiResponseWithoutTraceId("GET", "/api/auth/session", 500, error500);

    var error503 =
        restTestClient.get().uri("/api/auth/login/google").exchange().expectBody().returnResult();
    assertOpenApiResponseWithoutTraceId("GET", "/api/auth/login/google", 503, error503);
  }

  private void assertOpenApiResponseWithTraceId(
      String method,
      String path,
      int expectedStatus,
      EntityExchangeResult<byte[]> result,
      String expectedTraceId) {
    assertThat(result.getStatus().value()).isEqualTo(expectedStatus);
    assertThat(result.getResponseHeaders().getFirst(ApiTraceIdFilter.X_TRACE_ID))
        .isEqualTo(expectedTraceId);
    contractValidator.assertValidResponse(
        method,
        path,
        expectedStatus,
        formatContentType(result),
        readUtf8(result.getResponseBodyContent()),
        OpenApiContractValidator.headerMap(result.getResponseHeaders().headerSet()));
  }

  private void assertOpenApiResponseWithoutTraceId(
      String method, String path, int expectedStatus, EntityExchangeResult<byte[]> result) {
    assertThat(result.getStatus().value()).isEqualTo(expectedStatus);
    assertThat(result.getResponseHeaders().getFirst(ApiTraceIdFilter.X_TRACE_ID)).isNull();
    contractValidator.assertValidResponse(
        method,
        path,
        expectedStatus,
        formatContentType(result),
        readUtf8(result.getResponseBodyContent()),
        OpenApiContractValidator.headerMap(result.getResponseHeaders().headerSet()));
  }

  private static String readUtf8(byte @Nullable [] bytes) {
    return bytes == null ? "" : new String(bytes, StandardCharsets.UTF_8);
  }

  private static @Nullable String formatContentType(EntityExchangeResult<byte[]> result) {
    var mediaType = result.getResponseHeaders().getContentType();
    return mediaType == null ? null : mediaType.toString();
  }

  @Configuration(proxyBeanMethods = false)
  @Import(ApiModuleConfiguration.class)
  static final class SliceConfiguration {
    @Bean
    DefaultHealthContributorRegistry healthContributorRegistry() {
      return new DefaultHealthContributorRegistry();
    }

    @Bean
    ApplicationAvailabilityBean applicationAvailability() {
      return new ApplicationAvailabilityBean();
    }

    @Bean
    ConfigurableAuthService authService() {
      return new ConfigurableAuthService();
    }

    @Bean
    ProfileService profileService() {
      return TestProfileStubs.unauthorizedProfileService();
    }

    @Bean
    PronounPresetService pronounPresetService() {
      return TestProfileStubs.unauthorizedPronounPresetService();
    }
  }

  static final class ConfigurableAuthService implements AuthService {
    private SessionLookupResult sessionResult =
        new SessionLookupResult.Unauthenticated(false, false);
    private LoginStartResult loginResult = new LoginStartResult.Unavailable("Unconfigured");
    private CallbackResult callbackResult = new CallbackResult.Unavailable("Unconfigured", false);
    private @Nullable RuntimeException throwOnSession;
    private @Nullable RuntimeException throwOnLogin;

    void reset() {
      sessionResult = new SessionLookupResult.Unauthenticated(false, false);
      loginResult = new LoginStartResult.Unavailable("Unconfigured");
      callbackResult = new CallbackResult.Unavailable("Unconfigured", false);
      throwOnSession = null;
      throwOnLogin = null;
    }

    @Override
    public SessionLookupResult inspectSession(@Nullable String rawSessionToken) {
      if (throwOnSession != null) {
        throw throwOnSession;
      }
      return sessionResult;
    }

    @Override
    public LoginStartResult initiateGoogleLogin() {
      if (throwOnLogin != null) {
        throw throwOnLogin;
      }
      return loginResult;
    }

    @Override
    public CallbackResult completeGoogleCallback(
        @Nullable String code,
        @Nullable String state,
        @Nullable String rawBindingToken,
        @Nullable String error,
        @Nullable String errorDescription) {
      return callbackResult;
    }

    @Override
    public void logout(@Nullable String rawSessionToken) {}
  }
}
