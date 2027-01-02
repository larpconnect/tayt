package org.larpconnect.tayt.api.profile;

import static com.google.common.collect.ImmutableMap.toImmutableMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.api.ApiModuleConfiguration;
import org.larpconnect.tayt.api.TestApiSecurityConfiguration;
import org.larpconnect.tayt.api.TestOpenApiValidators;
import org.larpconnect.tayt.api.auth.AuthSessionService;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.api.studio.StudioInviteService;
import org.larpconnect.tayt.api.studio.StudioRequestService;
import org.larpconnect.tayt.api.studio.StudioService;
import org.larpconnect.tayt.common.id.EntityId;
import org.larpconnect.tayt.common.id.PublicUserId;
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
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.resilience.InvocationRejectedException;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest
@ContextConfiguration(classes = ProfileWebMvcTest.SliceConfiguration.class)
final class ProfileWebMvcTest {
  private static final String MDC_TRACE_ID_KEY = "traceId";
  private static final String X_TRACE_ID = "X-Trace-Id";
  private static final PublicUserId PUBLIC_USER_ID =
      TestApiSecurityConfiguration.SAMPLE_PUBLIC_USER_ID;
  private static final EntityId UUID_V7_ID = EntityId.parse("01a2afa5-ac00-7000-8000-000000000001");
  private static final Instant SAMPLE_TIME = Instant.parse("2026-12-26T12:00:00Z");
  private static final String VALID_TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

  private final MockMvc mockMvc;
  private final ConfigurableProfileService profileService;
  private static final OpenApiContractValidator contractValidator =
      TestOpenApiValidators.defaultValidator();

  @Autowired
  ProfileWebMvcTest(MockMvc mockMvc, ConfigurableProfileService profileService) {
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

  @Test
  void getProfile_meAlias_returnsOpenApiValid200WithTraceHeaderAndInjectedPrincipal()
      throws Exception {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    profileService.fetchResult = new ProfileResult.Found(sampleProfile());

    var response = performGet("/api/v1/users/me/profile");

    assertOpenApi("GET", "/api/v1/users/me/profile", 200, response);
    assertThat(profileService.lastPrincipal)
        .isEqualTo(TestApiSecurityConfiguration.SAMPLE_PRINCIPAL);
    assertThat(profileService.lastTarget).isEqualTo(new UserResourceTarget.Me());
    assertThat(response.getHeader(X_TRACE_ID)).isEqualTo(VALID_TRACE_ID);
  }

  @Test
  void getProfile_uuidV4Target_returnsOpenApiValid200() throws Exception {
    profileService.fetchResult = new ProfileResult.Found(sampleProfile());
    var uuidPath = "/api/v1/users/" + PUBLIC_USER_ID.value() + "/profile";

    var response = performGet(uuidPath);

    assertOpenApi("GET", uuidPath, 200, response);
    assertThat(profileService.lastTarget)
        .isEqualTo(new UserResourceTarget.ByPublicId(PUBLIC_USER_ID));
  }

  @Test
  void getProfile_uuidV7UserParameter_returnsOpenApiValid400() throws Exception {
    var badPath = "/api/v1/users/" + UUID_V7_ID.value() + "/profile";

    var response = performGet(badPath);

    assertOpenApi("GET", badPath, 400, response);
  }

  @Test
  void getProfile_stalePrincipalDeletedUser_returnsOpenApiValid401AndClearsSessionCookie()
      throws Exception {
    profileService.fetchResult = new ProfileResult.Unauthorized("Session expired.", true);

    var response = performGet("/api/v1/users/me/profile");

    assertOpenApi("GET", "/api/v1/users/me/profile", 401, response);
    assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).contains("tayt_session=", "Max-Age=0");
  }

  @Test
  void getProfile_otherUserUuid_returnsOpenApiValid403() throws Exception {
    var uuidPath = "/api/v1/users/" + PUBLIC_USER_ID.value() + "/profile";
    profileService.fetchResult = new ProfileResult.Forbidden("Cross-user access denied.");

    var response = performGet(uuidPath);

    assertOpenApi("GET", uuidPath, 403, response);
  }

  @Test
  void getProfile_unexpectedFailure_returnsOpenApiValid500WithoutLeakingDetails() throws Exception {
    profileService.throwOnFetch = new IllegalStateException("secret-db-failure");

    var response = performGet("/api/v1/users/me/profile");

    assertOpenApi("GET", "/api/v1/users/me/profile", 500, response);
    assertThat(response.getContentAsString(StandardCharsets.UTF_8))
        .doesNotContain("secret-db-failure");
  }

