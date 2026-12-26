package org.larpconnect.tayt.api.health;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Public HTTP controller exposing the {@code GET /healthz} endpoint. */
@RestController
public final class HealthzController {
  private final HealthStatusEvaluator healthStatusEvaluator;

  private HealthzController(HealthStatusEvaluator healthStatusEvaluator) {
    this.healthStatusEvaluator = healthStatusEvaluator;
  }

  /** Creates a new {@link HealthzController} backed by the given evaluator. */
  public static HealthzController create(HealthStatusEvaluator healthStatusEvaluator) {
    return new HealthzController(healthStatusEvaluator);
  }

  /** Evaluates service health and returns HTTP 200 ({@code UP}) or HTTP 500 ({@code DOWN}). */
  @GetMapping(path = "/healthz", produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<HealthResponse> healthz() {
    var status = healthStatusEvaluator.evaluate();
    return toResponseEntity(status);
  }

  ResponseEntity<HealthResponse> toResponseEntity(HealthStatus status) {
    var httpStatus = status == HealthStatus.UP ? HttpStatus.OK : HttpStatus.INTERNAL_SERVER_ERROR;
    return ResponseEntity.status(httpStatus)
        .contentType(MediaType.APPLICATION_JSON)
        .cacheControl(CacheControl.noStore())
        .body(new HealthResponse(status));
  }
}
