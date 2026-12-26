package org.larpconnect.tayt.api.health;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

final class HealthzControllerTest {
  @Test
  void toResponseEntity_upStatus_returnsHttp200JsonUp() {
    var controller = HealthzController.create(() -> HealthStatus.UP);

    var response = controller.toResponseEntity(HealthStatus.UP);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
    assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
    assertThat(response.getBody()).isEqualTo(new HealthResponse(HealthStatus.UP));
  }

  @Test
  void toResponseEntity_downStatus_returnsHttp500JsonDown() {
    var controller = HealthzController.create(() -> HealthStatus.DOWN);

    var response = controller.toResponseEntity(HealthStatus.DOWN);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
    assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
    assertThat(response.getBody()).isEqualTo(new HealthResponse(HealthStatus.DOWN));
  }

  @Test
  void healthz_healthyEvaluator_returnsHttp200Up() {
    var controller = HealthzController.create(() -> HealthStatus.UP);

    var response = controller.healthz();

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(response.getBody()).isEqualTo(new HealthResponse(HealthStatus.UP));
  }

  @Test
  void healthz_unhealthyEvaluator_returnsHttp500Down() {
    var controller = HealthzController.create(() -> HealthStatus.DOWN);

    var response = controller.healthz();

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.INTERNAL_SERVER_ERROR);
    assertThat(response.getBody()).isEqualTo(new HealthResponse(HealthStatus.DOWN));
  }
}
