package org.larpconnect.tayt.api.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.api.ApiModuleConfiguration;
import org.larpconnect.tayt.api.profile.ProfileService;
import org.larpconnect.tayt.api.profile.PronounPresetService;
import org.larpconnect.tayt.api.profile.TestProfileStubs;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.availability.ApplicationAvailabilityBean;
import org.springframework.boot.health.registry.DefaultHealthContributorRegistry;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

@WebMvcTest
@AutoConfigureRestTestClient
@ContextConfiguration(classes = AuthWebMvcTest.SliceConfiguration.class)
final class AuthWebMvcTest {
  private static final PublicUserId PUBLIC_USER_ID =
      PublicUserId.parse("f47ac10b-58cc-4372-a567-0e02b2c3d479");

  private final RestTestClient restTestClient;
  private final MutableAuthService authService;
  private final OpenApiContractValidator contractValidator =
      OpenApiContractValidator.fromDefaultClasspath();

  @Autowired
  AuthWebMvcTest(RestTestClient restTestClient, MutableAuthService authService) {
    this.restTestClient = restTestClient;
    this.authService = authService;
  }

  @BeforeEach
  void resetStub() {
    authService.reset();
  }

  @Test
  void session_signedOutWithoutCookie_returnsOpenApiValid200Json() {
    authService.sessionResult = new SessionLookupResult.Unauthenticated(true, false);

    var result =
        restTestClient.get().uri("/api/auth/session").exchange().expectBody().returnResult();

    assertThat(result.getStatus().value()).isEqualTo(200);
    assertSecurityHeaders(result.getResponseHeaders());
    assertThat(result.getResponseHeaders().get(HttpHeaders.SET_COOKIE)).isNull();
    var body = readUtf8(result.getResponseBodyContent());
    assertThat(body).isEqualTo("{\"authenticated\":false,\"googleLoginEnabled\":true}");
    contractValidator.assertValidResponse(
        "GET",
        "/api/auth/session",
        200,
        formatContentType(result),
        body,
        OpenApiContractValidator.headerMap(result.getResponseHeaders().headerSet()));
  }

  @Test
  void session_staleCookie_returnsOpenApiValid200AndClearsCookie() {
    authService.sessionResult = new SessionLookupResult.Unauthenticated(false, true);

    var result =
        restTestClient
            .get()
            .uri("/api/auth/session")
            .header(HttpHeaders.COOKIE, "tayt_session=expired-token")
            .exchange()
            .expectBody()
            .returnResult();

    assertThat(authService.inspectedTokens).containsExactly("expired-token");
    assertThat(result.getStatus().value()).isEqualTo(200);
    assertThat(result.getResponseHeaders().getFirst(HttpHeaders.SET_COOKIE))
        .contains("tayt_session=", "Path=/", "Max-Age=0", "HttpOnly", "SameSite=Lax");
    var body = readUtf8(result.getResponseBodyContent());
    assertThat(body).isEqualTo("{\"authenticated\":false,\"googleLoginEnabled\":false}");
    contractValidator.assertValidResponse(
        "GET",
        "/api/auth/session",
        200,
        formatContentType(result),
        body,
        OpenApiContractValidator.headerMap(result.getResponseHeaders().headerSet()));
  }

  @Test
  void session_signedInCookie_returnsOpenApiValid200WithUuidV4PublicId() {
    var user = new AuthenticatedUserResponse(PUBLIC_USER_ID, "Morgan", "morgan@example.com", false);
    authService.sessionResult = new SessionLookupResult.Authenticated(true, user);

    var result =
        restTestClient
            .get()
            .uri("/api/auth/session")
            .header(HttpHeaders.COOKIE, "tayt_session=live-token")
            .exchange()
            .expectBody()
            .returnResult();

    assertThat(authService.inspectedTokens).containsExactly("live-token");
    assertThat(result.getStatus().value()).isEqualTo(200);
    assertThat(result.getResponseHeaders().get(HttpHeaders.SET_COOKIE)).isNull();
    var body = readUtf8(result.getResponseBodyContent());
    assertThat(body)
        .isEqualTo(
            "{\"authenticated\":true,\"googleLoginEnabled\":true,"
                + "\"user\":{\"id\":\"f47ac10b-58cc-4372-a567-0e02b2c3d479\","
                + "\"displayName\":\"Morgan\",\"primaryEmail\":\"morgan@example.com\","
                + "\"onboardingCompleted\":false}}");
    contractValidator.assertValidResponse(
        "GET",
        "/api/auth/session",
        200,
        formatContentType(result),
        body,
        OpenApiContractValidator.headerMap(result.getResponseHeaders().headerSet()));
  }

