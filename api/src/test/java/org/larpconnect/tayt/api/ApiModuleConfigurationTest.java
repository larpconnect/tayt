package org.larpconnect.tayt.api;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.api.health.HealthResponse;
import org.larpconnect.tayt.api.health.HealthStatus;
import org.springframework.boot.availability.ApplicationAvailabilityBean;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.boot.health.registry.DefaultHealthContributorRegistry;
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
}
