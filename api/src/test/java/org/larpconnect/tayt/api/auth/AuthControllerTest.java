package org.larpconnect.tayt.api.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

final class AuthControllerTest {
  private static final PublicUserId PUBLIC_USER_ID =
      PublicUserId.parse("f47ac10b-58cc-4372-a567-0e02b2c3d479");
  private static final AuthHttpSettings HTTP_SETTINGS =
      new AuthHttpSettings(
          URI.create("http://localhost:8080"),
          "tayt_session",
          Duration.ofHours(24),
          "tayt_oauth_state");

  @Test
  void session_unauthenticatedWithoutClear_returns200WithoutSetCookie() {
    var service = new RecordingAuthService();
    service.sessionResult = new SessionLookupResult.Unauthenticated(true, false);
    var controller = AuthController.create(service, HTTP_SETTINGS);

    var response = controller.session(new HttpHeaders());

    assertThat(service.inspectedTokens).containsExactly((String) null);
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
    assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
    assertThat(response.getHeaders().get(HttpHeaders.SET_COOKIE)).isNull();
    assertThat(response.getBody()).isEqualTo(new AuthSessionResponse.Unauthenticated(true));
  }

  @Test
  void session_staleCookie_returns200AndClearsCookie() {
    var service = new RecordingAuthService();
    service.sessionResult = new SessionLookupResult.Unauthenticated(false, true);
    var controller = AuthController.create(service, HTTP_SETTINGS);
    var headers = new HttpHeaders();
    headers.add(HttpHeaders.COOKIE, "tayt_session=stale-token");

    var response = controller.session(headers);

    assertThat(service.inspectedTokens).containsExactly("stale-token");
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(response.getHeaders().getFirst(HttpHeaders.SET_COOKIE))
        .contains("tayt_session=")
        .contains("Max-Age=0");
    assertThat(response.getBody()).isEqualTo(new AuthSessionResponse.Unauthenticated(false));
  }

  @Test
  void session_authenticated_returns200WithPublicUserAndNoSetCookie() {
    var user = new AuthenticatedUserResponse(PUBLIC_USER_ID, "Morgan", "morgan@example.com", false);
    var service = new RecordingAuthService();
    service.sessionResult = new SessionLookupResult.Authenticated(true, user);
    var controller = AuthController.create(service, HTTP_SETTINGS);
    var headers = new HttpHeaders();
    headers.add(HttpHeaders.COOKIE, "tayt_session=valid-token");

    var response = controller.session(headers);

    assertThat(service.inspectedTokens).containsExactly("valid-token");
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(response.getHeaders().get(HttpHeaders.SET_COOKIE)).isNull();
    assertThat(response.getBody()).isEqualTo(new AuthSessionResponse.Authenticated(true, user));
  }