  @Test
  void initiateGoogleLogin_configured_returnsOpenApiValid302WithHeaders() {
    var target =
        URI.create(
            "https://accounts.google.com/o/oauth2/v2/auth?response_type=code&code_challenge_method=S256");
    authService.loginResult =
        new LoginStartResult.Redirect(target, "browser-binding-1", Duration.ofMinutes(10));

    var result =
        restTestClient.get().uri("/api/auth/login/google").exchange().expectBody().returnResult();

    assertThat(result.getStatus().value()).isEqualTo(302);
    assertThat(result.getResponseHeaders().getLocation()).isEqualTo(target);
    assertSecurityHeaders(result.getResponseHeaders());
    assertThat(result.getResponseHeaders().getFirst(HttpHeaders.SET_COOKIE))
        .contains(
            "tayt_oauth_state=browser-binding-1",
            "Path=/api/auth/callback/google",
            "Max-Age=600",
            "HttpOnly",
            "SameSite=Lax")
        .doesNotContain("Secure");
    contractValidator.assertValidResponse(
        "GET",
        "/api/auth/login/google",
        302,
        formatContentType(result),
        readUtf8(result.getResponseBodyContent()),
        OpenApiContractValidator.headerMap(result.getResponseHeaders().headerSet()));
  }

  @Test
  void initiateGoogleLogin_unconfigured_returnsOpenApiValid503ProblemDetail() {
    authService.loginResult =
        new LoginStartResult.Unavailable("Google OIDC login is not configured.");

    var result =
        restTestClient.get().uri("/api/auth/login/google").exchange().expectBody().returnResult();

    assertThat(result.getStatus().value()).isEqualTo(503);
    assertSecurityHeaders(result.getResponseHeaders());
    assertThat(result.getResponseHeaders().get(HttpHeaders.SET_COOKIE)).isNull();
    var body = readUtf8(result.getResponseBodyContent());
    assertThat(body).contains("\"instance\":\"/api/auth/login/google\"");
    contractValidator.assertValidResponse(
        "GET",
        "/api/auth/login/google",
        503,
        formatContentType(result),
        body,
        OpenApiContractValidator.headerMap(result.getResponseHeaders().headerSet()));
  }

  @Test
  void callbackGoogle_authenticated_setsSessionCookieAndPassesOpenApi302() {
    authService.callbackResult =
        new CallbackResult.Authenticated("fresh-opaque-token", Duration.ofHours(24));

    var result =
        restTestClient
            .get()
            .uri("/api/auth/callback/google?code=auth-code&state=csrf-state")
            .header(HttpHeaders.COOKIE, "tayt_oauth_state=binding-abc")
            .exchange()
            .expectBody()
            .returnResult();

    assertThat(authService.lastCallback)
        .isEqualTo(new CallbackInvocation("auth-code", "csrf-state", "binding-abc", null, null));
    assertThat(result.getStatus().value()).isEqualTo(302);
    assertThat(result.getResponseHeaders().getLocation()).isEqualTo(URI.create("/"));
    assertSecurityHeaders(result.getResponseHeaders());
    var setCookies = result.getResponseHeaders().getOrEmpty(HttpHeaders.SET_COOKIE);
    assertThat(setCookies).hasSize(2);
    assertThat(setCookies.get(0))
        .contains("tayt_session=fresh-opaque-token", "Path=/", "Max-Age=86400", "HttpOnly")
        .doesNotContain("Secure");
    assertThat(setCookies.get(1))
        .contains("tayt_oauth_state=", "Path=/api/auth/callback/google", "Max-Age=0", "HttpOnly")
        .doesNotContain("Secure");
    contractValidator.assertValidResponse(
        "GET",
        "/api/auth/callback/google",
        302,
        formatContentType(result),
        readUtf8(result.getResponseBodyContent()),
        OpenApiContractValidator.headerMap(result.getResponseHeaders().headerSet()));
  }

