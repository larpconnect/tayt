package org.larpconnect.tayt.api.web;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Optional;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Servlet filter echoing a validated 32-character lowercase hexadecimal SLF4J MDC {@code traceId}
 * onto the {@code X-Trace-Id} HTTP response header for both normal and error dispatches.
 */
public final class ApiTraceIdFilter extends OncePerRequestFilter implements Ordered {
  /**
   * Filter order executing after {@link ApiSecurityHeadersFilter#FILTER_ORDER} and before {@link
   * ApiMutationGuardFilter#FILTER_ORDER}.
   */
  public static final int FILTER_ORDER = -19_990;

  static final String X_TRACE_ID = "X-Trace-Id";
  static final String MDC_TRACE_ID_KEY = "traceId";

  private static final String ALL_ZERO_TRACE_ID = "00000000000000000000000000000000";
  private static final Pattern VALID_TRACE_ID = Pattern.compile("\\A[0-9a-f]{32}\\z");

  private ApiTraceIdFilter() {}

  /** Creates a new {@link ApiTraceIdFilter}. */
  public static ApiTraceIdFilter create() {
    return new ApiTraceIdFilter();
  }

  @Override
  public int getOrder() {
    return FILTER_ORDER;
  }

  @Override
  protected boolean shouldNotFilterErrorDispatch() {
    return false;
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    var traceId = validateTraceId(readMdcTraceId()).orElse(null);
    applyTraceIdHeader(response, traceId);
    try {
      filterChain.doFilter(request, response);
    } finally {
      ensureTraceIdHeader(response, traceId);
    }
  }

  static Optional<String> validateTraceId(@Nullable String rawTraceId) {
    if (rawTraceId == null
        || ALL_ZERO_TRACE_ID.equals(rawTraceId)
        || !VALID_TRACE_ID.matcher(rawTraceId).matches()) {
      return Optional.empty();
    }
    return Optional.of(rawTraceId);
  }

  private static @Nullable String readMdcTraceId() {
    return MDC.get(MDC_TRACE_ID_KEY);
  }

  private static void applyTraceIdHeader(HttpServletResponse response, @Nullable String traceId) {
    if (traceId != null) {
      response.setHeader(X_TRACE_ID, traceId);
    }
  }

  private static void ensureTraceIdHeader(HttpServletResponse response, @Nullable String traceId) {
    if (traceId == null || response.isCommitted() || response.containsHeader(X_TRACE_ID)) {
      return;
    }
    response.setHeader(X_TRACE_ID, traceId);
  }
}
