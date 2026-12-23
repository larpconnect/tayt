package org.larpconnect.tayt.api;

import org.larpconnect.tayt.api.health.HealthStatusEvaluator;
import org.larpconnect.tayt.api.health.HealthzController;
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
}
