package org.larpconnect.tayt.api.auth;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.google.errorprone.annotations.Immutable;
import java.net.URI;

/**
 * Immutable RFC 9457 {@code application/problem+json} payload matching the closed {@code
 * ProblemDetail} schema in {@code openapi.json}, with {@code instance} set explicitly per Spring
 * Framework 7.1+ conventions.
 *
 * @param type URI reference identifying the problem type
 * @param title short, human-readable summary of the problem type
 * @param status HTTP status code in the {@code 400..599} range
 * @param detail human-readable explanation specific to this occurrence
 * @param instance URI reference identifying the specific occurrence (request path)
 */
@Immutable
@JsonPropertyOrder({"type", "title", "status", "detail", "instance"})
public record AuthProblemResponse(URI type, String title, int status, String detail, URI instance) {
  /** Validates RFC 9457 status range and required non-blank OpenAPI fields. */
  public AuthProblemResponse {
    if (status < 400 || status > 599) {
      throw new IllegalArgumentException("Problem status must be between 400 and 599: " + status);
    }
    if (type.toString().isBlank()) {
      throw new IllegalArgumentException("Problem type must not be blank");
    }
    if (title.isBlank()) {
      throw new IllegalArgumentException("Problem title must not be blank");
    }
    if (detail.isBlank()) {
      throw new IllegalArgumentException("Problem detail must not be blank");
    }
    if (instance.toString().isBlank()) {
      throw new IllegalArgumentException("Problem instance must not be blank");
    }
  }
}
