package org.larpconnect.tayt.api.profile;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.api.ApiModuleConfiguration;
import org.larpconnect.tayt.api.auth.AuthService;
import org.larpconnect.tayt.common.id.EntityId;
import org.larpconnect.tayt.common.id.PublicUserId;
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
import org.springframework.resilience.InvocationRejectedException;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

@WebMvcTest
@AutoConfigureRestTestClient
@ContextConfiguration(classes = ProfileWebMvcTest.SliceConfiguration.class)
final class ProfileWebMvcTest {
  private static final String MDC_TRACE_ID_KEY = "traceId";
  private static final String X_TRACE_ID = "X-Trace-Id";
  private static final PublicUserId PUBLIC_USER_ID =
      PublicUserId.parse("f47ac10b-58cc-4372-a567-0e02b2c3d479");
  private static final EntityId UUID_V7_ID = EntityId.parse("01a2afa5-ac00-7000-8000-000000000001");
  private static final Instant SAMPLE_TIME = Instant.parse("2026-12-26T12:00:00Z");
  private static final String VALID_TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

  private final RestTestClient restTestClient;
  private final ConfigurableProfileService profileService;
  private final OpenApiContractValidator contractValidator =
      OpenApiContractValidator.fromDefaultClasspath();

  @Autowired
  ProfileWebMvcTest(RestTestClient restTestClient, ConfigurableProfileService profileService) {
    this.restTestClient = restTestClient;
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
  void getProfile_meAlias_returnsOpenApiValid200WithTraceHeader() {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    profileService.fetchResult = new ProfileResult.Found(sampleProfile());

    var result =
        restTestClient
            .get()
            .uri("/api/v1/users/me/profile")
            .header(HttpHeaders.COOKIE, "tayt_session=live-tok")
            .exchange()
            .expectBody()
            .returnResult();

    assertOpenApi("GET", "/api/v1/users/me/profile", 200, result);
    assertThat(profileService.lastToken).isEqualTo("live-tok");
    assertThat(profileService.lastTarget).isEqualTo(new UserResourceTarget.Me());
    assertThat(result.getResponseHeaders().getFirst(X_TRACE_ID)).isEqualTo(VALID_TRACE_ID);
  }

  @Test
  void getProfile_uuidV4Target_returnsOpenApiValid200() {
    profileService.fetchResult = new ProfileResult.Found(sampleProfile());
    var uuidPath = "/api/v1/users/" + PUBLIC_USER_ID.value() + "/profile";

    var result = restTestClient.get().uri(uuidPath).exchange().expectBody().returnResult();

    assertOpenApi("GET", uuidPath, 200, result);
    assertThat(profileService.lastTarget)
        .isEqualTo(new UserResourceTarget.ByPublicId(PUBLIC_USER_ID));
  }

  @Test
  void getProfile_uuidV7UserParameter_returnsOpenApiValid400() {
    var badPath = "/api/v1/users/" + UUID_V7_ID.value() + "/profile";

    var result = restTestClient.get().uri(badPath).exchange().expectBody().returnResult();

    assertOpenApi("GET", badPath, 400, result);
  }

  @Test
  void getProfile_expiredSession_returnsOpenApiValid401AndClearsSessionCookie() {
    profileService.fetchResult = new ProfileResult.Unauthorized("Session expired.", true);

    var result =
        restTestClient.get().uri("/api/v1/users/me/profile").exchange().expectBody().returnResult();

    assertOpenApi("GET", "/api/v1/users/me/profile", 401, result);
    assertThat(result.getResponseHeaders().getFirst(HttpHeaders.SET_COOKIE))
        .contains("tayt_session=", "Max-Age=0");
  }

  @Test
  void getProfile_otherUserUuid_returnsOpenApiValid403() {
    var uuidPath = "/api/v1/users/" + PUBLIC_USER_ID.value() + "/profile";
    profileService.fetchResult = new ProfileResult.Forbidden("Cross-user access denied.");

    var result = restTestClient.get().uri(uuidPath).exchange().expectBody().returnResult();

    assertOpenApi("GET", uuidPath, 403, result);
  }

  @Test
  void getProfile_unexpectedFailure_returnsOpenApiValid500WithoutLeakingDetails() {
    profileService.throwOnFetch = new IllegalStateException("secret-db-failure");

    var result =
        restTestClient.get().uri("/api/v1/users/me/profile").exchange().expectBody().returnResult();

    assertOpenApi("GET", "/api/v1/users/me/profile", 500, result);
    assertThat(readUtf8(result.getResponseBodyContent())).doesNotContain("secret-db-failure");
  }

  @Test
  void getProfile_invocationRejected_returnsOpenApiValid503WithRetryAfter() {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    profileService.throwOnFetch = new InvocationRejectedException("busy", profileService);

    var result =
        restTestClient.get().uri("/api/v1/users/me/profile").exchange().expectBody().returnResult();

    assertOpenApi("GET", "/api/v1/users/me/profile", 503, result);
    assertThat(result.getResponseHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
    assertThat(result.getResponseHeaders().getFirst(X_TRACE_ID)).isEqualTo(VALID_TRACE_ID);
    assertThat(readUtf8(result.getResponseBodyContent()))
        .contains("\"detail\":\"Service is temporarily busy; please retry\"");
  }

  @Test
  void patchProfile_maskedClear_returnsOpenApiValid200() {
    var updated =
        new ProfileResponse(
            ProfileResponse.canonicalName(PUBLIC_USER_ID),
            "Alice Vane",
            "they/them",
            null,
            SAMPLE_TIME);
    profileService.updateResult = new ProfileResult.Found(updated);

    var result =
        restTestClient
            .patch()
            .uri("/api/v1/users/me/profile?updateMask=pronouns,background")
            .header(HttpHeaders.ORIGIN, "http://localhost:8080")
            .header("Sec-Fetch-Site", "same-origin")
            .header(HttpHeaders.COOKIE, "tayt_session=tok-1")
            .contentType(MediaType.APPLICATION_JSON)
            .body("{\"pronouns\":\"they/them\",\"background\":\"\"}")
            .exchange()
            .expectBody()
            .returnResult();

    assertOpenApi("PATCH", "/api/v1/users/me/profile", 200, result);
    assertThat(profileService.lastMutation)
        .isEqualTo(
            new ProfileMutation(
                Optional.empty(),
                new OptionalTextChange.Set("they/them"),
                new OptionalTextChange.Clear()));
  }

  @Test
  void patchProfile_crossSiteOrigin_returnsOpenApiValid403WithoutInvokingService() {
    var result =
        restTestClient
            .patch()
            .uri("/api/v1/users/me/profile")
            .header(HttpHeaders.ORIGIN, "https://attacker.example")
            .header("Sec-Fetch-Site", "cross-site")
            .contentType(MediaType.APPLICATION_JSON)
            .body("{\"displayName\":\"Hacked\"}")
            .exchange()
            .expectBody()
            .returnResult();

    assertOpenApi("PATCH", "/api/v1/users/me/profile", 403, result);
    assertThat(profileService.lastMutation).isNull();
  }

  @Test
  void patchProfile_unknownField_returnsOpenApiValid400() {
    var result = patchJson("/api/v1/users/me/profile", "{\"displayName\":\"A\",\"x\":\"1\"}");

    assertOpenApi("PATCH", "/api/v1/users/me/profile", 400, result);
  }

  @Test
  void patchProfile_invalidUpdateMask_returnsOpenApiValid400() {
    var result = patchJson("/api/v1/users/me/profile?updateMask=nope", "{}");

    assertOpenApi("PATCH", "/api/v1/users/me/profile", 400, result);
  }

  @Test
  void patchProfile_serviceBadRequest_returnsOpenApiValid400() {
    profileService.updateResult = new ProfileResult.BadRequest("Semantic rejection.");

    var result = patchJson("/api/v1/users/me/profile", "{}");

    assertOpenApi("PATCH", "/api/v1/users/me/profile", 400, result);
  }

  @Test
  void patchProfile_unauthenticatedWithoutCookie_returnsOpenApiValid401WithoutSetCookie() {
    profileService.updateResult = new ProfileResult.Unauthorized("No session.", false);

    var result = patchJson("/api/v1/users/me/profile", "{}");

    assertOpenApi("PATCH", "/api/v1/users/me/profile", 401, result);
    assertThat(result.getResponseHeaders().get(HttpHeaders.SET_COOKIE)).isNull();
  }

  @Test
  void patchProfile_invocationRejected_returnsOpenApiValid503WithRetryAfter() {
    profileService.throwOnUpdate = new InvocationRejectedException("busy", profileService);

    var result = patchJson("/api/v1/users/me/profile", "{\"displayName\":\"Alice\"}");

    assertOpenApi("PATCH", "/api/v1/users/me/profile", 503, result);
    assertThat(result.getResponseHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
  }

  @Test
  void completeOnboarding_validPayload_normalizesCrlfAndReturnsOpenApiValid200() {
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

    var result =
        restTestClient
            .post()
            .uri("/api/v1/users/me:completeOnboarding")
            .header(HttpHeaders.ORIGIN, "http://localhost:8080")
            .header("Sec-Fetch-Site", "same-origin")
            .header(HttpHeaders.COOKIE, "tayt_session=tok-2")
            .contentType(MediaType.APPLICATION_JSON)
            .body(
                "{\"profile\":{\"displayName\":\"Rowan Vale\",\"pronouns\":\"xe/xem/xyr\","
                    + "\"background\":\"Blackbox.\\r\\nHappy to NPC.\"}}")
            .exchange()
            .expectBody()
            .returnResult();

    assertOpenApi("POST", "/api/v1/users/me:completeOnboarding", 200, result);
    assertThat(profileService.lastMutation)
        .isEqualTo(
            new ProfileMutation(
                Optional.of("Rowan Vale"),
                new OptionalTextChange.Set("xe/xem/xyr"),
                new OptionalTextChange.Set("Blackbox.\nHappy to NPC.")));
  }

  @Test
  void completeOnboarding_mismatchedOrigin_returnsOpenApiValid403WithoutInvokingService() {
    var result =
        restTestClient
            .post()
            .uri("/api/v1/users/me:completeOnboarding")
            .header(HttpHeaders.ORIGIN, "https://evil.example")
            .header("Sec-Fetch-Site", "same-origin")
            .contentType(MediaType.APPLICATION_JSON)
            .body("{\"profile\":{\"displayName\":\"Rowan\"}}")
            .exchange()
            .expectBody()
            .returnResult();

    assertOpenApi("POST", "/api/v1/users/me:completeOnboarding", 403, result);
    assertThat(profileService.lastMutation).isNull();
  }

  @Test
  void completeOnboarding_missingDisplayName_returnsOpenApiValid400() {
    var result = postJson("/api/v1/users/me:completeOnboarding", "{\"profile\":{}}");

    assertOpenApi("POST", "/api/v1/users/me:completeOnboarding", 400, result);
  }

  @Test
  void completeOnboarding_serviceBadRequest_returnsOpenApiValid400() {
    profileService.onboardingResult = new CompleteOnboardingResult.BadRequest("Invalid state.");

    var result =
        postJson("/api/v1/users/me:completeOnboarding", "{\"profile\":{\"displayName\":\"R\"}}");

    assertOpenApi("POST", "/api/v1/users/me:completeOnboarding", 400, result);
  }

  @Test
  void completeOnboarding_staleCookie_returnsOpenApiValid401AndClearsSessionCookie() {
    profileService.onboardingResult = new CompleteOnboardingResult.Unauthorized("Stale.", true);

    var result =
        postJson("/api/v1/users/me:completeOnboarding", "{\"profile\":{\"displayName\":\"R\"}}");

    assertOpenApi("POST", "/api/v1/users/me:completeOnboarding", 401, result);
    assertThat(result.getResponseHeaders().getFirst(HttpHeaders.SET_COOKIE))
        .contains("tayt_session=", "Max-Age=0");
  }

  @Test
  void completeOnboarding_otherUserUuid_returnsOpenApiValid403() {
    var uuidPath = "/api/v1/users/" + PUBLIC_USER_ID.value() + ":completeOnboarding";
    profileService.onboardingResult = new CompleteOnboardingResult.Forbidden("Other user.");

    var result = postJson(uuidPath, "{\"profile\":{\"displayName\":\"R\"}}");

    assertOpenApi("POST", uuidPath, 403, result);
  }

  @Test
  void completeOnboarding_invocationRejected_returnsOpenApiValid503WithRetryAfter() {
    profileService.throwOnOnboarding = new InvocationRejectedException("busy", profileService);

    var result =
        postJson("/api/v1/users/me:completeOnboarding", "{\"profile\":{\"displayName\":\"R\"}}");

    assertOpenApi("POST", "/api/v1/users/me:completeOnboarding", 503, result);
    assertThat(result.getResponseHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
  }

  private static ProfileResponse sampleProfile() {
    return new ProfileResponse(
        ProfileResponse.canonicalName(PUBLIC_USER_ID),
        "Alice Vane",
        "she/they",
        "Parlor & Nordic larp.",
        SAMPLE_TIME);
  }

  private EntityExchangeResult<byte[]> patchJson(String uri, String body) {
    return restTestClient
        .patch()
        .uri(uri)
        .contentType(MediaType.APPLICATION_JSON)
        .body(body)
        .exchange()
        .expectBody()
        .returnResult();
  }

  private EntityExchangeResult<byte[]> postJson(String uri, String body) {
    return restTestClient
        .post()
        .uri(uri)
        .contentType(MediaType.APPLICATION_JSON)
        .body(body)
        .exchange()
        .expectBody()
        .returnResult();
  }

  private void assertOpenApi(
      String method, String path, int expectedStatus, EntityExchangeResult<byte[]> result) {
    assertThat(result.getStatus().value()).isEqualTo(expectedStatus);
    var mediaType = result.getResponseHeaders().getContentType();
    contractValidator.assertValidResponse(
        method,
        path,
        expectedStatus,
        mediaType == null ? null : mediaType.toString(),
        readUtf8(result.getResponseBodyContent()),
        OpenApiContractValidator.headerMap(result.getResponseHeaders().headerSet()));
  }

  private static String readUtf8(byte @Nullable [] bytes) {
    return bytes == null ? "" : new String(bytes, StandardCharsets.UTF_8);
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
    ConfigurableProfileService profileService() {
      return new ConfigurableProfileService();
    }

    @Bean
    PronounPresetService pronounPresetService() {
      return TestProfileStubs.unauthorizedPronounPresetService();
    }
  }

  static final class ConfigurableProfileService implements ProfileService {
    private @Nullable String lastToken;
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
      lastToken = null;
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
    public ProfileResult fetchProfile(@Nullable String rawSessionToken, UserResourceTarget target) {
      lastToken = rawSessionToken;
      lastTarget = target;
      if (throwOnFetch != null) {
        throw throwOnFetch;
      }
      return fetchResult;
    }

    @Override
    public ProfileResult updateProfile(
        @Nullable String rawSessionToken, UserResourceTarget target, ProfileMutation mutation) {
      lastToken = rawSessionToken;
      lastTarget = target;
      lastMutation = mutation;
      if (throwOnUpdate != null) {
        throw throwOnUpdate;
      }
      return updateResult;
    }

    @Override
    public CompleteOnboardingResult completeOnboarding(
        @Nullable String rawSessionToken, UserResourceTarget target, ProfileMutation mutation) {
      lastToken = rawSessionToken;
      lastTarget = target;
      lastMutation = mutation;
      if (throwOnOnboarding != null) {
        throw throwOnOnboarding;
      }
      return onboardingResult;
    }
  }
}
