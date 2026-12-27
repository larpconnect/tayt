package org.larpconnect.tayt.server.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.larpconnect.tayt.api.web.ApiProblemSupport;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;

/**
 * Writes OpenAPI-conformant RFC 9457 {@code application/problem+json} responses directly from
 * Spring Security filters, entry points, and failure handlers with {@code Cache-Control: no-store}
 * and taint-free {@code instance} URIs.
 */
final class SecurityProblemWriter {
  static final String BUSY_DETAIL = "Service is temporarily busy; please retry";
  static final String RETRY_AFTER_SECONDS = "1";

  private SecurityProblemWriter() {}

  /** Writes a closed RFC 9457 {@code application/problem+json} response for {@code status}. */
  static void writeProblem(
      HttpServletRequest request, HttpServletResponse response, HttpStatus status, String detail)
      throws IOException {
    var instance = ApiProblemSupport.resolveSafeInstance(request);
    ApiProblemSupport.writeProblemResponse(response, status, detail, instance);
  }

  /** Writes an HTTP 503 {@code application/problem+json} concurrency rejection with Retry-After. */
  static void writeBusyProblem(HttpServletRequest request, HttpServletResponse response)
      throws IOException {
    response.setHeader(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS);
    writeProblem(request, response, HttpStatus.SERVICE_UNAVAILABLE, BUSY_DETAIL);
  }
}
