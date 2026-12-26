package org.larpconnect.tayt.api;

import org.larpconnect.tayt.api.auth.AuthController;
import org.larpconnect.tayt.api.auth.AuthHttpSettings;
import org.larpconnect.tayt.api.auth.AuthService;
import org.larpconnect.tayt.api.health.HealthStatusEvaluator;
import org.larpconnect.tayt.api.health.HealthzController;
import org.larpconnect.tayt.api.web.ApiExceptionHandler;
import org.larpconnect.tayt.api.web.ApiSecurityHeadersFilter;
import org.larpconnect.tayt.api.web.ApiTraceIdFilter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.health.registry.HealthContributorRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Explicit Spring module configuration for the {@code :api} module. */
@Configuration(proxyBeanMethods = false)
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

  /** Binds immutable HTTP-layer authentication settings from {@code tayt.auth.*} properties. */
  @Bean
  public AuthHttpSettings authHttpSettings(
      @Value("${tayt.auth.public-base-url:http://localhost:8080}") String publicBaseUrl,
      @Value("${tayt.auth.session.cookie-name:tayt_session}") String sessionCookieName,
      @Value("${tayt.auth.session.ttl:PT24H}") String sessionTtl,
      @Value("${tayt.auth.oauth-state.cookie-name:tayt_oauth_state}") String oauthStateCookieName) {
    var parsedBaseUrl = AuthHttpSettings.parsePublicBaseUrl(publicBaseUrl);
    var resolvedCookieName = AuthHttpSettings.resolveCookieName(sessionCookieName);
    var parsedSessionTtl = AuthHttpSettings.parseSessionTtl(sessionTtl);
    var resolvedOauthStateCookieName =
        AuthHttpSettings.resolveOauthStateCookieName(oauthStateCookieName);
    return new AuthHttpSettings(
        parsedBaseUrl, resolvedCookieName, parsedSessionTtl, resolvedOauthStateCookieName);
  }

  /** Registers the public {@link AuthController} exposing {@code /api/auth/*} endpoints. */
  @Bean
  public AuthController authController(AuthService authService, AuthHttpSettings authHttpSettings) {
    return AuthController.create(authService, authHttpSettings);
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

  /** Registers the fail-closed {@link ApiExceptionHandler} scoped to {@link AuthController}. */
  @Bean
  public ApiExceptionHandler apiExceptionHandler() {
    return ApiExceptionHandler.create();
  }
}
