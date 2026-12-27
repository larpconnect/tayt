package org.larpconnect.tayt.api;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.api.auth.AuthHttpSettings;
import org.larpconnect.tayt.api.health.HealthResponse;
import org.larpconnect.tayt.api.health.HealthStatus;
import org.springframework.boot.availability.ApplicationAvailabilityBean;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.registry.DefaultHealthContributorRegistry;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;

final class ApiModuleConfigurationTest {
  @Test
  void healthzController_healthyRegistryAndAcceptingTraffic_returnsHttp200Up() {
    var registry = new DefaultHealthContributorRegistry();
    registry.registerContributor("ping", (HealthIndicator) () -> Health.up().build());
    var availability = new ApplicationAvailabilityBean();
    availability.onApplicationEvent(
        new AvailabilityChangeEvent<>(this, ReadinessState.ACCEPTING_TRAFFIC));
    var configuration = new ApiModuleConfiguration();
    var evaluator = configuration.healthStatusEvaluator(registry, availability);
    var controller = configuration.healthzController(evaluator);

    var response = controller.healthz();

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(response.getBody()).isEqualTo(new HealthResponse(HealthStatus.UP));
  }

  @Test
  void authHttpSettings_blankProperties_bindsDefaultSettings() {
    var configuration = new ApiModuleConfiguration();

    var defaults = configuration.authHttpSettings("", " ", "", " ");

    assertThat(defaults)
        .isEqualTo(
            new AuthHttpSettings(
                AuthHttpSettings.DEFAULT_PUBLIC_BASE_URL,
                AuthHttpSettings.DEFAULT_SESSION_COOKIE_NAME,
                AuthHttpSettings.DEFAULT_SESSION_TTL,
                AuthHttpSettings.DEFAULT_OAUTH_STATE_COOKIE_NAME));
  }

  @Test
  void authHttpSettings_explicitProperties_bindsCustomSettings() {
    var configuration = new ApiModuleConfiguration();

    var custom =
        configuration.authHttpSettings(
            "https://skein.example.com/", "custom_sid", "PT12H", "custom_oauth_state");

    assertThat(custom.publicBaseUrl()).isEqualTo(URI.create("https://skein.example.com/"));
    assertThat(custom.sessionCookieName()).isEqualTo("custom_sid");
    assertThat(custom.sessionTtl()).isEqualTo(Duration.ofHours(12));
    assertThat(custom.oauthStateCookieName()).isEqualTo("custom_oauth_state");
    assertThat(custom.secureCookie()).isTrue();
    assertThat(custom.expectedOrigin()).isEqualTo("https://skein.example.com");
  }

  @Test
  void authController_registeredWithSettingsAndService_wiresEndpointsAndOrderedFilters() {
    var configuration = new ApiModuleConfiguration();
    var settings =
        configuration.authHttpSettings(
            "http://localhost:8080", "tayt_session", "PT24H", "tayt_oauth_state");
    var controller = configuration.authController(new StubAuthService(), settings);
    var profileController = configuration.profileController(new StubProfileService(), settings);
    var presetController =
        configuration.pronounPresetController(new StubPronounPresetService(), settings);

    var response = controller.session(null, new HttpHeaders());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(profileController).isNotNull();
    assertThat(presetController).isNotNull();
    var securityFilter = configuration.apiSecurityHeadersFilter();
    var traceFilter = configuration.apiTraceIdFilter();
    var mutationFilter = configuration.apiMutationGuardFilter();
    assertThat(securityFilter.getOrder()).isLessThan(traceFilter.getOrder());
    assertThat(traceFilter.getOrder()).isLessThan(mutationFilter.getOrder());
    assertThat(configuration.apiExceptionHandler()).isNotNull();
  }
}
