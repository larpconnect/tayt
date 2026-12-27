package org.larpconnect.tayt.api.web;

import com.google.common.collect.ImmutableList;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URI;
import java.util.Enumeration;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.api.auth.AuthController;
import org.larpconnect.tayt.api.auth.AuthHttpSettings;
import org.larpconnect.tayt.api.auth.AuthProblemResponse;
import org.larpconnect.tayt.api.auth.SameOriginRequestValidator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Servlet filter ordered immediately after {@link ApiSecurityHeadersFilter} and {@link
 * ApiTraceIdFilter} that enforces pre-body same-origin request validation on mutating {@code POST}
 * and {@code PATCH} endpoints ({@code /api/auth/logout} and {@code /api/v1/*}), requires {@code
 * application/json} media type on mutating {@code /api/v1/*} payloads, and bounds mutating {@code
 * /api/v1/*} request bodies to {@code 32_768} bytes before Spring MVC reads {@code RequestBody}
 * streams.
 */
public final class ApiMutationGuardFilter extends OncePerRequestFilter implements Ordered {
  /**
   * Filter order executing after {@link ApiSecurityHeadersFilter#FILTER_ORDER} and {@link
   * ApiTraceIdFilter#FILTER_ORDER}, and before Spring Boot's {@code OrderedFormContentFilter}.
   */
  public static final int FILTER_ORDER = -19_980;

  private static final String SEC_FETCH_SITE_HEADER = "Sec-Fetch-Site";
  private static final String V1_ROOT_PATH = "/api/v1";
  private static final String V1_PREFIX_PATH = "/api/v1/";
  private static final String NO_STORE_CACHE_CONTROL = "no-store";
  private static final String UNSUPPORTED_MEDIA_TYPE_DETAIL =
      "Request Content-Type must be application/json.";
  private static final JsonMapper JSON_MAPPER = JsonMapper.builder().build();

  private final Logger guardLogger = LoggerFactory.getLogger(ApiMutationGuardFilter.class);
  private final SameOriginRequestValidator originValidator;
  private final long maxBodyBytes;

  private ApiMutationGuardFilter(SameOriginRequestValidator originValidator, long maxBodyBytes) {
    this.originValidator = originValidator;
    this.maxBodyBytes = maxBodyBytes;
  }

  /**
   * Creates an {@link ApiMutationGuardFilter} bound to {@code settings} and the default {@code
   * 32_768}-byte mutation payload limit.
   */
  public static ApiMutationGuardFilter create(AuthHttpSettings settings) {
    var validator = SameOriginRequestValidator.create(settings);
    return create(validator, ApiProblemSupport.MAX_MUTATION_BODY_BYTES);
  }

  static ApiMutationGuardFilter create(
      SameOriginRequestValidator originValidator, long maxBodyBytes) {
    return new ApiMutationGuardFilter(originValidator, maxBodyBytes);
  }

  @Override
  public int getOrder() {
    return FILTER_ORDER;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    var scope = classifyRequest(request);
    if (scope == MutationScope.SAME_ORIGIN_ONLY) {
      guardSameOriginOnly(request, response, filterChain);
    } else if (scope == MutationScope.SAME_ORIGIN_AND_BOUNDED_BODY) {
      guardSameOriginAndBody(request, response, filterChain);
    } else {
      filterChain.doFilter(request, response);
    }
  }

  private void guardSameOriginOnly(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    var rejection = findSameOriginRejection(request);
    if (rejection.isPresent()) {
      writeForbiddenProblem(request, response, rejection.orElseThrow());
      return;
    }
    filterChain.doFilter(request, response);
  }

  private void guardSameOriginAndBody(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    var rejection = findSameOriginRejection(request);
    if (rejection.isPresent()) {
      writeForbiddenProblem(request, response, rejection.orElseThrow());
      return;
    }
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

  private void writeForbiddenProblem(
      HttpServletRequest request, HttpServletResponse response, String detail) throws IOException {
    var instance = ApiProblemSupport.resolveSafeInstance(request);
    writeProblemResponse(response, HttpStatus.FORBIDDEN, detail, instance);
  }

  private void writeUnsupportedMediaTypeProblem(
      HttpServletRequest request, HttpServletResponse response) throws IOException {
    var instance = ApiProblemSupport.resolveSafeInstance(request);
    guardLogger.debug("event=api.request.client_error status=415 path={}", instance);
    writeProblemResponse(
        response, HttpStatus.UNSUPPORTED_MEDIA_TYPE, UNSUPPORTED_MEDIA_TYPE_DETAIL, instance);
  }

  private void writePayloadTooLargeProblem(HttpServletRequest request, HttpServletResponse response)
      throws IOException {
    var instance = ApiProblemSupport.resolveSafeInstance(request);
    guardLogger.warn("event=api.request.rejected reason=payload_too_large path={}", instance);
    writeProblemResponse(
        response,
        HttpStatus.CONTENT_TOO_LARGE,
        ApiProblemSupport.PAYLOAD_TOO_LARGE_DETAIL,
        instance);
  }

  private Optional<String> findSameOriginRejection(HttpServletRequest request) {
    var originHeaders = extractHeaderValues(request, HttpHeaders.ORIGIN);
    var secFetchSiteHeaders = extractHeaderValues(request, SEC_FETCH_SITE_HEADER);
    return originValidator.routeHeaders(
        originHeaders, secFetchSiteHeaders, Optional::empty, Optional::of);
  }

  private static void writeProblemResponse(
      HttpServletResponse response, HttpStatus status, String detail, URI instance)
      throws IOException {
    response.setStatus(status.value());
    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    response.setHeader(HttpHeaders.CACHE_CONTROL, NO_STORE_CACHE_CONTROL);
    var payload =
        new AuthProblemResponse(
            ApiProblemSupport.ABOUT_BLANK_TYPE,
            status.getReasonPhrase(),
            status.value(),
            detail,
            instance);
    JSON_MAPPER.writeValue(response.getOutputStream(), payload);
  }

  private static MutationScope classifyRequest(HttpServletRequest request) {
    if (!isMutatingMethod(request.getMethod())) {
      return MutationScope.UNCONSTRAINED;
    }
    var normalizedPath = ApiProblemSupport.normalizeGuardPath(request);
    if (AuthController.LOGOUT_PATH.equals(normalizedPath)) {
      return MutationScope.SAME_ORIGIN_ONLY;
    }
    if (V1_ROOT_PATH.equals(normalizedPath) || normalizedPath.startsWith(V1_PREFIX_PATH)) {
      return MutationScope.SAME_ORIGIN_AND_BOUNDED_BODY;
    }
    return MutationScope.UNCONSTRAINED;
  }

  private static boolean isMutatingMethod(@Nullable String method) {
    return "POST".equalsIgnoreCase(method) || "PATCH".equalsIgnoreCase(method);
  }

  private static boolean hasSingleJsonContentType(HttpServletRequest request) {
    if (extractHeaderValues(request, HttpHeaders.CONTENT_TYPE).size() > 1) {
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
    for (var rawLength : extractHeaderValues(request, HttpHeaders.CONTENT_LENGTH)) {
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

  private static ImmutableList<String> extractHeaderValues(
      HttpServletRequest request, String headerName) {
    @Nullable Enumeration<String> values = request.getHeaders(headerName);
    if (values == null || !values.hasMoreElements()) {
      return ImmutableList.of();
    }
    var builder = ImmutableList.<String>builder();
    while (values.hasMoreElements()) {
      @Nullable String value = values.nextElement();
      if (value != null) {
        builder.add(value);
      }
    }
    return builder.build();
  }

  private enum MutationScope {
    UNCONSTRAINED,
    SAME_ORIGIN_ONLY,
    SAME_ORIGIN_AND_BOUNDED_BODY
  }
}
