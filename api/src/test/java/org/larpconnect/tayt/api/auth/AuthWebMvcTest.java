package org.larpconnect.tayt.api.auth;

import static com.google.common.collect.ImmutableMap.toImmutableMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.api.ApiModuleConfiguration;
import org.larpconnect.tayt.api.TestApiSecurityConfiguration;
import org.larpconnect.tayt.api.TestOpenApiValidators;
import org.larpconnect.tayt.api.profile.ProfileService;
import org.larpconnect.tayt.api.profile.PronounPresetService;
import org.larpconnect.tayt.api.profile.TestProfileStubs;
import org.larpconnect.tayt.api.studio.StudioInviteService;
import org.larpconnect.tayt.api.studio.StudioRequestService;
import org.larpconnect.tayt.api.studio.StudioService;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.availability.ApplicationAvailabilityBean;
import org.springframework.boot.health.registry.DefaultHealthContributorRegistry;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest
@ContextConfiguration(classes = AuthWebMvcTest.SliceConfiguration.class)
final class AuthWebMvcTest {
  private final MockMvc mockMvc;
  private final MutableAuthSessionService authSessionService;
  private static final OpenApiContractValidator contractValidator =
      TestOpenApiValidators.defaultValidator();

  @Autowired
  AuthWebMvcTest(MockMvc mockMvc, MutableAuthSessionService authSessionService) {
    this.mockMvc = mockMvc;
    this.authSessionService = authSessionService;
  }

  @BeforeEach
  void resetStub() {
    authSessionService.reset();
  }

  @Test
  void session_signedOutWithoutCookie_returnsOpenApiValid200Json() throws Exception {
    authSessionService.sessionResult = new SessionLookupResult.Unauthenticated(true, false);

    var response = mockMvc.perform(get("/api/auth/session")).andReturn().getResponse();

    assertThat(authSessionService.invocations).containsExactly(new Invocation(null, false));
    assertThat(response.getStatus()).isEqualTo(200);
    assertSecurityHeaders(response);
    assertThat(response.getHeaders(HttpHeaders.SET_COOKIE)).isEmpty();
    var body = response.getContentAsString(StandardCharsets.UTF_8);
    assertThat(body).isEqualTo("{\"authenticated\":false,\"googleLoginEnabled\":true}");
    assertOpenApi(response, 200, body);
  }

  @Test
  void session_staleCookie_returnsOpenApiValid200AndClearsCookie() throws Exception {
    authSessionService.sessionResult = new SessionLookupResult.Unauthenticated(false, true);

    var response =
        mockMvc
            .perform(get("/api/auth/session").header(HttpHeaders.COOKIE, "tayt_session=expired"))
            .andReturn()
            .getResponse();

    assertThat(authSessionService.invocations).containsExactly(new Invocation(null, true));
    assertThat(response.getStatus()).isEqualTo(200);
    assertThat(response.getHeader(HttpHeaders.SET_COOKIE))
        .contains("tayt_session=", "Path=/", "Max-Age=0", "HttpOnly", "SameSite=Lax");
    var body = response.getContentAsString(StandardCharsets.UTF_8);
    assertThat(body).isEqualTo("{\"authenticated\":false,\"googleLoginEnabled\":false}");
    assertOpenApi(response, 200, body);
  }

  @Test
  void session_authenticatedPrincipal_returnsOpenApiValid200WithUuidV4PublicIdAndPolicy()
      throws Exception {
    var user =
        new AuthenticatedUserResponse(
            TestApiSecurityConfiguration.SAMPLE_PUBLIC_USER_ID,
            "Morgan",
            "morgan@example.com",
            false,
            false);
    var policy =
        new StudioRegistrationPolicyResponse(
            StudioRegistrationMode.ADMIN_ONLY, 3, 0, false, 1, 0, false);
    authSessionService.sessionResult = new SessionLookupResult.Authenticated(true, user, policy);

    var response =
        mockMvc
            .perform(
                get("/api/auth/session")
                    .header(HttpHeaders.COOKIE, "tayt_session=live-token")
                    .with(authentication(TestApiSecurityConfiguration.sampleAuthentication())))
            .andReturn()
            .getResponse();

    assertThat(authSessionService.invocations)
        .containsExactly(new Invocation(TestApiSecurityConfiguration.SAMPLE_PRINCIPAL, true));
    assertThat(response.getStatus()).isEqualTo(200);
    assertSecurityHeaders(response);
    assertThat(response.getHeaders(HttpHeaders.SET_COOKIE)).isEmpty();
    var body = response.getContentAsString(StandardCharsets.UTF_8);
    assertThat(body)
        .isEqualTo(
            "{\"authenticated\":true,\"googleLoginEnabled\":true,"
                + "\"user\":{\"id\":\"f47ac10b-58cc-4372-a567-0e02b2c3d479\","
                + "\"displayName\":\"Morgan\",\"primaryEmail\":\"morgan@example.com\","
                + "\"onboardingCompleted\":false,\"instanceAdmin\":false},"
                + "\"studioRegistration\":{\"mode\":\"ADMIN_ONLY\","
                + "\"maxOwnedStudiosPerUser\":3,\"ownedStudioCount\":0,"
                + "\"canCreateStudio\":false,\"maxOpenRequestsPerUser\":1,"
                + "\"openRequestCount\":0,\"canRequestStudio\":false}}");
    assertOpenApi(response, 200, body);
  }

