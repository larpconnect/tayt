package org.larpconnect.tayt.api.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

final class ApiTraceIdFilterTest {
  private static final String VALID_TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

  @AfterEach
  void clearMdc() {
    MDC.clear();
  }

  @Test
  void validateTraceId_valid32LowercaseHex_returnsValue() {
    assertThat(ApiTraceIdFilter.validateTraceId(VALID_TRACE_ID)).contains(VALID_TRACE_ID);
  }

  @Test
  void validateTraceId_nullValue_returnsEmpty() {
    assertThat(ApiTraceIdFilter.validateTraceId(null)).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "   ",
        "4bf92f3577b34da6a3ce929d0e0e473",
        "4bf92f3577b34da6a3ce929d0e0e47360",
        "4BF92F3577B34DA6A3CE929D0E0E4736",
        "4bf92f3577b34da6a3ce929d0e0e473g",
        " 4bf92f3577b34da6a3ce929d0e0e4736",
        "4bf92f3577b34da6a3ce929d0e0e4736\n",
        "00000000000000000000000000000000"
      })
  void validateTraceId_malformedOrAllZeroValue_returnsEmpty(String candidate) {
    assertThat(ApiTraceIdFilter.validateTraceId(candidate)).isEmpty();
  }

  @Test
  void doFilter_validMdcTraceId_setsHeaderBeforeAndAfterDownstreamDispatch()
      throws ServletException, IOException {
    MDC.put(ApiTraceIdFilter.MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    var filter = ApiTraceIdFilter.create();
    var request = new MockHttpServletRequest("GET", "/healthz");
    var response = new MockHttpServletResponse();
    var observedDuringChain = new AtomicReference<@Nullable String>();
    FilterChain chain =
        (req, res) ->
            observedDuringChain.set(
                ((HttpServletResponse) res).getHeader(ApiTraceIdFilter.X_TRACE_ID));

    filter.doFilter(request, response, chain);

    assertThat(observedDuringChain.get()).isEqualTo(VALID_TRACE_ID);
    assertThat(response.getHeader(ApiTraceIdFilter.X_TRACE_ID)).isEqualTo(VALID_TRACE_ID);
  }

  @Test
  void doFilter_downstreamResetsUncommittedResponse_reappliesTraceIdHeader()
      throws ServletException, IOException {
    MDC.put(ApiTraceIdFilter.MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    var filter = ApiTraceIdFilter.create();
    var request = new MockHttpServletRequest("GET", "/api/auth/session");
    var response = new MockHttpServletResponse();
    FilterChain chain = (req, res) -> res.reset();

    filter.doFilter(request, response, chain);

    assertThat(response.isCommitted()).isFalse();
    assertThat(response.getHeader(ApiTraceIdFilter.X_TRACE_ID)).isEqualTo(VALID_TRACE_ID);
  }

  @Test
  void doFilter_downstreamResetsAndThrows_reappliesTraceIdHeader() {
    MDC.put(ApiTraceIdFilter.MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    var filter = ApiTraceIdFilter.create();
    var request = new MockHttpServletRequest("GET", "/api/auth/session");
    var response = new MockHttpServletResponse();
    FilterChain chain =
        (req, res) -> {
          res.reset();
          throw new ServletException("simulated downstream failure");
        };

    assertThatThrownBy(() -> filter.doFilter(request, response, chain))
        .isInstanceOf(ServletException.class)
        .hasMessage("simulated downstream failure");
    assertThat(response.isCommitted()).isFalse();
    assertThat(response.getHeader(ApiTraceIdFilter.X_TRACE_ID)).isEqualTo(VALID_TRACE_ID);
  }

  @Test
  void doFilter_downstreamCommitsResponse_preservesHeaderWithoutError()
      throws ServletException, IOException {
    MDC.put(ApiTraceIdFilter.MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    var filter = ApiTraceIdFilter.create();
    var request = new MockHttpServletRequest("GET", "/healthz");
    var response = new MockHttpServletResponse();
    FilterChain chain = (req, res) -> res.flushBuffer();

    filter.doFilter(request, response, chain);

    assertThat(response.isCommitted()).isTrue();
    assertThat(response.getHeader(ApiTraceIdFilter.X_TRACE_ID)).isEqualTo(VALID_TRACE_ID);
  }

  @Test
  void doFilter_absentMdcTraceId_omitsHeader() throws ServletException, IOException {
    var filter = ApiTraceIdFilter.create();
    var request = new MockHttpServletRequest("GET", "/healthz");
    var response = new MockHttpServletResponse();
    var chain = new MockFilterChain();

    filter.doFilter(request, response, chain);

    assertThat(response.getHeader(ApiTraceIdFilter.X_TRACE_ID)).isNull();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "   ",
        "4bf92f3577b34da6a3ce929d0e0e473",
        "4bf92f3577b34da6a3ce929d0e0e47360",
        "4BF92F3577B34DA6A3CE929D0E0E4736",
        "4bf92f3577b34da6a3ce929d0e0e473z",
        "00000000000000000000000000000000"
      })
  void doFilter_invalidMdcTraceId_omitsHeader(String invalidTraceId)
      throws ServletException, IOException {
    MDC.put(ApiTraceIdFilter.MDC_TRACE_ID_KEY, invalidTraceId);
    var filter = ApiTraceIdFilter.create();
    var request = new MockHttpServletRequest("GET", "/api/auth/session");
    var response = new MockHttpServletResponse();
    var chain = new MockFilterChain();

    filter.doFilter(request, response, chain);

    assertThat(response.getHeader(ApiTraceIdFilter.X_TRACE_ID)).isNull();
  }

  @Test
  void shouldNotFilterErrorDispatch_byDefault_returnsFalse() {
    var filter = ApiTraceIdFilter.create();

    assertThat(filter.shouldNotFilterErrorDispatch()).isFalse();
  }

  @Test
  void doFilter_errorDispatchWithValidMdcTraceId_setsTraceIdHeader()
      throws ServletException, IOException {
    MDC.put(ApiTraceIdFilter.MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    var filter = ApiTraceIdFilter.create();
    var request = new MockHttpServletRequest("GET", "/error");
    request.setDispatcherType(DispatcherType.ERROR);
    var response = new MockHttpServletResponse();
    var chain = new MockFilterChain();

    filter.doFilter(request, response, chain);

    assertThat(response.getHeader(ApiTraceIdFilter.X_TRACE_ID)).isEqualTo(VALID_TRACE_ID);
  }
}
