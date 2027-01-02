package org.larpconnect.tayt.api.profile;

import static com.google.common.collect.ImmutableMap.toImmutableMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.larpconnect.tayt.api.ApiModuleConfiguration;
import org.larpconnect.tayt.api.TestApiSecurityConfiguration;
import org.larpconnect.tayt.api.TestOpenApiValidators;
import org.larpconnect.tayt.api.auth.AuthSessionService;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.api.studio.StudioInviteService;
import org.larpconnect.tayt.api.studio.StudioRequestService;
import org.larpconnect.tayt.api.studio.StudioService;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.availability.ApplicationAvailabilityBean;
import org.springframework.boot.health.registry.DefaultHealthContributorRegistry;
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

@WebMvcTest
@ContextConfiguration(classes = ProfileSecurityWebMvcTest.SliceConfiguration.class)
final class ProfileSecurityWebMvcTest {
  private static final String MDC_TRACE_ID_KEY = "traceId";
  private static final String X_TRACE_ID = "X-Trace-Id";
  private static final String VALID_TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
  private static final String PROFILE_ME_URI = "/api/v1/users/me/profile";
  private static final String ONBOARDING_ME_URI = "/api/v1/users/me:completeOnboarding";

  private final MockMvc mockMvc;
  private final RecordingProfileService profileService;
  private static final OpenApiContractValidator contractValidator =
      TestOpenApiValidators.defaultValidator();

  @Autowired
  ProfileSecurityWebMvcTest(MockMvc mockMvc, RecordingProfileService profileService) {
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
      String rawMediaType) throws Exception {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);

    var response =
        mockMvc
            .perform(
                patch(PROFILE_ME_URI)
                    .contentType(MediaType.parseMediaType(rawMediaType))
                    .content("displayName=Alice")
                    .with(authentication(TestApiSecurityConfiguration.sampleAuthentication())))
            .andReturn()
            .getResponse();

