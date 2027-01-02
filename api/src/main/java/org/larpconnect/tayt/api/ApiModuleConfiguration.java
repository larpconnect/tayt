package org.larpconnect.tayt.api;

import org.larpconnect.tayt.api.auth.AuthController;
import org.larpconnect.tayt.api.auth.AuthHttpSettings;
import org.larpconnect.tayt.api.auth.AuthSessionService;
import org.larpconnect.tayt.api.health.HealthStatusEvaluator;
import org.larpconnect.tayt.api.health.HealthzController;
import org.larpconnect.tayt.api.profile.ProfileController;
import org.larpconnect.tayt.api.profile.ProfileService;
import org.larpconnect.tayt.api.profile.PronounPresetController;
import org.larpconnect.tayt.api.profile.PronounPresetService;
import org.larpconnect.tayt.api.studio.StudioController;
import org.larpconnect.tayt.api.studio.StudioInviteController;
import org.larpconnect.tayt.api.studio.StudioInviteService;
import org.larpconnect.tayt.api.studio.StudioRequestController;
import org.larpconnect.tayt.api.studio.StudioRequestService;
import org.larpconnect.tayt.api.studio.StudioService;
import org.larpconnect.tayt.api.web.ApiExceptionHandler;
import org.larpconnect.tayt.api.web.ApiMutationGuardFilter;
import org.larpconnect.tayt.api.web.ApiSecurityHeadersFilter;
import org.larpconnect.tayt.api.web.ApiTraceIdFilter;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.health.registry.HealthContributorRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Explicit Spring module configuration for the {@code :api} module. */
@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(ApiProperties.class)
public final class ApiModuleConfiguration {
  /** Registers the {@link HealthStatusEvaluator} backed by Spring health and readiness state. */
  @Bean
  public HealthStatusEvaluator healthStatusEvaluator(
      HealthContributorRegistry healthContributorRegistry,
      ApplicationAvailability applicationAvailability) {
    return HealthStatusEvaluator.create(healthContributorRegistry, applicationAvailability);
  }

  /** Registers the public {@link HealthzController} endpoint. */
  @Bean
  public HealthzController healthzController(HealthStatusEvaluator healthStatusEvaluator) {
    return HealthzController.create(healthStatusEvaluator);
  }

  /**
   * Projects bound {@code tayt.public-base-url} and {@code tayt.auth.*} properties into immutable
   * {@link AuthHttpSettings}.
   */
  @Bean
  public AuthHttpSettings authHttpSettings(ApiProperties properties) {
    return properties.toAuthHttpSettings();
  }

  /** Registers the public {@link AuthController} exposing {@code GET /api/auth/session}. */
  @Bean
  public AuthController authController(
      AuthSessionService authSessionService, AuthHttpSettings authHttpSettings) {
    return AuthController.create(authSessionService, authHttpSettings);
  }

  /** Registers the public {@link ProfileController} exposing {@code /api/v1/users/*} endpoints. */
  @Bean
  public ProfileController profileController(
      ProfileService profileService, AuthHttpSettings authHttpSettings) {
    return ProfileController.create(profileService, authHttpSettings);
  }

  /**
   * Registers the public {@link PronounPresetController} exposing {@code /api/v1/pronounPresets*}
   * endpoints.
   */
  @Bean
  public PronounPresetController pronounPresetController(
      PronounPresetService pronounPresetService, AuthHttpSettings authHttpSettings) {
    return PronounPresetController.create(pronounPresetService, authHttpSettings);
  }

  /** Registers the public {@link StudioController} exposing {@code /api/v1/studios*} endpoints. */
  @Bean
  public StudioController studioController(
      StudioService studioService, AuthHttpSettings authHttpSettings) {
    return StudioController.create(studioService, authHttpSettings);
  }

  /**
   * Registers the public {@link StudioInviteController} exposing {@code /api/v1/studioInvites*}
   * endpoints.
   */
  @Bean
  public StudioInviteController studioInviteController(
      StudioInviteService studioInviteService, AuthHttpSettings authHttpSettings) {
    return StudioInviteController.create(studioInviteService, authHttpSettings);
  }

  /**
   * Registers the public {@link StudioRequestController} exposing {@code /api/v1/studioRequests*}
   * endpoints.
   */
  @Bean
  public StudioRequestController studioRequestController(
      StudioRequestService studioRequestService, AuthHttpSettings authHttpSettings) {
    return StudioRequestController.create(studioRequestService, authHttpSettings);
  }

  /** Registers the {@link ApiSecurityHeadersFilter} applying defense-in-depth HTTP headers. */
  @Bean
  public ApiSecurityHeadersFilter apiSecurityHeadersFilter() {
    return ApiSecurityHeadersFilter.create();
  }

  /** Registers the {@link ApiTraceIdFilter} echoing validated MDC trace identifiers. */
  @Bean
  public ApiTraceIdFilter apiTraceIdFilter() {
    return ApiTraceIdFilter.create();
  }

  /**
   * Registers the {@link ApiMutationGuardFilter} enforcing JSON {@code Content-Type} and 32 KB
   * request body limits on mutating {@code /api/v1/*} endpoints after Spring Security runs.
   */
  @Bean
  public ApiMutationGuardFilter apiMutationGuardFilter() {
    return ApiMutationGuardFilter.create();
  }

  /**
   * Registers the fail-closed {@link ApiExceptionHandler} scoped to {@link AuthController}, {@link
   * ProfileController}, {@link PronounPresetController}, {@link StudioController}, {@link
   * StudioInviteController}, and {@link StudioRequestController}.
   */
  @Bean
  public ApiExceptionHandler apiExceptionHandler() {
    return ApiExceptionHandler.create();
  }
}