  @Test
  void getProfile_invocationRejected_returnsOpenApiValid503WithRetryAfter() throws Exception {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    profileService.throwOnFetch = new InvocationRejectedException("busy", profileService);

    var response = performGet("/api/v1/users/me/profile");

    assertOpenApi("GET", "/api/v1/users/me/profile", 503, response);
    assertThat(response.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
    assertThat(response.getHeader(X_TRACE_ID)).isEqualTo(VALID_TRACE_ID);
    assertThat(response.getContentAsString(StandardCharsets.UTF_8))
        .contains("\"detail\":\"Service is temporarily busy; please retry\"");
  }

  @Test
  void patchProfile_maskedClear_returnsOpenApiValid200() throws Exception {
    var updated =
        new ProfileResponse(
            ProfileResponse.canonicalName(PUBLIC_USER_ID),
            "Alice Vane",
            "they/them",
            null,
            SAMPLE_TIME);
    profileService.updateResult = new ProfileResult.Found(updated);

    var response =
        performPatch(
            "/api/v1/users/me/profile?updateMask=pronouns,background",
            "{\"pronouns\":\"they/them\",\"background\":\"\"}");

    assertOpenApi("PATCH", "/api/v1/users/me/profile", 200, response);
    assertThat(profileService.lastPrincipal)
        .isEqualTo(TestApiSecurityConfiguration.SAMPLE_PRINCIPAL);
    assertThat(profileService.lastMutation)
        .isEqualTo(
            new ProfileMutation(
                Optional.empty(),
                new OptionalTextChange.Set("they/them"),
                new OptionalTextChange.Clear()));
  }

  @Test
  void patchProfile_unknownFieldOrInvalidMaskOrServiceBadRequest_returnsOpenApiValid400()
      throws Exception {
    assertOpenApi(
        "PATCH",
        "/api/v1/users/me/profile",
        400,
        performPatch("/api/v1/users/me/profile", "{\"displayName\":\"A\",\"x\":\"1\"}"));
    assertOpenApi(
        "PATCH",
        "/api/v1/users/me/profile",
        400,
        performPatch("/api/v1/users/me/profile?updateMask=nope", "{}"));

    profileService.updateResult = new ProfileResult.BadRequest("Semantic rejection.");
    assertOpenApi(
        "PATCH", "/api/v1/users/me/profile", 400, performPatch("/api/v1/users/me/profile", "{}"));
  }

  @Test
  void patchProfile_unauthorizedWithoutClearOrInvocationRejected_returnsOpenApiValid401And503()
      throws Exception {
    profileService.updateResult = new ProfileResult.Unauthorized("No session.", false);
    var r401 = performPatch("/api/v1/users/me/profile", "{}");
    assertOpenApi("PATCH", "/api/v1/users/me/profile", 401, r401);
    assertThat(r401.getHeaders(HttpHeaders.SET_COOKIE)).isEmpty();

    profileService.throwOnUpdate = new InvocationRejectedException("busy", profileService);
    var r503 = performPatch("/api/v1/users/me/profile", "{\"displayName\":\"Alice\"}");
    assertOpenApi("PATCH", "/api/v1/users/me/profile", 503, r503);
    assertThat(r503.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
  }

  @Test
  void completeOnboarding_validPayload_normalizesCrlfAndReturnsOpenApiValid200() throws Exception {
    var profile =
        new ProfileResponse(
            ProfileResponse.canonicalName(PUBLIC_USER_ID),
            "Rowan Vale",
            "xe/xem/xyr",
            "Blackbox.\nHappy to NPC.",
            SAMPLE_TIME);
    profileService.onboardingResult =
        new CompleteOnboardingResult.Completed(
            new CompleteOnboardingResponse(profile, SAMPLE_TIME));

    var response =
        performPost(
            "/api/v1/users/me:completeOnboarding",
            "{\"profile\":{\"displayName\":\"Rowan Vale\",\"pronouns\":\"xe/xem/xyr\","
                + "\"background\":\"Blackbox.\\r\\nHappy to NPC.\"}}");

    assertOpenApi("POST", "/api/v1/users/me:completeOnboarding", 200, response);
    assertThat(profileService.lastPrincipal)
        .isEqualTo(TestApiSecurityConfiguration.SAMPLE_PRINCIPAL);
    assertThat(profileService.lastMutation)
        .isEqualTo(
            new ProfileMutation(
                Optional.of("Rowan Vale"),
                new OptionalTextChange.Set("xe/xem/xyr"),
                new OptionalTextChange.Set("Blackbox.\nHappy to NPC.")));
  }

  @Test
  void completeOnboarding_validationErrorsAndOutcomes_returnOpenApiValidResponses()
      throws Exception {
    assertOpenApi(
        "POST",
        "/api/v1/users/me:completeOnboarding",
        400,
        performPost("/api/v1/users/me:completeOnboarding", "{\"profile\":{}}"));

    profileService.onboardingResult = new CompleteOnboardingResult.BadRequest("Invalid state.");
    assertOpenApi(
        "POST",
        "/api/v1/users/me:completeOnboarding",
        400,
        performPost(
            "/api/v1/users/me:completeOnboarding", "{\"profile\":{\"displayName\":\"R\"}}"));

    profileService.onboardingResult = new CompleteOnboardingResult.Unauthorized("Stale.", true);
    var r401 =
        performPost("/api/v1/users/me:completeOnboarding", "{\"profile\":{\"displayName\":\"R\"}}");
    assertOpenApi("POST", "/api/v1/users/me:completeOnboarding", 401, r401);
    assertThat(r401.getHeader(HttpHeaders.SET_COOKIE)).contains("tayt_session=", "Max-Age=0");

    var uuidPath = "/api/v1/users/" + PUBLIC_USER_ID.value() + ":completeOnboarding";
    profileService.onboardingResult = new CompleteOnboardingResult.Forbidden("Other user.");
    assertOpenApi(
        "POST", uuidPath, 403, performPost(uuidPath, "{\"profile\":{\"displayName\":\"R\"}}"));

    profileService.throwOnOnboarding = new InvocationRejectedException("busy", profileService);
    var r503 =
        performPost("/api/v1/users/me:completeOnboarding", "{\"profile\":{\"displayName\":\"R\"}}");
    assertOpenApi("POST", "/api/v1/users/me:completeOnboarding", 503, r503);
    assertThat(r503.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
  }

  private MockHttpServletResponse performGet(String uri) throws Exception {
    return mockMvc
        .perform(get(uri).with(authentication(TestApiSecurityConfiguration.sampleAuthentication())))
        .andReturn()
        .getResponse();
  }

  private MockHttpServletResponse performPatch(String uri, String body) throws Exception {
    return mockMvc
        .perform(
            patch(uri)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .with(authentication(TestApiSecurityConfiguration.sampleAuthentication())))
        .andReturn()
        .getResponse();
  }

  private MockHttpServletResponse performPost(String uri, String body) throws Exception {
    return mockMvc
        .perform(
            post(uri)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
                .with(authentication(TestApiSecurityConfiguration.sampleAuthentication())))
        .andReturn()
        .getResponse();
  }

  private static ProfileResponse sampleProfile() {
    return new ProfileResponse(
        ProfileResponse.canonicalName(PUBLIC_USER_ID),
        "Alice Vane",
        "she/they",
        "Parlor & Nordic larp.",
        SAMPLE_TIME);
  }

  private void assertOpenApi(
      String method, String path, int expectedStatus, MockHttpServletResponse response)
      throws Exception {
    assertThat(response.getStatus()).isEqualTo(expectedStatus);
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
    ConfigurableProfileService profileService() {
      return new ConfigurableProfileService();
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

  static final class ConfigurableProfileService implements ProfileService {
    private @Nullable TaytAuthenticatedPrincipal lastPrincipal;
    private @Nullable UserResourceTarget lastTarget;
    private @Nullable ProfileMutation lastMutation;
    private ProfileResult fetchResult = new ProfileResult.Unauthorized("No auth.", false);
    private ProfileResult updateResult = new ProfileResult.Unauthorized("No auth.", false);
    private CompleteOnboardingResult onboardingResult =
        new CompleteOnboardingResult.Unauthorized("No auth.", false);
    private @Nullable RuntimeException throwOnFetch;
    private @Nullable RuntimeException throwOnUpdate;
    private @Nullable RuntimeException throwOnOnboarding;

    void reset() {
      lastPrincipal = null;
      lastTarget = null;
      lastMutation = null;
      fetchResult = new ProfileResult.Unauthorized("No auth.", false);
      updateResult = new ProfileResult.Unauthorized("No auth.", false);
      onboardingResult = new CompleteOnboardingResult.Unauthorized("No auth.", false);
      throwOnFetch = null;
      throwOnUpdate = null;
      throwOnOnboarding = null;
    }

    @Override
    public ProfileResult fetchProfile(
        TaytAuthenticatedPrincipal principal, UserResourceTarget target) {
      lastPrincipal = principal;
      lastTarget = target;
      if (throwOnFetch != null) {
        throw throwOnFetch;
      }
      return fetchResult;
    }

    @Override
    public ProfileResult updateProfile(
        TaytAuthenticatedPrincipal principal, UserResourceTarget target, ProfileMutation mutation) {
      lastPrincipal = principal;
      lastTarget = target;
      lastMutation = mutation;
      if (throwOnUpdate != null) {
        throw throwOnUpdate;
      }
      return updateResult;
    }

    @Override
    public CompleteOnboardingResult completeOnboarding(
        TaytAuthenticatedPrincipal principal, UserResourceTarget target, ProfileMutation mutation) {
      lastPrincipal = principal;
      lastTarget = target;
      lastMutation = mutation;
      if (throwOnOnboarding != null) {
        throw throwOnOnboarding;
      }
      return onboardingResult;
    }
  }
}
