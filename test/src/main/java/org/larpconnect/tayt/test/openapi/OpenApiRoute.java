package org.larpconnect.tayt.test.openapi;

import com.google.errorprone.annotations.Immutable;

/**
 * Canonical HTTP route key declared in an OpenAPI specification or Spring MVC mapping.
 *
 * @param method uppercase HTTP method name
 * @param path URI path template without query string
 */
@Immutable
public record OpenApiRoute(String method, String path) {
  /** Formats this route as {@code "<METHOD> <path>"}. */
  public String format() {
    return method + " " + path;
  }
}