  @Test
  void session_authenticatedInstanceAdmin_returnsOpenApiValid200WithSelfServePolicy()
      throws Exception {
    var user =
        new AuthenticatedUserResponse(
            TestApiSecurityConfiguration.SAMPLE_PUBLIC_USER_ID,
            "Morgan",
            "morgan@example.com",
            true,
            true);
    var policy =
        new StudioRegistrationPolicyResponse(
            StudioRegistrationMode.SELF_SERVE, 3, 2, true, 1, 0, false);
    authSessionService.sessionResult = new SessionLookupResult.Authenticated(true, user, policy);

    var response =
        mockMvc
            .perform(
                get("/api/auth/session")
                    .with(authentication(TestApiSecurityConfiguration.sampleAuthentication())))
            .andReturn()
            .getResponse();

    assertThat(response.getStatus()).isEqualTo(200);
    var body = response.getContentAsString(StandardCharsets.UTF_8);
    assertThat(body)
        .contains("\"instanceAdmin\":true")
        .contains("\"mode\":\"SELF_SERVE\"")
        .contains("\"ownedStudioCount\":2")
        .contains("\"canCreateStudio\":true");
    assertOpenApi(response, 200, body);
  }

  @Test
  void session_authenticatedRegularUserInInviteOnlyMode_validatesOpenApi() throws Exception {
    var user =
        new AuthenticatedUserResponse(
            TestApiSecurityConfiguration.SAMPLE_PUBLIC_USER_ID,
            "Morgan",
            "morgan@example.com",
            true,
            false);
    authSessionService.sessionResult =
        new SessionLookupResult.Authenticated(
            true,
            user,
            new StudioRegistrationPolicyResponse(
                StudioRegistrationMode.INVITE_ONLY, 3, 0, false, 1, 0, false));

    var inviteResp =
        mockMvc
            .perform(
                get("/api/auth/session")
                    .with(authentication(TestApiSecurityConfiguration.sampleAuthentication())))
            .andReturn()
            .getResponse();
    assertThat(inviteResp.getStatus()).isEqualTo(200);
    var inviteBody = inviteResp.getContentAsString(StandardCharsets.UTF_8);
    assertThat(inviteBody)
        .contains("\"mode\":\"INVITE_ONLY\"")
        .contains("\"canCreateStudio\":false")
        .contains("\"canRequestStudio\":false");
    assertOpenApi(inviteResp, 200, inviteBody);
  }

  @Test
  void session_authenticatedRegularUserInAdminApprovalMode_validatesOpenApi() throws Exception {
    var user =
        new AuthenticatedUserResponse(
            TestApiSecurityConfiguration.SAMPLE_PUBLIC_USER_ID,
            "Morgan",
            "morgan@example.com",
            true,
            false);
    authSessionService.sessionResult =
        new SessionLookupResult.Authenticated(
            true,
            user,
            new StudioRegistrationPolicyResponse(
                StudioRegistrationMode.ADMIN_APPROVAL, 3, 1, false, 1, 0, true));

    var approvalResp =
        mockMvc
            .perform(
                get("/api/auth/session")
                    .with(authentication(TestApiSecurityConfiguration.sampleAuthentication())))
            .andReturn()
            .getResponse();
    assertThat(approvalResp.getStatus()).isEqualTo(200);
    var approvalBody = approvalResp.getContentAsString(StandardCharsets.UTF_8);
    assertThat(approvalBody)
        .contains("\"mode\":\"ADMIN_APPROVAL\"")
        .contains("\"canCreateStudio\":false")
        .contains("\"maxOpenRequestsPerUser\":1")
        .contains("\"openRequestCount\":0")
        .contains("\"canRequestStudio\":true");
    assertOpenApi(approvalResp, 200, approvalBody);
  }

  private void assertOpenApi(MockHttpServletResponse response, int expectedStatus, String body) {
    ImmutableMap<String, ImmutableList<String>> headerMap =
        response.getHeaderNames().stream()
            .collect(
                toImmutableMap(
                    name -> name, name -> ImmutableList.copyOf(response.getHeaders(name))));
    contractValidator.assertValidResponse(
        "GET", "/api/auth/session", expectedStatus, response.getContentType(), body, headerMap);
  }

  private static void assertSecurityHeaders(MockHttpServletResponse response) {
    assertThat(response.getHeader(HttpHeaders.CACHE_CONTROL)).isEqualTo("no-store");
    assertThat(response.getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
    assertThat(response.getHeader("Referrer-Policy")).isEqualTo("no-referrer");
    assertThat(response.getHeader("Content-Security-Policy"))
        .isEqualTo("default-src 'none'; frame-ancestors 'none'");
    assertThat(response.getHeader("Permissions-Policy"))
        .isEqualTo(
            "accelerometer=(), camera=(), geolocation=(), gyroscope=(), magnetometer=(), "
                + "microphone=(), payment=(), usb=()");
  }

  private record Invocation(
      @Nullable TaytAuthenticatedPrincipal principal, boolean staleSessionCookiePresent) {}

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
    MutableAuthSessionService authSessionService() {
      return new MutableAuthSessionService();
    }

    @Bean
    ProfileService profileService() {
      return TestProfileStubs.unauthorizedProfileService();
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

  static final class MutableAuthSessionService implements AuthSessionService {
    private final List<Invocation> invocations = new ArrayList<>();
    private SessionLookupResult sessionResult =
        new SessionLookupResult.Unauthenticated(false, false);

    void reset() {
      invocations.clear();
      sessionResult = new SessionLookupResult.Unauthenticated(false, false);
    }

    @Override
    public SessionLookupResult inspectSession(
        @Nullable TaytAuthenticatedPrincipal principal, boolean staleSessionCookiePresent) {
      invocations.add(new Invocation(principal, staleSessionCookiePresent));
      return sessionResult;
    }
  }
}
