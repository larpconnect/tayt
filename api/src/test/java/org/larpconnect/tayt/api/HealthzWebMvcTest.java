package org.larpconnect.tayt.api;

import static com.google.common.collect.ImmutableList.toImmutableList;
import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.api.auth.AuthSessionService;
import org.larpconnect.tayt.api.profile.ProfileService;
import org.larpconnect.tayt.api.profile.PronounPresetService;
import org.larpconnect.tayt.api.studio.StudioInviteService;
import org.larpconnect.tayt.api.studio.StudioRequestService;
import org.larpconnect.tayt.api.studio.StudioService;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.availability.ApplicationAvailabilityBean;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.boot.health.contributor.CompositeHealthContributor;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthContributor;
import org.springframework.boot.health.contributor.HealthContributors;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.contributor.Status;
import org.springframework.boot.health.registry.DefaultHealthContributorRegistry;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.client.RestTestClient;

@WebMvcTest
@AutoConfigureRestTestClient
@ContextConfiguration(classes = HealthzWebMvcTest.SliceConfiguration.class)
final class HealthzWebMvcTest {
  private final RestTestClient restTestClient;
  private final DefaultHealthContributorRegistry healthContributorRegistry;
  private final ApplicationEventPublisher eventPublisher;
  private static final OpenApiContractValidator contractValidator =
      TestOpenApiValidators.defaultValidator();

  @Autowired
  HealthzWebMvcTest(
      RestTestClient restTestClient,
      DefaultHealthContributorRegistry healthContributorRegistry,
      ApplicationEventPublisher eventPublisher) {
    this.restTestClient = restTestClient;
    this.healthContributorRegistry = healthContributorRegistry;
    this.eventPublisher = eventPublisher;
  }

  @BeforeEach
  void resetHealthState() {
    var registeredNames =
        healthContributorRegistry.stream()
            .map(HealthContributors.Entry::name)
            .collect(toImmutableList());
    for (var name : registeredNames) {
      healthContributorRegistry.unregisterContributor(name);
    }
    AvailabilityChangeEvent.publish(eventPublisher, this, ReadinessState.ACCEPTING_TRAFFIC);
  }

  @Test
  void healthz_healthyAndAcceptingTraffic_returnsHttp200Up() {
    healthContributorRegistry.registerContributor(
        "ping", (HealthIndicator) () -> Health.up().build());

    var result = restTestClient.get().uri("/healthz").exchange().expectBody().returnResult();
    var body = new String(result.getResponseBodyContent(), StandardCharsets.UTF_8);

    assertThat(result.getStatus().value()).isEqualTo(200);
    assertThat(body).isEqualTo("{\"status\":\"UP\"}");
    contractValidator.assertValidResponse(
        "GET",
        "/healthz",
        200,
        formatContentType(result.getResponseHeaders().getContentType()),
        body,
        OpenApiContractValidator.headerMap(result.getResponseHeaders().headerSet()));
  }

  @Test
  void healthz_contributorDown_returnsHttp500DownWithoutDetails() {
    healthContributorRegistry.registerContributor(
        "secret-database",
        (HealthIndicator) () -> Health.down().withDetail("host", "db01").build());

    var result = restTestClient.get().uri("/healthz").exchange().expectBody().returnResult();
    var body = new String(result.getResponseBodyContent(), StandardCharsets.UTF_8);

    assertThat(result.getStatus().value()).isEqualTo(500);
    assertThat(body).isEqualTo("{\"status\":\"DOWN\"}");
    assertThat(body).doesNotContain("secret-database").doesNotContain("db01");
    contractValidator.assertValidResponse(
        "GET",
        "/healthz",
        500,
        formatContentType(result.getResponseHeaders().getContentType()),
        body,
        OpenApiContractValidator.headerMap(result.getResponseHeaders().headerSet()));
  }

  @Test
  void healthz_contributorOutOfService_returnsHttp500DownWithoutDetails() {
    healthContributorRegistry.registerContributor(
        "ping", (HealthIndicator) () -> Health.up().build());
    healthContributorRegistry.registerContributor(
        "drain-file", (HealthIndicator) () -> Health.outOfService().build());

    var result = restTestClient.get().uri("/healthz").exchange().expectBody().returnResult();
    var body = new String(result.getResponseBodyContent(), StandardCharsets.UTF_8);

    assertThat(result.getStatus().value()).isEqualTo(500);
    assertThat(body).isEqualTo("{\"status\":\"DOWN\"}");
    assertThat(body).doesNotContain("drain-file");
    contractValidator.assertValidResponse(
        "GET",
        "/healthz",
        500,
        formatContentType(result.getResponseHeaders().getContentType()),
        body,
        OpenApiContractValidator.headerMap(result.getResponseHeaders().headerSet()));
  }

