package org.larpconnect.tayt.api.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.ServletRequest;
import java.io.IOException;
import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.api.auth.AuthHttpSettings;
import org.larpconnect.tayt.api.auth.SameOriginRequestValidator;
import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.DelegatingServletInputStream;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

final class ApiMutationGuardFilterTest {
  private static final String VALID_TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
  private static final AuthHttpSettings HTTP_SETTINGS =
      new AuthHttpSettings(
          URI.create("http://localhost:8080"),
          "tayt_session",
          Duration.ofHours(24),
          "tayt_oauth_state");

  private final ApiMutationGuardFilter filter = ApiMutationGuardFilter.create(HTTP_SETTINGS);

  @AfterEach
  void clearMdc() {
    MDC.clear();
  }

  @Test
  void getOrder_relativeToSecurityAndTraceFilters_runsAfterBoth() {
    var securityFilter = ApiSecurityHeadersFilter.create();
    var traceFilter = ApiTraceIdFilter.create();

    assertThat(securityFilter.getOrder()).isLessThan(traceFilter.getOrder());
    assertThat(traceFilter.getOrder()).isLessThan(filter.getOrder());
  }

  @Test
  void doFilter_nonMutatingOrNonGuardedRoutes_passesUnwrappedRequestThrough()
      throws ServletException, IOException {
    var getProfile = new MockHttpServletRequest("GET", "/api/v1/users/me/profile");
    var forwardedGet = new AtomicReference<@Nullable ServletRequest>();
    filter.doFilter(getProfile, new MockHttpServletResponse(), (req, res) -> forwardedGet.set(req));

    var postOther = new MockHttpServletRequest("POST", "/other/endpoint");
    var forwardedPost = new AtomicReference<@Nullable ServletRequest>();
    filter.doFilter(postOther, new MockHttpServletResponse(), (req, res) -> forwardedPost.set(req));

    assertThat(forwardedGet.get()).isSameAs(getProfile);
    assertThat(forwardedPost.get()).isSameAs(postOther);
  }

