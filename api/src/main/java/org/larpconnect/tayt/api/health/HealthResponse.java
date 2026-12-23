package org.larpconnect.tayt.api.health;

import com.google.errorprone.annotations.Immutable;

/**
 * Immutable JSON payload returned by the {@code /healthz} endpoint.
 *
 * @param status binary public health status
 */
@Immutable
public record HealthResponse(HealthStatus status) {}
