package org.larpconnect.tayt.api.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.UserId;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

final class AuthControllerTest {
  private static final UserId USER_ID = UserId.parse("01960b6a-7e20-7c10-8000-000000000010");
  private static final PublicUserId PUBLIC_USER_ID =
      PublicUserId.parse("f47ac10b-58cc-4372-a567-0e02b2c3d479");
  private static final TaytAuthenticatedPrincipal PRINCIPAL =
      new TaytAuthenticatedPrincipal(USER_ID, PUBLIC_USER_ID);
  private static final AuthHttpSettings HTTP_SETTINGS =
      new AuthHttpSettings(
          URI.create("http://localhost:8080"),
          "tayt_session",
          Duration.ofHours(24),
          "tayt_oauth_state");

  @Test
  void session_unauthenticatedWithoutCookie_returns200WithoutSetCookie() {
    var service = new RecordingAuthSessionService();
    service.sessionResult = new SessionLookupResult.Unauthenticated(true, false);
    var controller = AuthController.create(service, HTTP_SETTINGS);

    var response = controller.session(null, new HttpHeaders());

    assertThat(service.invocations).containsExactly(new Invocation(null, false));
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(response.getHeaders().getContentType()).isEqualTo(MediaType.APPLICATION_JSON);
    assertThat(response.getHeaders().getCacheControl()).isEqualTo("no-store");
    assertThat(response.getHeaders().get(HttpHeaders.SET_COOKIE)).isNull();
    assertThat(response.getBody()).isEqualTo(new AuthSessionResponse.Unauthenticated(true));
  }

  @Test
  void session_staleCookie_returns200AndClearsCookie() {
    var service = new RecordingAuthSessionService();
    service.sessionResult = new SessionLookupResult.Unauthenticated(false, true);
    var controller = AuthController.create(service, HTTP_SETTINGS);
    var headers = new HttpHeaders();
    headers.add(HttpHeaders.COOKIE, "tayt_session=stale-token");

    var response = controller.session(null, headers);

    assertThat(service.invocations).containsExactly(new Invocation(null, true));
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(response.getHeaders().getFirst(HttpHeaders.SET_COOKIE))
        .contains("tayt_session=")
        .contains("Max-Age=0");
    assertThat(response.getBody()).isEqualTo(new AuthSessionResponse.Unauthenticated(false));
  }

  @Test
  void session_authenticated_returns200WithPublicUserAndNoSetCookie() {
    var user =
        new AuthenticatedUserResponse(PUBLIC_USER_ID, "Morgan", "morgan@example.com", false, true);
    var policy =
        new StudioRegistrationPolicyResponse(
            StudioRegistrationMode.ADMIN_ONLY, 3, 0, true, 1, 0, false);
    var service = new RecordingAuthSessionService();
    service.sessionResult = new SessionLookupResult.Authenticated(true, user, policy);
    var controller = AuthController.create(service, HTTP_SETTINGS);
    var headers = new HttpHeaders();
    headers.add(HttpHeaders.COOKIE, "tayt_session=valid-token");

    var response = controller.session(PRINCIPAL, headers);

    assertThat(service.invocations).containsExactly(new Invocation(PRINCIPAL, true));
    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(response.getHeaders().get(HttpHeaders.SET_COOKIE)).isNull();
    assertThat(response.getBody())
        .isEqualTo(new AuthSessionResponse.Authenticated(true, user, policy));
  }

  private record Invocation(
      @Nullable TaytAuthenticatedPrincipal principal, boolean staleSessionCookiePresent) {}

  private static final class RecordingAuthSessionService implements AuthSessionService {
    private final List<Invocation> invocations = new ArrayList<>();
    private SessionLookupResult sessionResult =
        new SessionLookupResult.Unauthenticated(false, false);

    @Override
    public SessionLookupResult inspectSession(
        @Nullable TaytAuthenticatedPrincipal principal, boolean staleSessionCookiePresent) {
      invocations.add(new Invocation(principal, staleSessionCookiePresent));
      return sessionResult;
    }
  }
}