  @Test
  void healthz_refusingTraffic_returnsHttp500Down() {
    healthContributorRegistry.registerContributor(
        "ping", (HealthIndicator) () -> Health.up().build());
    AvailabilityChangeEvent.publish(eventPublisher, this, ReadinessState.REFUSING_TRAFFIC);

    var result = restTestClient.get().uri("/healthz").exchange().expectBody().returnResult();
    var body = new String(result.getResponseBodyContent(), StandardCharsets.UTF_8);

    assertThat(result.getStatus().value()).isEqualTo(500);
    assertThat(body).isEqualTo("{\"status\":\"DOWN\"}");
    contractValidator.assertValidResponse(
        "GET",
        "/healthz",
        500,
        formatContentType(result.getResponseHeaders().getContentType()),
        body,
        OpenApiContractValidator.headerMap(result.getResponseHeaders().headerSet()));
  }

  @Test
  void healthz_upCoexistsWithUnknownStatus_returnsHttp500Down() {
    healthContributorRegistry.registerContributor(
        "ping", (HealthIndicator) () -> Health.up().build());
    healthContributorRegistry.registerContributor(
        "secret-unknown", (HealthIndicator) () -> Health.unknown().build());

    var result = restTestClient.get().uri("/healthz").exchange().expectBody().returnResult();
    var body = new String(result.getResponseBodyContent(), StandardCharsets.UTF_8);

    assertThat(result.getStatus().value()).isEqualTo(500);
    assertThat(body).isEqualTo("{\"status\":\"DOWN\"}");
    assertThat(body).doesNotContain("secret-unknown");
    contractValidator.assertValidResponse(
        "GET",
        "/healthz",
        500,
        formatContentType(result.getResponseHeaders().getContentType()),
        body,
        OpenApiContractValidator.headerMap(result.getResponseHeaders().headerSet()));
  }

  @Test
  void healthz_upCoexistsWithCustomStatus_returnsHttp500Down() {
    healthContributorRegistry.registerContributor(
        "ping", (HealthIndicator) () -> Health.up().build());
    healthContributorRegistry.registerContributor(
        "secret-custom", (HealthIndicator) () -> Health.status(new Status("DEGRADED")).build());

    var result = restTestClient.get().uri("/healthz").exchange().expectBody().returnResult();
    var body = new String(result.getResponseBodyContent(), StandardCharsets.UTF_8);

    assertThat(result.getStatus().value()).isEqualTo(500);
    assertThat(body).isEqualTo("{\"status\":\"DOWN\"}");
    assertThat(body).doesNotContain("secret-custom").doesNotContain("DEGRADED");
    contractValidator.assertValidResponse(
        "GET",
        "/healthz",
        500,
        formatContentType(result.getResponseHeaders().getContentType()),
        body,
        OpenApiContractValidator.headerMap(result.getResponseHeaders().headerSet()));
  }

  @Test
  void healthz_compositeIterationThrows_returnsHttp500DownWithoutDetails() {
    healthContributorRegistry.registerContributor(
        "ping", (HealthIndicator) () -> Health.up().build());
    healthContributorRegistry.registerContributor(
        "secret-composite", new ThrowingCompositeHealthContributor());

    var result = restTestClient.get().uri("/healthz").exchange().expectBody().returnResult();
    var body = new String(result.getResponseBodyContent(), StandardCharsets.UTF_8);

    assertThat(result.getStatus().value()).isEqualTo(500);
    assertThat(body).isEqualTo("{\"status\":\"DOWN\"}");
    assertThat(body).doesNotContain("secret-composite").doesNotContain("secret-composite-db:5432");
    contractValidator.assertValidResponse(
        "GET",
        "/healthz",
        500,
        formatContentType(result.getResponseHeaders().getContentType()),
        body,
        OpenApiContractValidator.headerMap(result.getResponseHeaders().headerSet()));
  }

  private @Nullable String formatContentType(@Nullable MediaType mediaType) {
    return mediaType == null ? null : mediaType.toString();
  }

  private static final class ThrowingCompositeHealthContributor
      implements CompositeHealthContributor {
    @Override
    public @Nullable HealthContributor getContributor(String name) {
      return null;
    }

    @Override
    public Stream<HealthContributors.Entry> stream() {
      throw new IllegalStateException("secret-composite-db:5432 failed to enumerate");
    }
  }

  @Configuration(proxyBeanMethods = false)
  @Import({ApiModuleConfiguration.class, TestApiSecurityConfiguration.class})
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
    AuthSessionService authSessionService() {
      return new StubAuthService();
    }

    @Bean
    ProfileService profileService() {
      return new StubProfileService();
    }

    @Bean
    PronounPresetService pronounPresetService() {
      return new StubPronounPresetService();
    }

    @Bean
    StudioService studioService() {
      return new StubStudioService();
    }

    @Bean
    StudioInviteService studioInviteService() {
      return new StubStudioInviteService();
    }

    @Bean
    StudioRequestService studioRequestService() {
      return new StubStudioRequestService();
    }
  }
}
