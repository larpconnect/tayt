package org.larpconnect.tayt.api.auth;

import static com.google.common.base.Preconditions.checkArgument;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.google.errorprone.annotations.Immutable;
import java.net.URI;
import org.larpconnect.tayt.common.text.ControlCharacters;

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
  /** Canonical RFC 9457 default problem type URI ({@code about:blank}). */
  public static final URI ABOUT_BLANK_TYPE = URI.create("about:blank");

  /** Maximum permitted length for RFC 9457 {@code detail} strings. */
  public static final int MAX_DETAIL_LENGTH = 1024;

  private static final int MAX_TYPE_LENGTH = 256;
  private static final int MAX_TITLE_LENGTH = 128;
  private static final int MAX_INSTANCE_LENGTH = 256;

  /** Validates RFC 9457 status range, max lengths, and control-character hygiene. */
  public AuthProblemResponse {
    checkArgument(
        status >= 400 && status <= 599, "Problem status must be between 400 and 599: %s", status);
    requireSafeText("Problem type", type.toString(), MAX_TYPE_LENGTH);
    requireSafeText("Problem title", title, MAX_TITLE_LENGTH);
    requireSafeText("Problem detail", detail, MAX_DETAIL_LENGTH);
    requireSafeText("Problem instance", instance.toString(), MAX_INSTANCE_LENGTH);
  }

  private static void requireSafeText(String label, String value, int maxLength) {
    checkArgument(
        !value.isBlank()
            && value.length() <= maxLength
            && !ControlCharacters.containsControlChar(value),
        "%s must be non-blank, at most %s chars, without control chars",
        label,
        maxLength);
  }
}
