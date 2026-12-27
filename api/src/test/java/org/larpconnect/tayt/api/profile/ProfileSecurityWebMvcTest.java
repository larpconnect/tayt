package org.larpconnect.tayt.api.profile;

import static com.google.common.collect.ImmutableMap.toImmutableMap;
import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import java.nio.charset.StandardCharsets;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.larpconnect.tayt.api.ApiModuleConfiguration;
import org.larpconnect.tayt.api.auth.AuthService;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.availability.ApplicationAvailabilityBean;
import org.springframework.boot.health.registry.DefaultHealthContributorRegistry;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

@WebMvcTest
@AutoConfigureRestTestClient
@ContextConfiguration(classes = ProfileSecurityWebMvcTest.SliceConfiguration.class)
final class ProfileSecurityWebMvcTest {
  private static final String MDC_TRACE_ID_KEY = "traceId";
  private static final String X_TRACE_ID = "X-Trace-Id";
  private static final String VALID_TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
  private static final String PROFILE_ME_URI = "/api/v1/users/me/profile";
  private static final String ONBOARDING_ME_URI = "/api/v1/users/me:completeOnboarding";

  private final RestTestClient restTestClient;
  private final MockMvc mockMvc;
  private final RecordingProfileService profileService;
  private final OpenApiContractValidator contractValidator =
      OpenApiContractValidator.fromDefaultClasspath();

  @Autowired
  ProfileSecurityWebMvcTest(
      RestTestClient restTestClient, MockMvc mockMvc, RecordingProfileService profileService) {
    this.restTestClient = restTestClient;
    this.mockMvc = mockMvc;
    this.profileService = profileService;
  }

  @BeforeEach
  void reset() {
    MDC.clear();
    profileService.reset();
  }

  @AfterEach
  void clearMdc() {
    MDC.clear();
  }

  @ParameterizedTest
  @ValueSource(strings = {MediaType.TEXT_PLAIN_VALUE, MediaType.APPLICATION_FORM_URLENCODED_VALUE})
  void patchProfile_nonJsonContentType_returnsOpenApiValid415WithoutInvokingService(
      String rawMediaType) {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);

    var result =
        restTestClient
            .patch()
            .uri(PROFILE_ME_URI)
            .header(HttpHeaders.ORIGIN, "http://localhost:8080")
            .header("Sec-Fetch-Site", "same-origin")
            .contentType(MediaType.parseMediaType(rawMediaType))
            .body("displayName=Alice")
            .exchange()
            .expectBody()
            .returnResult();