  @Test
  void callbackGoogle_badRequestAndUnauthorized_passOpenApiAndRespectClearCookieFlag() {
    authService.callbackResult =
        new CallbackResult.BadRequest("Upstream OAuth access_denied.", true);
    var r400 =
        restTestClient
            .get()
            .uri("/api/auth/callback/google?error=access_denied&error_description=User+denied")
            .header(HttpHeaders.COOKIE, "tayt_oauth_state=stale-binding")
            .exchange()
            .expectBody()
            .returnResult();
    assertThat(r400.getStatus().value()).isEqualTo(400);
    assertClearsOnlyOauthStateCookie(r400.getResponseHeaders());
    contractValidator.assertValidResponse(
        "GET",
        "/api/auth/callback/google",
        400,
        formatContentType(r400),
        readUtf8(r400.getResponseBodyContent()),
        OpenApiContractValidator.headerMap(r400.getResponseHeaders().headerSet()));

    authService.callbackResult = new CallbackResult.Unauthorized("State replay detected.", false);
    var r401 =
        restTestClient
            .get()
            .uri("/api/auth/callback/google?code=c&state=replayed")
            .exchange()
            .expectBody()
            .returnResult();
    assertThat(r401.getStatus().value()).isEqualTo(401);
    assertThat(r401.getResponseHeaders().get(HttpHeaders.SET_COOKIE)).isNull();
    contractValidator.assertValidResponse(
        "GET",
        "/api/auth/callback/google",
        401,
        formatContentType(r401),
        readUtf8(r401.getResponseBodyContent()),
        OpenApiContractValidator.headerMap(r401.getResponseHeaders().headerSet()));
  }

  @Test
  void callbackGoogle_conflictAndUnavailable_passOpenApiAndClearOauthStateCookie() {
    authService.callbackResult =
        new CallbackResult.Conflict("An account with this email address already exists", true);
    var r409 =
        restTestClient
            .get()
            .uri("/api/auth/callback/google?code=c&state=s")
            .exchange()
            .expectBody()
            .returnResult();
    assertThat(r409.getStatus().value()).isEqualTo(409);
    assertClearsOnlyOauthStateCookie(r409.getResponseHeaders());
    contractValidator.assertValidResponse(
        "GET",
        "/api/auth/callback/google",
        409,
        formatContentType(r409),
        readUtf8(r409.getResponseBodyContent()),
        OpenApiContractValidator.headerMap(r409.getResponseHeaders().headerSet()));

    authService.callbackResult = new CallbackResult.Unavailable("Google OIDC unconfigured.", true);
    var r503 =
        restTestClient
            .get()
            .uri("/api/auth/callback/google?code=c&state=s")
            .exchange()
            .expectBody()
            .returnResult();
    assertThat(r503.getStatus().value()).isEqualTo(503);
    assertClearsOnlyOauthStateCookie(r503.getResponseHeaders());
    contractValidator.assertValidResponse(
        "GET",
        "/api/auth/callback/google",
        503,
        formatContentType(r503),
        readUtf8(r503.getResponseBodyContent()),
        OpenApiContractValidator.headerMap(r503.getResponseHeaders().headerSet()));
  }

  @Test
  void logout_sameOriginAndOmittedHeaders_returnOpenApiValid204() {
    var result =
        restTestClient
            .post()
            .uri("/api/auth/logout")
            .header(HttpHeaders.ORIGIN, "http://localhost:8080")
            .header("Sec-Fetch-Site", "same-origin")
            .header(HttpHeaders.COOKIE, "tayt_session=session-to-revoke")
            .exchange()
            .expectBody()
            .returnResult();
    assertThat(authService.loggedOutTokens).containsExactly("session-to-revoke");
    assertThat(result.getStatus().value()).isEqualTo(204);
    assertSecurityHeaders(result.getResponseHeaders());
    assertThat(result.getResponseHeaders().getFirst(HttpHeaders.SET_COOKIE))
        .contains("tayt_session=", "Path=/", "Max-Age=0", "HttpOnly", "SameSite=Lax");
    contractValidator.assertValidResponse(
        "POST",
        "/api/auth/logout",
        204,
        formatContentType(result),
        readUtf8(result.getResponseBodyContent()),
        OpenApiContractValidator.headerMap(result.getResponseHeaders().headerSet()));

    var cliResult =
        restTestClient
            .post()
            .uri("/api/auth/logout")
            .header(HttpHeaders.COOKIE, "tayt_session=cli-session")
            .exchange()
            .expectBody()
            .returnResult();
    assertThat(authService.loggedOutTokens).containsExactly("session-to-revoke", "cli-session");
    assertThat(cliResult.getStatus().value()).isEqualTo(204);
  }

  @Test
  void logout_crossSiteSameSiteNoneOrDuplicateHeaders_returnsOpenApiValid403() {
    assertLogoutForbidden(List.of("https://attacker.example"), List.of("cross-site"));
    assertLogoutForbidden(List.of("http://localhost:8080"), List.of("same-site"));
    assertLogoutForbidden(List.of("http://localhost:8080"), List.of("none"));
    assertLogoutForbidden(List.of("https://attacker.example"), List.of("same-origin"));
    assertLogoutForbidden(
        List.of("http://localhost:8080", "http://localhost:8080"), List.of("same-origin"));
    assertLogoutForbidden(List.of("http://localhost:8080"), List.of("same-origin", "same-origin"));
    assertThat(authService.loggedOutTokens).isEmpty();
  }

