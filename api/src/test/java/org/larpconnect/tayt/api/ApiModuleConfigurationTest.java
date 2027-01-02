package org.larpconnect.tayt.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.api.auth.AuthHttpSettings;
import org.larpconnect.tayt.api.auth.AuthSessionService;
import org.larpconnect.tayt.api.health.HealthResponse;
import org.larpconnect.tayt.api.health.HealthStatus;
import org.larpconnect.tayt.api.profile.ProfileService;
import org.larpconnect.tayt.api.profile.PronounPresetService;
import org.larpconnect.tayt.api.studio.StudioInviteService;
import org.larpconnect.tayt.api.studio.StudioRequestService;
import org.larpconnect.tayt.api.studio.StudioService;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.ApplicationAvailabilityBean;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.registry.DefaultHealthContributorRegistry;
import org.springframework.boot.health.registry.HealthContributorRegistry;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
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
  void authHttpSettings_blankCookieNames_fallsBackToDefaultCookieNames() {
    var configuration = new ApiModuleConfiguration();
    var properties =
        new ApiProperties(
            "http://localhost:8080",
            new ApiProperties.Auth(
                new ApiProperties.Session(" ", AuthHttpSettings.DEFAULT_SESSION_TTL),
                new ApiProperties.OauthState(" ")));

    var defaults = configuration.authHttpSettings(properties);

    assertThat(defaults)
        .isEqualTo(
            new AuthHttpSettings(
                AuthHttpSettings.DEFAULT_PUBLIC_BASE_URL,
                AuthHttpSettings.DEFAULT_SESSION_COOKIE_NAME,
                AuthHttpSettings.DEFAULT_SESSION_TTL,
                AuthHttpSettings.DEFAULT_OAUTH_STATE_COOKIE_NAME));
  }

  @Test
  void authHttpSettings_blankPublicBaseUrl_throwsIllegalArgumentException() {
    var configuration = new ApiModuleConfiguration();
    var properties =
        new ApiProperties(
            "   ",
            new ApiProperties.Auth(
                new ApiProperties.Session("tayt_session", AuthHttpSettings.DEFAULT_SESSION_TTL),
                new ApiProperties.OauthState("tayt_oauth_state")));

    assertThatThrownBy(() -> configuration.authHttpSettings(properties))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("must not be blank");
  }

  @Test
  void authHttpSettings_explicitProperties_bindsCustomSettings() {
    var configuration = new ApiModuleConfiguration();
    var properties =
        new ApiProperties(
            "https://skein.example.com/",
            new ApiProperties.Auth(
                new ApiProperties.Session("custom_sid", Duration.ofHours(12)),
                new ApiProperties.OauthState("custom_oauth_state")));

    var custom = configuration.authHttpSettings(properties);

    assertThat(custom.publicBaseUrl()).isEqualTo(URI.create("https://skein.example.com/"));
    assertThat(custom.sessionCookieName()).isEqualTo("custom_sid");
    assertThat(custom.sessionTtl()).isEqualTo(Duration.ofHours(12));
    assertThat(custom.oauthStateCookieName()).isEqualTo("custom_oauth_state");
    assertThat(custom.secureCookie()).isTrue();
    assertThat(custom.expectedOrigin()).isEqualTo("https://skein.example.com");
  }

  @Test
  void springContext_defaultProperties_bindsApiPropertiesWithoutServerContext() {
    try (var context = createContext(Map.of())) {
      var settings = context.getBean(AuthHttpSettings.class);

      assertThat(settings)
          .isEqualTo(
              new AuthHttpSettings(
                  AuthHttpSettings.DEFAULT_PUBLIC_BASE_URL,
                  AuthHttpSettings.DEFAULT_SESSION_COOKIE_NAME,
                  AuthHttpSettings.DEFAULT_SESSION_TTL,
                  AuthHttpSettings.DEFAULT_OAUTH_STATE_COOKIE_NAME));
    }
  }

  @Test
  void springContext_customTaytProperties_bindsPublicBaseUrlAndAuthSettingsAndIgnoresSiblings() {
    var properties =
        Map.<String, Object>of(
            "tayt.public-base-url", "https://skein.example.com",
            "tayt.auth.session.cookie-name", "custom_sid",
            "tayt.auth.session.ttl", "12h",
            "tayt.auth.oauth-state.cookie-name", "custom_oauth_state",
            "tayt.database.url", "jdbc:postgresql://localhost:5432/tayt",
            "tayt.health.drain-file", "/tmp/tayt-drain");

    try (var context = createContext(properties)) {
      var settings = context.getBean(AuthHttpSettings.class);

      assertThat(settings.publicBaseUrl()).isEqualTo(URI.create("https://skein.example.com"));
      assertThat(settings.sessionCookieName()).isEqualTo("custom_sid");
      assertThat(settings.effectiveSessionCookieName()).isEqualTo("__Host-custom_sid");
      assertThat(settings.sessionTtl()).isEqualTo(Duration.ofHours(12));
      assertThat(settings.oauthStateCookieName()).isEqualTo("custom_oauth_state");
      assertThat(settings.effectiveOauthStateCookieName()).isEqualTo("__Secure-custom_oauth_state");
    }
  }

  @Test
  void springContext_invalidPublicBaseUrlOrTtl_failsFastAtStartup() {
    assertThatThrownBy(() -> createContext(Map.of("tayt.public-base-url", "https://host/path")))
        .isInstanceOf(BeanCreationException.class)
        .hasRootCauseInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> createContext(Map.of("tayt.auth.session.ttl", "0s")))
        .isInstanceOf(BeanCreationException.class)
        .hasRootCauseInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> createContext(Map.of("tayt.auth.session.cookie-name", "bad;cookie")))
        .isInstanceOf(BeanCreationException.class)
        .hasRootCauseInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void authController_registeredWithSettingsAndService_wiresEndpointsAndOrderedFilters() {
    var configuration = new ApiModuleConfiguration();
    var settings =
        configuration.authHttpSettings(
            new ApiProperties(
                "http://localhost:8080",
                new ApiProperties.Auth(
                    new ApiProperties.Session("tayt_session", Duration.ofHours(24)),
                    new ApiProperties.OauthState("tayt_oauth_state"))));
    var controller = configuration.authController(new StubAuthService(), settings);
    var profileController = configuration.profileController(new StubProfileService(), settings);
    var presetController =
        configuration.pronounPresetController(new StubPronounPresetService(), settings);
    var studioController = configuration.studioController(new StubStudioService(), settings);
    var studioInviteController =
        configuration.studioInviteController(new StubStudioInviteService(), settings);
    var studioRequestController =
        configuration.studioRequestController(new StubStudioRequestService(), settings);

    var response = controller.session(null, new HttpHeaders());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(profileController).isNotNull();
    assertThat(presetController).isNotNull();
    assertThat(studioController).isNotNull();
    assertThat(studioInviteController).isNotNull();
    assertThat(studioRequestController).isNotNull();
    var securityFilter = configuration.apiSecurityHeadersFilter();
    var traceFilter = configuration.apiTraceIdFilter();
    var mutationFilter = configuration.apiMutationGuardFilter();
    assertThat(securityFilter.getOrder()).isLessThan(traceFilter.getOrder());
    assertThat(traceFilter.getOrder()).isLessThan(mutationFilter.getOrder());
    assertThat(configuration.apiExceptionHandler()).isNotNull();
  }

  private static AnnotationConfigApplicationContext createContext(Map<String, Object> properties) {
    var context = new AnnotationConfigApplicationContext();
    context
        .getEnvironment()
        .getPropertySources()
        .addFirst(new MapPropertySource("test", properties));
    context.registerBean(HealthContributorRegistry.class, DefaultHealthContributorRegistry::new);
    context.registerBean(ApplicationAvailability.class, ApplicationAvailabilityBean::new);
    context.registerBean(AuthSessionService.class, StubAuthService::new);
    context.registerBean(ProfileService.class, StubProfileService::new);
    context.registerBean(PronounPresetService.class, StubPronounPresetService::new);
    context.registerBean(StudioService.class, StubStudioService::new);
    context.registerBean(StudioInviteService.class, StubStudioInviteService::new);
    context.registerBean(StudioRequestService.class, StubStudioRequestService::new);
    context.register(ApiModuleConfiguration.class);
    context.refresh();
    return context;
  }
}
