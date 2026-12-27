package org.larpconnect.tayt.api.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Servlet filter ordered after Spring Security's {@code SecurityFilterChain} ({@code -100}) and
 * before Spring MVC reads {@code @RequestBody} streams. Requires {@code application/json} media
 * type ({@code 415}) and bounds request bodies to {@code 32_768} bytes ({@code 413}) on mutating
 * {@code POST} and {@code PATCH} requests under {@code /api/v1/*}.
 *
 * <p>Same-origin ({@code Origin} / {@code Sec-Fetch-Site}) and SPA CSRF ({@code XSRF-TOKEN} /
 * {@code X-XSRF-TOKEN}) enforcement occur earlier inside {@code :server}'s {@code
 * SecurityFilterChain}.
 */
public final class ApiMutationGuardFilter extends OncePerRequestFilter implements Ordered {
  /**
   * Filter order executing after {@link ApiSecurityHeadersFilter#FILTER_ORDER}, {@link
   * ApiTraceIdFilter#FILTER_ORDER}, and Spring Security's filter chain ({@code -100}), and before
   * {@code DispatcherServlet}.
   */
  public static final int FILTER_ORDER = 0;

  private static final String V1_ROOT_PATH = "/api/v1";
  private static final String V1_PREFIX_PATH = "/api/v1/";
  private static final String INVALID_PATH_DETAIL = "Invalid request path.";
  private static final String UNSUPPORTED_MEDIA_TYPE_DETAIL =
      "Request Content-Type must be application/json.";

  private final Logger guardLogger = LoggerFactory.getLogger(ApiMutationGuardFilter.class);
  private final long maxBodyBytes;

  private ApiMutationGuardFilter(long maxBodyBytes) {
    this.maxBodyBytes = maxBodyBytes;
  }

  /** Creates an {@link ApiMutationGuardFilter} with the default {@code 32_768}-byte limit. */
  public static ApiMutationGuardFilter create() {
    return create(ApiProblemSupport.MAX_MUTATION_BODY_BYTES);
  }

  static ApiMutationGuardFilter create(long maxBodyBytes) {
    return new ApiMutationGuardFilter(maxBodyBytes);
  }

  @Override
  public int getOrder() {
    return FILTER_ORDER;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    boolean guardRequired;
    try {
      guardRequired = requiresBoundedJsonBody(request);
    } catch (InvalidRequestPathException ex) {
      writeInvalidPathProblem(request, response);
      return;
    }
    if (guardRequired) {
      guardJsonBody(request, response, filterChain);
    } else {
      filterChain.doFilter(request, response);
    }
  }

  private void guardJsonBody(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    if (isDeclaredContentTooLarge(request, maxBodyBytes)) {
      writePayloadTooLargeProblem(request, response);
      return;
    }
    if (!hasSingleJsonContentType(request)) {
      writeUnsupportedMediaTypeProblem(request, response);
      return;
    }
    var boundedRequest = BoundedBodyHttpServletRequest.wrap(request, maxBodyBytes);
    proceedWithBoundedBody(boundedRequest, response, filterChain);
  }

  private void proceedWithBoundedBody(
      HttpServletRequest boundedRequest, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    try {
      filterChain.doFilter(boundedRequest, response);
    } catch (PayloadTooLargeException ex) {
      writePayloadTooLargeIfUncommitted(boundedRequest, response);
    } catch (ServletException | IOException | RuntimeException ex) {
      if (!ApiProblemSupport.hasPayloadTooLargeCause(ex) || response.isCommitted()) {
        throw ex;
      }
      writePayloadTooLargeProblem(boundedRequest, response);
    }
  }

  private void writePayloadTooLargeIfUncommitted(
      HttpServletRequest request, HttpServletResponse response) throws IOException {
    if (!response.isCommitted()) {
      writePayloadTooLargeProblem(request, response);
    }
  }

  private void writeInvalidPathProblem(HttpServletRequest request, HttpServletResponse response)
      throws IOException {
    var instance = ApiProblemSupport.resolveSafeInstance(request);
    guardLogger.debug("event=api.request.client_error status=400 path={}", instance);
    ApiProblemSupport.writeProblemResponse(
        response, HttpStatus.BAD_REQUEST, INVALID_PATH_DETAIL, instance);
  }

  private void writeUnsupportedMediaTypeProblem(
      HttpServletRequest request, HttpServletResponse response) throws IOException {
    var instance = ApiProblemSupport.resolveSafeInstance(request);
    guardLogger.debug("event=api.request.client_error status=415 path={}", instance);
    ApiProblemSupport.writeProblemResponse(
        response, HttpStatus.UNSUPPORTED_MEDIA_TYPE, UNSUPPORTED_MEDIA_TYPE_DETAIL, instance);
  }

  private void writePayloadTooLargeProblem(HttpServletRequest request, HttpServletResponse response)
      throws IOException {
    var instance = ApiProblemSupport.resolveSafeInstance(request);
    guardLogger.warn("event=api.request.rejected reason=payload_too_large path={}", instance);
    ApiProblemSupport.writeProblemResponse(
        response,
        HttpStatus.CONTENT_TOO_LARGE,
        ApiProblemSupport.PAYLOAD_TOO_LARGE_DETAIL,
        instance);
  }

  private static boolean requiresBoundedJsonBody(HttpServletRequest request) {
    if (!isMutatingMethod(request.getMethod())) {
      return false;
    }
    var normalizedPath = ApiProblemSupport.normalizeGuardPath(request);
    return V1_ROOT_PATH.equals(normalizedPath) || normalizedPath.startsWith(V1_PREFIX_PATH);
  }

  private static boolean isMutatingMethod(@Nullable String method) {
    return "POST".equalsIgnoreCase(method) || "PATCH".equalsIgnoreCase(method);
  }

  private static boolean hasSingleJsonContentType(HttpServletRequest request) {
    if (ApiProblemSupport.extractHeaderValues(request, HttpHeaders.CONTENT_TYPE).size() > 1) {
      return false;
    }
    var rawContentType = request.getContentType();
    if (rawContentType == null || rawContentType.isBlank()) {
      return false;
    }
    try {
      var parsed = MediaType.parseMediaType(rawContentType);
      return MediaType.APPLICATION_JSON.equalsTypeAndSubtype(parsed);
    } catch (InvalidMediaTypeException ex) {
      return false;
    }
  }

  private static boolean isDeclaredContentTooLarge(HttpServletRequest request, long maxBytes) {
    if (request.getContentLengthLong() > maxBytes) {
      return true;
    }
    for (var rawLength :
        ApiProblemSupport.extractHeaderValues(request, HttpHeaders.CONTENT_LENGTH)) {
      if (parseDeclaredLength(rawLength) > maxBytes) {
        return true;
      }
    }
    return false;
  }

  private static long parseDeclaredLength(String rawHeader) {
    var trimmed = rawHeader.trim();
    if (trimmed.isEmpty()) {
      return -1L;
    }
    try {
      return Long.parseLong(trimmed);
    } catch (NumberFormatException ex) {
      return isUnsignedDigits(trimmed) ? Long.MAX_VALUE : -1L;
    }
  }

  private static boolean isUnsignedDigits(String value) {
    for (var index = 0; index < value.length(); index++) {
      var ch = value.charAt(index);
      if (ch < '0' || ch > '9') {
        return false;
      }
    }
    return true;
  }
}
