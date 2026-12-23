package org.larpconnect.tayt.api.health;

/** Binary public health status reported by the {@code /healthz} endpoint. */
public enum HealthStatus {
  /** Service is healthy and accepting traffic. */
  UP,

  /** Service is unhealthy, degraded, or refusing traffic. */
  DOWN
}