    assertOpenApiWithTraceAndSecurityHeaders("PATCH", PROFILE_ME_URI, 415, result);
    assertThat(profileService.invocations).isZero();
  }

  @ParameterizedTest
  @ValueSource(strings = {MediaType.TEXT_PLAIN_VALUE, MediaType.APPLICATION_FORM_URLENCODED_VALUE})
  void completeOnboarding_nonJsonContentType_returnsOpenApiValid415WithoutInvokingService(
      String rawMediaType) {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);

    var result =
        restTestClient
            .post()
            .uri(ONBOARDING_ME_URI)
            .header(HttpHeaders.ORIGIN, "http://localhost:8080")
            .header("Sec-Fetch-Site", "same-origin")
            .contentType(MediaType.parseMediaType(rawMediaType))
            .body("displayName=Alice")
            .exchange()
            .expectBody()
            .returnResult();

    assertOpenApiWithTraceAndSecurityHeaders("POST", ONBOARDING_ME_URI, 415, result);
    assertThat(profileService.invocations).isZero();
  }

  @ParameterizedTest
  @ValueSource(strings = {"same-site", "none"})
  void patchProfile_disallowedSecFetchSite_rejects403BeforeReadingBodyOrInvokingService(
      String fetchSite) {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);

    var result =
        restTestClient
            .patch()
            .uri(PROFILE_ME_URI)
            .header(HttpHeaders.ORIGIN, "http://localhost:8080")
            .header("Sec-Fetch-Site", fetchSite)
            .contentType(MediaType.APPLICATION_JSON)
            .body("{{{unparseable-body-must-never-be-read")
            .exchange()
            .expectBody()
            .returnResult();

    assertOpenApiWithTraceAndSecurityHeaders("PATCH", PROFILE_ME_URI, 403, result);
    assertThat(profileService.invocations).isZero();
  }

  @ParameterizedTest
  @ValueSource(strings = {"same-site", "none"})
  void completeOnboarding_disallowedSecFetchSite_rejects403BeforeReadingBodyOrInvokingService(
      String fetchSite) {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);

    var result =
        restTestClient
            .post()
            .uri(ONBOARDING_ME_URI)
            .header(HttpHeaders.ORIGIN, "http://localhost:8080")
            .header("Sec-Fetch-Site", fetchSite)
            .contentType(MediaType.APPLICATION_JSON)
            .body("{{{unparseable-body-must-never-be-read")
            .exchange()
            .expectBody()
            .returnResult();

    assertOpenApiWithTraceAndSecurityHeaders("POST", ONBOARDING_ME_URI, 403, result);
    assertThat(profileService.invocations).isZero();
  }

  @Test
  void patchProfile_duplicateOriginHeaders_rejects403BeforeReadingBodyOrInvokingService() {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);

    var result =
        restTestClient
            .patch()
            .uri(PROFILE_ME_URI)
            .header(HttpHeaders.ORIGIN, "http://localhost:8080", "http://localhost:8080")
            .header("Sec-Fetch-Site", "same-origin")
            .contentType(MediaType.APPLICATION_JSON)
            .body("{{{unparseable-body")
            .exchange()
            .expectBody()
            .returnResult();

    assertOpenApiWithTraceAndSecurityHeaders("PATCH", PROFILE_ME_URI, 403, result);
    assertThat(profileService.invocations).isZero();
  }

  @Test
  void completeOnboarding_duplicateSecFetchSiteHeaders_rejects403BeforeReadingBody() {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);

    var result =
        restTestClient
            .post()
            .uri(ONBOARDING_ME_URI)
            .header(HttpHeaders.ORIGIN, "http://localhost:8080")
            .header("Sec-Fetch-Site", "same-origin", "same-origin")
            .contentType(MediaType.APPLICATION_JSON)
            .body("{{{unparseable-body")
            .exchange()
            .expectBody()
            .returnResult();

    assertOpenApiWithTraceAndSecurityHeaders("POST", ONBOARDING_ME_URI, 403, result);
    assertThat(profileService.invocations).isZero();
  }

  @Test
  void patchProfile_oversizedContentLength_returnsOpenApiValid413WithTraceAndSecurityHeaders() {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    var oversizedJson = "{\"background\":\"" + "a".repeat(33_000) + "\"}";

    var result =
        restTestClient
            .patch()
            .uri(PROFILE_ME_URI)
            .header(HttpHeaders.ORIGIN, "http://localhost:8080")
            .header("Sec-Fetch-Site", "same-origin")
            .contentType(MediaType.APPLICATION_JSON)
            .body(oversizedJson)
            .exchange()
            .expectBody()
            .returnResult();

    assertOpenApiWithTraceAndSecurityHeaders("PATCH", PROFILE_ME_URI, 413, result);
    assertThat(profileService.invocations).isZero();
  }

  @Test
  void completeOnboarding_oversizedContentLength_returnsOpenApiValid413WithHeaders() {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    var oversizedJson = "{\"profile\":{\"background\":\"" + "a".repeat(33_000) + "\"}}";

    var result =
        restTestClient
            .post()
            .uri(ONBOARDING_ME_URI)
            .header(HttpHeaders.ORIGIN, "http://localhost:8080")
            .header("Sec-Fetch-Site", "same-origin")
            .contentType(MediaType.APPLICATION_JSON)
            .body(oversizedJson)
            .exchange()
            .expectBody()
            .returnResult();

    assertOpenApiWithTraceAndSecurityHeaders("POST", ONBOARDING_ME_URI, 413, result);
    assertThat(profileService.invocations).isZero();
  }

  @Test
  void patchProfile_oversizedChunkedStream_returnsOpenApiValid413WithTraceAndSecurityHeaders()
      throws Exception {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    var oversizedJson = "{\"background\":\"" + "b".repeat(33_000) + "\"}";

    var mvcResult =
        mockMvc.perform(chunkedJsonRequest("PATCH", PROFILE_ME_URI, oversizedJson)).andReturn();

    assertMockMvcOpenApiWithTraceAndSecurityHeaders(
        "PATCH", PROFILE_ME_URI, 413, mvcResult.getResponse());
    assertThat(profileService.invocations).isZero();
  }

  @Test
  void completeOnboarding_oversizedChunkedStream_returnsOpenApiValid413WithTraceAndSecurityHeaders()
      throws Exception {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    var oversizedJson = "{\"profile\":{\"background\":\"" + "b".repeat(33_000) + "\"}}";

    var mvcResult =
        mockMvc.perform(chunkedJsonRequest("POST", ONBOARDING_ME_URI, oversizedJson)).andReturn();

    assertMockMvcOpenApiWithTraceAndSecurityHeaders(
        "POST", ONBOARDING_ME_URI, 413, mvcResult.getResponse());
    assertThat(profileService.invocations).isZero();
  }

  @Test
  void patchProfile_trailingJsonTokens_returnsOpenApiValid400WithoutInvokingService() {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);

    var result =
        restTestClient
            .patch()
            .uri(PROFILE_ME_URI)
            .header(HttpHeaders.ORIGIN, "http://localhost:8080")
            .header("Sec-Fetch-Site", "same-origin")
            .contentType(MediaType.APPLICATION_JSON)
            .body("{\"displayName\":\"Alice\"} trailing")
            .exchange()
            .expectBody()
            .returnResult();

    assertOpenApiWithTraceAndSecurityHeaders("PATCH", PROFILE_ME_URI, 400, result);
    assertThat(profileService.invocations).isZero();
  }

  @Test
  void completeOnboarding_trailingJsonTokens_returnsOpenApiValid400WithoutInvokingService() {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);

    var result =
        restTestClient
            .post()
            .uri(ONBOARDING_ME_URI)
            .header(HttpHeaders.ORIGIN, "http://localhost:8080")
            .header("Sec-Fetch-Site", "same-origin")
            .contentType(MediaType.APPLICATION_JSON)
            .body("{\"profile\":{\"displayName\":\"Alice\"}} trailing")
            .exchange()
            .expectBody()
            .returnResult();

    assertOpenApiWithTraceAndSecurityHeaders("POST", ONBOARDING_ME_URI, 400, result);
    assertThat(profileService.invocations).isZero();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"displayName\":\"Alice\\u202EVane\"}",
        "{\"pronouns\":\"she/\\u202Ethey\"}",
        "{\"background\":\"Line 1\\n\\u202ESpoofed\"}"
      })
  void patchProfile_unicodeBidiOverrideCharacter_returnsOpenApiValid400WithoutInvokingService(
      String jsonBody) {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);

    var result =
        restTestClient
            .patch()
            .uri(PROFILE_ME_URI)
            .header(HttpHeaders.ORIGIN, "http://localhost:8080")
            .header("Sec-Fetch-Site", "same-origin")
            .contentType(MediaType.APPLICATION_JSON)
            .body(jsonBody)
            .exchange()
            .expectBody()
            .returnResult();

    assertOpenApiWithTraceAndSecurityHeaders("PATCH", PROFILE_ME_URI, 400, result);
    assertThat(profileService.invocations).isZero();
  }

  private static RequestBuilder chunkedJsonRequest(String method, String uri, String body) {
    return servletContext -> {
      var request = new ChunkedMockHttpServletRequest(method, uri);
      request.setContentType(MediaType.APPLICATION_JSON_VALUE);
      request.addHeader(HttpHeaders.TRANSFER_ENCODING, "chunked");
      request.addHeader(HttpHeaders.ORIGIN, "http://localhost:8080");
      request.addHeader("Sec-Fetch-Site", "same-origin");
      request.setContent(body.getBytes(StandardCharsets.UTF_8));
      return request;
    };
  }

  private void assertOpenApiWithTraceAndSecurityHeaders(
      String method, String path, int expectedStatus, EntityExchangeResult<byte[]> result) {
    assertThat(result.getStatus().value()).isEqualTo(expectedStatus);
    var headers = result.getResponseHeaders();
    assertThat(headers.getFirst(X_TRACE_ID)).isEqualTo(VALID_TRACE_ID);
    assertThat(headers.getCacheControl()).isEqualTo("no-store");
    assertThat(headers.getFirst("X-Content-Type-Options")).isEqualTo("nosniff");
    assertThat(headers.getFirst("Referrer-Policy")).isEqualTo("no-referrer");
    assertThat(headers.getFirst("Content-Security-Policy"))
        .isEqualTo("default-src 'none'; frame-ancestors 'none'");
    assertThat(headers.getFirst("Permissions-Policy")).contains("camera=()");
    var mediaType = headers.getContentType();
    contractValidator.assertValidResponse(
        method,
        path,
        expectedStatus,
        mediaType == null ? null : mediaType.toString(),
        readUtf8(result.getResponseBodyContent()),
        OpenApiContractValidator.headerMap(headers.headerSet()));
  }

  private void assertMockMvcOpenApiWithTraceAndSecurityHeaders(
      String method, String path, int expectedStatus, MockHttpServletResponse response)
      throws Exception {
    assertThat(response.getStatus()).isEqualTo(expectedStatus);
    assertThat(response.getHeader(X_TRACE_ID)).isEqualTo(VALID_TRACE_ID);
    assertThat(response.getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
    assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
    assertThat(response.getHeader("Referrer-Policy")).isEqualTo("no-referrer");
    assertThat(response.getHeader("Content-Security-Policy"))
        .isEqualTo("default-src 'none'; frame-ancestors 'none'");
    assertThat(response.getHeader("Permissions-Policy")).contains("camera=()");
    ImmutableMap<String, ImmutableList<String>> headerMap =
        response.getHeaderNames().stream()
            .collect(
                toImmutableMap(
                    name -> name, name -> ImmutableList.copyOf(response.getHeaders(name))));
    contractValidator.assertValidResponse(
        method,
        path,
        expectedStatus,
        response.getContentType(),
        response.getContentAsString(StandardCharsets.UTF_8),
        headerMap);
  }

  private static String readUtf8(byte @Nullable [] bytes) {
    return bytes == null ? "" : new String(bytes, StandardCharsets.UTF_8);
  }

  private static final class ChunkedMockHttpServletRequest extends MockHttpServletRequest {
    ChunkedMockHttpServletRequest(String method, String requestUri) {
      super(method, requestUri);
    }

    @Override
    public int getContentLength() {
      return -1;
    }

    @Override
    public long getContentLengthLong() {
      return -1L;
    }
  }

  @Configuration(proxyBeanMethods = false)
  @Import(ApiModuleConfiguration.class)
  static final class SliceConfiguration {
    @Bean
    DefaultHealthContributorRegistry healthContributorRegistry() {
      return new DefaultHealthContributorRegistry();
    }

    @Bean
    ApplicationAvailabilityBean applicationAvailability() {
      return new ApplicationAvailabilityBean();
    }

    @Bean
    AuthService authService() {
      return TestProfileStubs.unauthenticatedAuthService();
    }

    @Bean
    RecordingProfileService profileService() {
      return new RecordingProfileService();
    }

    @Bean
    PronounPresetService pronounPresetService() {
      return TestProfileStubs.unauthorizedPronounPresetService();
    }
  }

  static final class RecordingProfileService implements ProfileService {
    private int invocations;

    void reset() {
      invocations = 0;
    }

    @Override
    public ProfileResult fetchProfile(@Nullable String rawSessionToken, UserResourceTarget target) {
      invocations++;
      return new ProfileResult.Unauthorized("No auth.", false);
    }

    @Override
    public ProfileResult updateProfile(
        @Nullable String rawSessionToken, UserResourceTarget target, ProfileMutation mutation) {
      invocations++;
      return new ProfileResult.Unauthorized("No auth.", false);
    }

    @Override
    public CompleteOnboardingResult completeOnboarding(
        @Nullable String rawSessionToken, UserResourceTarget target, ProfileMutation mutation) {
      invocations++;
      return new CompleteOnboardingResult.Unauthorized("No auth.", false);
    }
  }
}