  @Test
  void doFilter_crossOriginPatchOnV1_rejects403WithSecurityAndTraceHeadersWithoutReadingStream()
      throws ServletException, IOException {
    MDC.put(ApiTraceIdFilter.MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    var request = new UnreadableStreamRequest("PATCH", "/api/v1/users/me/profile");
    request.addHeader(HttpHeaders.ORIGIN, "https://attacker.example");
    request.addHeader("Sec-Fetch-Site", "cross-site");
    var response = new MockHttpServletResponse();
    var downstreamInvoked = new AtomicBoolean(false);

    runOrderedFilterPipeline(request, response, (req, res) -> downstreamInvoked.set(true));

    assertThat(downstreamInvoked.get()).isFalse();
    assertThat(response.getStatus()).isEqualTo(403);
    assertThat(response.getContentType()).isEqualTo("application/problem+json");
    assertThat(response.getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
    assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
    assertThat(response.getHeader(ApiTraceIdFilter.X_TRACE_ID)).isEqualTo(VALID_TRACE_ID);
    assertThat(response.getContentAsString(StandardCharsets.UTF_8))
        .contains("\"status\":403")
        .contains("\"instance\":\"/api/v1/users/me/profile\"");
  }

  @Test
  void doFilter_matrixParamOrDotSegmentBypassOnLogout_stillEnforcesSameOrigin403()
      throws ServletException, IOException {
    var matrixLogout = new MockHttpServletRequest("POST", "/api/auth/logout;jsessionid=xyz");
    matrixLogout.addHeader("Sec-Fetch-Site", "none");
    var res1 = new MockHttpServletResponse();
    filter.doFilter(matrixLogout, res1, new MockFilterChain());

    var dotSegmentV1 =
        new MockHttpServletRequest("POST", "/ctx/api/other/../v1/users/me:completeOnboarding");
    dotSegmentV1.setContextPath("/ctx");
    dotSegmentV1.addHeader(HttpHeaders.ORIGIN, "http://localhost:8080");
    dotSegmentV1.addHeader(HttpHeaders.ORIGIN, "http://localhost:8080");
    var res2 = new MockHttpServletResponse();
    filter.doFilter(dotSegmentV1, res2, new MockFilterChain());

    assertThat(res1.getStatus()).isEqualTo(403);
    assertThat(res2.getStatus()).isEqualTo(403);
  }

  @Test
  void doFilter_missingMalformedOrDuplicateContentType_rejects415BeforeOpeningInputStream()
      throws ServletException, IOException {
    MDC.put(ApiTraceIdFilter.MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    var missingTypeReq = new UnreadableStreamRequest("PATCH", "/api/v1/users/me/profile");
    var resMissing = new MockHttpServletResponse();
    runOrderedFilterPipeline(missingTypeReq, resMissing, new MockFilterChain());

    var malformedTypeReq = new UnreadableStreamRequest("PATCH", "/api/v1/users/me/profile");
    malformedTypeReq.setContentType("not/a/valid/media-type");
    var resMalformed = new MockHttpServletResponse();
    runOrderedFilterPipeline(malformedTypeReq, resMalformed, new MockFilterChain());

    var duplicateTypeReq =
        new UnreadableStreamRequest("POST", "/api/v1/users/me:completeOnboarding");
    duplicateTypeReq.setContentType(MediaType.APPLICATION_JSON_VALUE);
    duplicateTypeReq.addHeader(HttpHeaders.CONTENT_TYPE, MediaType.TEXT_PLAIN_VALUE);
    var resDuplicate = new MockHttpServletResponse();
    runOrderedFilterPipeline(duplicateTypeReq, resDuplicate, new MockFilterChain());

    assertThat(resMissing.getStatus()).isEqualTo(415);
    assertThat(resMissing.getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
    assertThat(resMissing.getHeader(ApiTraceIdFilter.X_TRACE_ID)).isEqualTo(VALID_TRACE_ID);
    assertThat(resMalformed.getStatus()).isEqualTo(415);
    assertThat(resDuplicate.getStatus()).isEqualTo(415);
  }

  @Test
  void doFilter_oversizedContentLengthOrOverflowDigits_rejects413BeforeOpeningInputStream()
      throws ServletException, IOException {
    MDC.put(ApiTraceIdFilter.MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    var oversizedHeaderReq = new UnreadableStreamRequest("PATCH", "/api/v1/users/me/profile");
    oversizedHeaderReq.addHeader(HttpHeaders.CONTENT_LENGTH, "32769");
    var res1 = new MockHttpServletResponse();
    runOrderedFilterPipeline(oversizedHeaderReq, res1, new MockFilterChain());

    var overflowHeaderReq =
        new UnreadableStreamRequest("POST", "/api/v1/users/me:completeOnboarding");
    overflowHeaderReq.addHeader(HttpHeaders.CONTENT_LENGTH, "99999999999999999999999999");
    var res2 = new MockHttpServletResponse();
    runOrderedFilterPipeline(overflowHeaderReq, res2, new MockFilterChain());

    assertThat(res1.getStatus()).isEqualTo(413);
    assertThat(res1.getHeader(ApiTraceIdFilter.X_TRACE_ID)).isEqualTo(VALID_TRACE_ID);
    assertThat(res1.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
    assertThat(res1.getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
    assertThat(res2.getStatus()).isEqualTo(413);
  }

  @Test
  void doFilter_exact32768ByteBody_allowsDownstreamReadCompletely()
      throws ServletException, IOException {
    var payload = "a".repeat(32_768).getBytes(StandardCharsets.UTF_8);
    var request = new MockHttpServletRequest("PATCH", "/api/v1/users/me/profile");
    request.setContentType(MediaType.APPLICATION_JSON_VALUE);
    request.setContent(payload);
    var response = new MockHttpServletResponse();
    var bytesRead = new AtomicInteger();

    filter.doFilter(
        request, response, (req, res) -> bytesRead.set(req.getInputStream().readAllBytes().length));

    assertThat(bytesRead.get()).isEqualTo(32_768);
  }

  @Test
  void doFilter_preServletFilterExceedsBoundedStream_convertsPayloadTooLargeTo413()
      throws ServletException, IOException {
    var smallLimitFilter =
        ApiMutationGuardFilter.create(
            SameOriginRequestValidator.createForOrigin("http://localhost:8080"), 8L);
    var chunked = new UnknownLengthRequest("PATCH", "/api/v1/users/me/profile", "0123456789");
    var response1 = new MockHttpServletResponse();
    smallLimitFilter.doFilter(
        chunked, response1, (req, res) -> req.getInputStream().readAllBytes());

    var chunkedWrapped =
        new UnknownLengthRequest("PATCH", "/api/v1/users/me/profile", "0123456789");
    var response2 = new MockHttpServletResponse();
    smallLimitFilter.doFilter(
        chunkedWrapped,
        response2,
        (req, res) -> {
          try {
            req.getInputStream().readAllBytes();
          } catch (PayloadTooLargeException ex) {
            throw new ServletException("wrapped", ex);
          }
        });

    assertThat(response1.getStatus()).isEqualTo(413);
    assertThat(response2.getStatus()).isEqualTo(413);
  }

  @Test
  void boundedBodyRequest_singleByteSkipAndReaderBoundaries_enforcesCapAndServletContract()
      throws IOException {
    var base = new MockHttpServletRequest("PATCH", "/api/v1/users/me/profile");
    base.setContent("abcdef".getBytes(StandardCharsets.UTF_8));
    var wrapped = BoundedBodyHttpServletRequest.wrap(base, 4L);
    var stream = wrapped.getInputStream();

    assertThat(wrapped.getInputStream()).isSameAs(stream);
    assertThatThrownBy(wrapped::getReader).isInstanceOf(IllegalStateException.class);
    assertThat(stream.read()).isEqualTo('a');
    assertThat(stream.read(new byte[4], 0, 0)).isZero();
    assertThat(stream.skip(0L)).isZero();
    assertThat(stream.skip(3L)).isEqualTo(3L);
    assertThat(stream.isReady()).isTrue();
    assertThat(stream.isFinished()).isFalse();
    assertThat(stream.available()).isGreaterThanOrEqualTo(0);
    assertThatThrownBy(stream::read)
        .isInstanceOf(PayloadTooLargeException.class)
        .extracting(ex -> ((PayloadTooLargeException) ex).maxBytes())
        .isEqualTo(4L);
    stream.close();
  }

  @Test
  void boundedBodyRequest_getReaderAndCharsetHandling_enforcesByteLimitAndRejectsInvalidEncoding()
      throws IOException {
    var readerBase = new MockHttpServletRequest("PATCH", "/api/v1/users/me/profile");
    readerBase.setCharacterEncoding("UTF-8");
    readerBase.setContent("hello-world".getBytes(StandardCharsets.UTF_8));
    var wrappedReader = BoundedBodyHttpServletRequest.wrap(readerBase, 5L);
    var reader = wrappedReader.getReader();

    assertThat(wrappedReader.getReader()).isSameAs(reader);
    assertThatThrownBy(wrappedReader::getInputStream).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> assertThat(reader.read(new char[16], 0, 16)).isPositive())
        .isInstanceOf(PayloadTooLargeException.class);

    var badEncodingReq = new MockHttpServletRequest("PATCH", "/api/v1/users/me/profile");
    badEncodingReq.setCharacterEncoding("not-a-valid-charset-name");
    var wrappedBadCharset = BoundedBodyHttpServletRequest.wrap(badEncodingReq, 16L);
    assertThatThrownBy(wrappedBadCharset::getReader)
        .isInstanceOf(UnsupportedEncodingException.class);
  }

  private void runOrderedFilterPipeline(
      MockHttpServletRequest request, MockHttpServletResponse response, FilterChain terminal)
      throws ServletException, IOException {
    var securityFilter = ApiSecurityHeadersFilter.create();
    var traceFilter = ApiTraceIdFilter.create();
    securityFilter.doFilter(
        request,
        response,
        (req1, res1) ->
            traceFilter.doFilter(
                req1, res1, (req2, res2) -> filter.doFilter(req2, res2, terminal)));
  }

  private static final class UnreadableStreamRequest extends MockHttpServletRequest {
    UnreadableStreamRequest(String method, String requestUri) {
      super(method, requestUri);
    }

    @Override
    public ServletInputStream getInputStream() {
      throw new AssertionError("Request InputStream must not be opened before pre-body rejection");
    }
  }

  private static final class UnknownLengthRequest extends MockHttpServletRequest {
    UnknownLengthRequest(String method, String requestUri, String body) {
      super(method, requestUri);
      setContentType(MediaType.APPLICATION_JSON_VALUE);
      setContent(body.getBytes(StandardCharsets.UTF_8));
    }

    @Override
    public int getContentLength() {
      return -1;
    }

    @Override
    public long getContentLengthLong() {
      return -1L;
    }

    @Override
    public ServletInputStream getInputStream() {
      return new DelegatingServletInputStream(super.getInputStream());
    }
  }
}