  private void assertLogoutForbidden(List<String> origins, List<String> secFetchSites) {
    var result =
        restTestClient
            .post()
            .uri("/api/auth/logout")
            .headers(headers -> {
              headers.addAll(HttpHeaders.ORIGIN, origins);
              headers.addAll("Sec-Fetch-Site", secFetchSites);
              headers.add(HttpHeaders.COOKIE, "tayt_session=keep-me");
            })
            .exchange()
            .expectBody()
            .returnResult();
    assertThat(result.getStatus().value()).isEqualTo(403);
    assertSecurityHeaders(result.getResponseHeaders());
    assertThat(result.getResponseHeaders().get(HttpHeaders.SET_COOKIE)).isNull();
    var body = readUtf8(result.getResponseBodyContent());
    assertThat(body).contains("\"instance\":\"/api/auth/logout\"");
    contractValidator.assertValidResponse(
        "POST",
        "/api/auth/logout",
        403,
        formatContentType(result),
        body,
        OpenApiContractValidator.headerMap(result.getResponseHeaders().headerSet()));
  }

  private static void assertSecurityHeaders(HttpHeaders headers) {
    assertThat(headers.getCacheControl()).isEqualTo("no-store");
    assertThat(headers.getFirst("X-Content-Type-Options")).isEqualTo("nosniff");
    assertThat(headers.getFirst("Referrer-Policy")).isEqualTo("no-referrer");
    assertThat(headers.getFirst("Content-Security-Policy"))
        .isEqualTo("default-src 'none'; frame-ancestors 'none'");
    assertThat(headers.getFirst("Permissions-Policy"))
        .isEqualTo(
            "accelerometer=(), camera=(), geolocation=(), gyroscope=(), magnetometer=(), "
                + "microphone=(), payment=(), usb=()");
  }

  private static void assertClearsOnlyOauthStateCookie(HttpHeaders headers) {
    assertThat(headers.get(HttpHeaders.SET_COOKIE))
        .singleElement()
        .asString()
        .contains("tayt_oauth_state=", "Path=/api/auth/callback/google", "Max-Age=0", "HttpOnly")
        .doesNotContain("tayt_session=");
  }

  private static String readUtf8(byte @Nullable [] bytes) {
    return bytes == null ? "" : new String(bytes, StandardCharsets.UTF_8);
  }

  private static @Nullable String formatContentType(EntityExchangeResult<byte[]> result) {
    var mediaType = result.getResponseHeaders().getContentType();
    return mediaType == null ? null : mediaType.toString();
  }

  private record CallbackInvocation(
      @Nullable String code,
      @Nullable String state,
      @Nullable String rawBindingToken,
      @Nullable String error,
      @Nullable String errorDescription) {}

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
    MutableAuthService authService() {
      return new MutableAuthService();
    }

    @Bean
    ProfileService profileService() {
      return TestProfileStubs.unauthorizedProfileService();
    }

    @Bean
    PronounPresetService pronounPresetService() {
      return TestProfileStubs.unauthorizedPronounPresetService();
    }
  }

  static final class MutableAuthService implements AuthService {
    private final List<@Nullable String> inspectedTokens = new ArrayList<>();
    private final List<@Nullable String> loggedOutTokens = new ArrayList<>();
    private SessionLookupResult sessionResult =
        new SessionLookupResult.Unauthenticated(false, false);
    private LoginStartResult loginResult = new LoginStartResult.Unavailable("Unconfigured");
    private CallbackResult callbackResult = new CallbackResult.Unavailable("Unconfigured", false);
    private @Nullable CallbackInvocation lastCallback;

    void reset() {
      inspectedTokens.clear();
      loggedOutTokens.clear();
      sessionResult = new SessionLookupResult.Unauthenticated(false, false);
      loginResult = new LoginStartResult.Unavailable("Unconfigured");
      callbackResult = new CallbackResult.Unavailable("Unconfigured", false);
      lastCallback = null;
    }

    @Override
    public SessionLookupResult inspectSession(@Nullable String rawSessionToken) {
      inspectedTokens.add(rawSessionToken);
      return sessionResult;
    }

    @Override
    public LoginStartResult initiateGoogleLogin() {
      return loginResult;
    }

    @Override
    public CallbackResult completeGoogleCallback(
        @Nullable String code,
        @Nullable String state,
        @Nullable String rawBindingToken,
        @Nullable String error,
        @Nullable String errorDescription) {
      lastCallback = new CallbackInvocation(code, state, rawBindingToken, error, errorDescription);
      return callbackResult;
    }

    @Override
    public void logout(@Nullable String rawSessionToken) {
      loggedOutTokens.add(rawSessionToken);
    }
  }
}
