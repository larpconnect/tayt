package org.larpconnect.tayt.api.health;

import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.health.registry.HealthContributorRegistry;

/** Evaluates aggregate service health and readiness into a binary public {@link HealthStatus}. */
public interface HealthStatusEvaluator {
  /**
   * Creates the default evaluator backed by Spring health contributors and availability state.
   *
   * @param healthContributorRegistry registry supplying registered health contributors
   * @param applicationAvailability provider supplying current application readiness state
   * @return configured {@link HealthStatusEvaluator}
   */
  static HealthStatusEvaluator create(
      HealthContributorRegistry healthContributorRegistry,
      ApplicationAvailability applicationAvailability) {
    return DefaultHealthStatusEvaluator.create(healthContributorRegistry, applicationAvailability);
  }

  /**
   * Evaluates current health contributors and application readiness.
   *
   * @return {@link HealthStatus#UP} when healthy and accepting traffic; {@link HealthStatus#DOWN}
   *     otherwise
   */
  HealthStatus evaluate();
}