    assertMockMvcOpenApiWithTraceAndSecurityHeaders("PATCH", PROFILE_ME_URI, 415, response);
    assertThat(profileService.invocations).isZero();
  }

  @ParameterizedTest
  @ValueSource(strings = {MediaType.TEXT_PLAIN_VALUE, MediaType.APPLICATION_FORM_URLENCODED_VALUE})
  void completeOnboarding_nonJsonContentType_returnsOpenApiValid415WithoutInvokingService(
      String rawMediaType) throws Exception {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);

    var response =
        mockMvc
            .perform(
                post(ONBOARDING_ME_URI)
                    .contentType(MediaType.parseMediaType(rawMediaType))
                    .content("displayName=Alice")
                    .with(authentication(TestApiSecurityConfiguration.sampleAuthentication())))
            .andReturn()
            .getResponse();

    assertMockMvcOpenApiWithTraceAndSecurityHeaders("POST", ONBOARDING_ME_URI, 415, response);
    assertThat(profileService.invocations).isZero();
  }

  @Test
  void patchProfile_oversizedContentLength_returnsOpenApiValid413WithTraceAndSecurityHeaders()
      throws Exception {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    var oversizedJson = "{\"background\":\"" + "a".repeat(33_000) + "\"}";

    var response =
        mockMvc
            .perform(
                patch(PROFILE_ME_URI)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(oversizedJson)
                    .with(authentication(TestApiSecurityConfiguration.sampleAuthentication())))
            .andReturn()
            .getResponse();

    assertMockMvcOpenApiWithTraceAndSecurityHeaders("PATCH", PROFILE_ME_URI, 413, response);
    assertThat(profileService.invocations).isZero();
  }

  @Test
  void completeOnboarding_oversizedContentLength_returnsOpenApiValid413WithHeaders()
      throws Exception {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    var oversizedJson = "{\"profile\":{\"background\":\"" + "a".repeat(33_000) + "\"}}";

    var response =
        mockMvc
            .perform(
                post(ONBOARDING_ME_URI)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(oversizedJson)
                    .with(authentication(TestApiSecurityConfiguration.sampleAuthentication())))
            .andReturn()
            .getResponse();

    assertMockMvcOpenApiWithTraceAndSecurityHeaders("POST", ONBOARDING_ME_URI, 413, response);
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
  void patchProfile_trailingJsonTokens_returnsOpenApiValid400WithoutInvokingService()
      throws Exception {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);

    var response =
        mockMvc
            .perform(
                patch(PROFILE_ME_URI)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"displayName\":\"Alice\"} trailing")
                    .with(authentication(TestApiSecurityConfiguration.sampleAuthentication())))
            .andReturn()
            .getResponse();

    assertMockMvcOpenApiWithTraceAndSecurityHeaders("PATCH", PROFILE_ME_URI, 400, response);
    assertThat(profileService.invocations).isZero();
  }

  @Test
  void completeOnboarding_trailingJsonTokens_returnsOpenApiValid400WithoutInvokingService()
      throws Exception {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);

    var response =
        mockMvc
            .perform(
                post(ONBOARDING_ME_URI)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"profile\":{\"displayName\":\"Alice\"}} trailing")
                    .with(authentication(TestApiSecurityConfiguration.sampleAuthentication())))
            .andReturn()
            .getResponse();

    assertMockMvcOpenApiWithTraceAndSecurityHeaders("POST", ONBOARDING_ME_URI, 400, response);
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
      String jsonBody) throws Exception {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);

    var response =
        mockMvc
            .perform(
                patch(PROFILE_ME_URI)
                    .contentType(MediaType.APPLICATION_JSON)
                    .content(jsonBody)
                    .with(authentication(TestApiSecurityConfiguration.sampleAuthentication())))
            .andReturn()
            .getResponse();

    assertMockMvcOpenApiWithTraceAndSecurityHeaders("PATCH", PROFILE_ME_URI, 400, response);
    assertThat(profileService.invocations).isZero();
  }

  private static RequestBuilder chunkedJsonRequest(String method, String uri, String body) {
    var postProcessor = authentication(TestApiSecurityConfiguration.sampleAuthentication());
    return servletContext -> {
      var request = new ChunkedMockHttpServletRequest(method, uri);
      request.setContentType(MediaType.APPLICATION_JSON_VALUE);
      request.addHeader(HttpHeaders.TRANSFER_ENCODING, "chunked");
      request.setContent(body.getBytes(StandardCharsets.UTF_8));
      return postProcessor.postProcessRequest(request);
    };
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
  @Import({ApiModuleConfiguration.class, TestApiSecurityConfiguration.class})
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
    AuthSessionService authSessionService() {
      return TestProfileStubs.unauthenticatedAuthService();
    }

    @Bean
    RecordingProfileService profileService() {
      return new RecordingProfileService();
    }

    @Bean
    PronounPresetService pronounPresetService() {
      return TestProfileStubs.emptyPronounPresetService();
    }

    @Bean
    StudioService studioService() {
      return TestProfileStubs.emptyStudioService();
    }

    @Bean
    StudioInviteService studioInviteService() {
      return TestProfileStubs.emptyStudioInviteService();
    }

    @Bean
    StudioRequestService studioRequestService() {
      return TestProfileStubs.emptyStudioRequestService();
    }
  }

  static final class RecordingProfileService implements ProfileService {
    private int invocations;

    void reset() {
      invocations = 0;
    }

    @Override
    public ProfileResult fetchProfile(
        TaytAuthenticatedPrincipal principal, UserResourceTarget target) {
      invocations++;
      return new ProfileResult.Unauthorized("No auth.", false);
    }

    @Override
    public ProfileResult updateProfile(
        TaytAuthenticatedPrincipal principal, UserResourceTarget target, ProfileMutation mutation) {
      invocations++;
      return new ProfileResult.Unauthorized("No auth.", false);
    }

    @Override
    public CompleteOnboardingResult completeOnboarding(
        TaytAuthenticatedPrincipal principal, UserResourceTarget target, ProfileMutation mutation) {
      invocations++;
      return new CompleteOnboardingResult.Unauthorized("No auth.", false);
    }
  }
}