  @Test
  void initiateGoogleLogin_redirect_returns302WithLocationAndOauthStateCookie() {
    var service = new RecordingAuthService();
    var redirectTarget = URI.create("https://accounts.google.com/o/oauth2/v2/auth?state=abc");
    service.loginResult =
        new LoginStartResult.Redirect(redirectTarget, "binding-token-1", Duration.ofMinutes(10));
    var controller = AuthController.create(service, HTTP_SETTINGS);

    var response = controller.initiateGoogleLogin();

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FOUND);
    assertThat(response.getHeaders().getLocation()).isEqualTo(redirectTarget);
    assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
    assertThat(response.getHeaders().getFirst(HttpHeaders.SET_COOKIE))
        .contains("tayt_oauth_state=binding-token-1")
        .contains("Path=/api/auth/callback/google")
        .contains("Max-Age=600")
        .contains("HttpOnly")
        .contains("SameSite=Lax");
  }

  @Test
  void initiateGoogleLogin_unavailable_returns503ProblemWithoutSetCookie() {
    var service = new RecordingAuthService();
    service.loginResult = new LoginStartResult.Unavailable("Google OIDC is not configured.");
    var controller = AuthController.create(service, HTTP_SETTINGS);

    var response = controller.initiateGoogleLogin();

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    assertThat(response.getHeaders().getContentType())
        .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    assertThat(response.getHeaders().get(HttpHeaders.SET_COOKIE)).isNull();
    assertThat(response.getBody())
        .isEqualTo(
            new AuthProblemResponse(
                AuthHttpResponseFactory.ABOUT_BLANK_TYPE,
                "Service Unavailable",
                503,
                "Google OIDC is not configured.",
                URI.create(AuthController.GOOGLE_LOGIN_PATH)));
  }

  @Test
  void handleGoogleCallback_authenticated_emitsSessionCookieAndClearsOauthStateCookie() {
    var service = new RecordingAuthService();
    service.callbackResult = new CallbackResult.Authenticated("minted-token", Duration.ofHours(24));
    var controller = AuthController.create(service, HTTP_SETTINGS);
    var headers = new HttpHeaders();
    headers.add(HttpHeaders.COOKIE, "tayt_oauth_state=browser-bind-1");

    var response = controller.handleGoogleCallback("code-1", "state-1", null, null, headers);

    assertThat(service.callbackBindingTokens).containsExactly("browser-bind-1");
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FOUND);
    assertThat(response.getHeaders().getLocation()).isEqualTo(URI.create("/"));
    var setCookies = response.getHeaders().getOrEmpty(HttpHeaders.SET_COOKIE);
    assertThat(setCookies).hasSize(2);
    assertThat(setCookies.get(0))
        .contains("tayt_session=minted-token")
        .contains("Path=/")
        .contains("HttpOnly")
        .contains("SameSite=Lax")
        .contains("Max-Age=86400");
    assertThat(setCookies.get(1))
        .contains("tayt_oauth_state=")
        .contains("Path=/api/auth/callback/google")
        .contains("Max-Age=0")
        .contains("HttpOnly")
        .contains("SameSite=Lax");
  }

  @Test
  void handleGoogleCallback_badRequestWithoutConsumedHandshake_doesNotClearOauthStateCookie() {
    var service = new RecordingAuthService();
    service.callbackResult = new CallbackResult.BadRequest("Missing code parameter.", false);
    var controller = AuthController.create(service, HTTP_SETTINGS);

    var response =
        controller.handleGoogleCallback(
            null, "state-1", "access_denied", "User cancelled", new HttpHeaders());

    assertThat(service.callbackBindingTokens).containsExactly((String) null);
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(response.getHeaders().getContentType())
        .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    assertThat(response.getHeaders().get(HttpHeaders.SET_COOKIE)).isNull();
  }

  @Test
  void handleGoogleCallback_badRequestWithConsumedHandshake_clearsOauthStateCookie() {
    var service = new RecordingAuthService();
    service.callbackResult = new CallbackResult.BadRequest("Upstream error.", true);
    var controller = AuthController.create(service, HTTP_SETTINGS);

    var response =
        controller.handleGoogleCallback(
            null, "state-1", "access_denied", "User cancelled", new HttpHeaders());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(response.getHeaders().get(HttpHeaders.SET_COOKIE))
        .singleElement()
        .asString()
        .contains("tayt_oauth_state=", "Path=/api/auth/callback/google", "Max-Age=0");
  }

  @Test
  void handleGoogleCallback_unauthorized_respectsClearOauthStateCookieFlag() {
    var service = new RecordingAuthService();
    service.callbackResult = new CallbackResult.Unauthorized("Invalid or expired state.", false);
    var controller = AuthController.create(service, HTTP_SETTINGS);

    var response =
        controller.handleGoogleCallback("code-1", "bad-state", null, null, new HttpHeaders());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    assertThat(response.getHeaders().get(HttpHeaders.SET_COOKIE)).isNull();
  }

  @Test
  void handleGoogleCallback_conflict_returns409ProblemAndClearsOauthStateCookie() {
    var service = new RecordingAuthService();
    service.callbackResult = new CallbackResult.Conflict("Account email already registered.", true);
    var controller = AuthController.create(service, HTTP_SETTINGS);

    var response =
        controller.handleGoogleCallback("code-1", "state-1", null, null, new HttpHeaders());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(response.getHeaders().get(HttpHeaders.SET_COOKIE))
        .singleElement()
        .asString()
        .contains("tayt_oauth_state=", "Path=/api/auth/callback/google", "Max-Age=0");
  }

  @Test
  void handleGoogleCallback_unavailable_returns503ProblemAndClearsOauthStateCookie() {
    var service = new RecordingAuthService();
    service.callbackResult = new CallbackResult.Unavailable("OIDC discovery unreachable.", true);
    var controller = AuthController.create(service, HTTP_SETTINGS);

    var response =
        controller.handleGoogleCallback("code-1", "state-1", null, null, new HttpHeaders());

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    assertThat(response.getHeaders().get(HttpHeaders.SET_COOKIE))
        .singleElement()
        .asString()
        .contains("tayt_oauth_state=")
        .contains("Path=/api/auth/callback/google")
        .contains("Max-Age=0");
  }

  @Test
  void logout_crossSiteOrigin_returns403WithoutRevokingSession() {
    var service = new RecordingAuthService();
    var controller = AuthController.create(service, HTTP_SETTINGS);
    var headers = new HttpHeaders();
    headers.add(HttpHeaders.ORIGIN, "https://evil.example");
    headers.add("Sec-Fetch-Site", "cross-site");
    headers.add(HttpHeaders.COOKIE, "tayt_session=active-token");

    var response = controller.logout(headers);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(response.getHeaders().getContentType())
        .isEqualTo(MediaType.APPLICATION_PROBLEM_JSON);
    assertThat(response.getHeaders().get(HttpHeaders.SET_COOKIE)).isNull();
    assertThat(service.loggedOutTokens).isEmpty();
  }

  @Test
  void logout_noneFetchSiteOrDuplicateOrigin_returns403WithoutRevokingSession() {
    var noneFetchSiteHeaders = new HttpHeaders();
    noneFetchSiteHeaders.add(HttpHeaders.ORIGIN, "http://localhost:8080");
    noneFetchSiteHeaders.add("Sec-Fetch-Site", "none");
    noneFetchSiteHeaders.add(HttpHeaders.COOKIE, "tayt_session=active-token");
    var duplicateOriginHeaders = new HttpHeaders();
    duplicateOriginHeaders.add(HttpHeaders.ORIGIN, "http://localhost:8080");
    duplicateOriginHeaders.add(HttpHeaders.ORIGIN, "http://localhost:8080");
    duplicateOriginHeaders.add("Sec-Fetch-Site", "same-origin");
    var service = new RecordingAuthService();
    var controller = AuthController.create(service, HTTP_SETTINGS);

    var noneResponse = controller.logout(noneFetchSiteHeaders);
    var duplicateResponse = controller.logout(duplicateOriginHeaders);

    assertThat(noneResponse.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(duplicateResponse.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(service.loggedOutTokens).isEmpty();
  }

  @Test
  void logout_sameOrigin_revokesSessionAndClearsCookie() {
    var service = new RecordingAuthService();
    var controller = AuthController.create(service, HTTP_SETTINGS);
    var headers = new HttpHeaders();
    headers.add(HttpHeaders.ORIGIN, "http://localhost:8080");
    headers.add("Sec-Fetch-Site", "same-origin");
    headers.add(HttpHeaders.COOKIE, "tayt_session=active-token");

    var response = controller.logout(headers);

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NO_CONTENT);
    assertThat(response.getHeaders().getFirst(HttpHeaders.SET_COOKIE))
        .contains("tayt_session=")
        .contains("Max-Age=0");
    assertThat(service.loggedOutTokens).containsExactly("active-token");
  }

  private static final class RecordingAuthService implements AuthService {
    private final List<@Nullable String> inspectedTokens = new ArrayList<>();
    private final List<@Nullable String> loggedOutTokens = new ArrayList<>();
    private final List<@Nullable String> callbackBindingTokens = new ArrayList<>();
    private SessionLookupResult sessionResult =
        new SessionLookupResult.Unauthenticated(false, false);
    private LoginStartResult loginResult = new LoginStartResult.Unavailable("Unconfigured");
    private CallbackResult callbackResult = new CallbackResult.Unavailable("Unconfigured", false);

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
      callbackBindingTokens.add(rawBindingToken);
      return callbackResult;
    }

    @Override
    public void logout(@Nullable String rawSessionToken) {
      loggedOutTokens.add(rawSessionToken);
    }
  }
}
