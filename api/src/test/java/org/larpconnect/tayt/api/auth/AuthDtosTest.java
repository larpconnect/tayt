package org.larpconnect.tayt.api.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import tools.jackson.databind.json.JsonMapper;

final class AuthDtosTest {
  private static final PublicUserId SAMPLE_PUBLIC_ID =
      PublicUserId.parse("f47ac10b-58cc-4372-a567-0e02b2c3d479");
  private static final JsonMapper jsonMapper = JsonMapper.builder().build();
  private static final OpenApiContractValidator contractValidator =
      OpenApiContractValidator.fromDefaultClasspath();

  @Test
  void authenticatedUserResponse_validFields_serializesPublicUserIdAsUuidV4String() {
    var user = new AuthenticatedUserResponse(SAMPLE_PUBLIC_ID, "Morgan", "morgan@example.com");

    var json = jsonMapper.writeValueAsString(user);

    assertThat(json)
        .isEqualTo(
            "{\"id\":\"f47ac10b-58cc-4372-a567-0e02b2c3d479\","
                + "\"displayName\":\"Morgan\",\"primaryEmail\":\"morgan@example.com\"}");
  }

  @Test
  void authenticatedUserResponse_invalidFields_throwsIllegalArgumentException() {
    assertThatThrownBy(
            () -> new AuthenticatedUserResponse(SAMPLE_PUBLIC_ID, "   ", "morgan@example.com"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("displayName");
    assertThatThrownBy(() -> new AuthenticatedUserResponse(SAMPLE_PUBLIC_ID, "Morgan", ""))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("primaryEmail");
    assertThatThrownBy(() -> new AuthenticatedUserResponse(SAMPLE_PUBLIC_ID, "Morgan", "  "))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("primaryEmail");
    assertThatThrownBy(() -> new AuthenticatedUserResponse(SAMPLE_PUBLIC_ID, "Morgan", "a@"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("primaryEmail");
    assertThatThrownBy(
            () -> new AuthenticatedUserResponse(SAMPLE_PUBLIC_ID, "Morgan", "@example.com"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("primaryEmail");
    assertThatThrownBy(
            () -> new AuthenticatedUserResponse(SAMPLE_PUBLIC_ID, "Morgan", "no-at.example.com"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("primaryEmail");
    assertThatThrownBy(
            () -> new AuthenticatedUserResponse(SAMPLE_PUBLIC_ID, "Morgan", "a@b@example.com"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("primaryEmail");
    assertThatThrownBy(
            () -> new AuthenticatedUserResponse(SAMPLE_PUBLIC_ID, "Morgan", "morgan@localhost"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("primaryEmail");
    assertThatThrownBy(
            () -> new AuthenticatedUserResponse(SAMPLE_PUBLIC_ID, "Morgan", "morgan@.example.com"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("primaryEmail");
    assertThatThrownBy(
            () -> new AuthenticatedUserResponse(SAMPLE_PUBLIC_ID, "Morgan", "morgan@example.com."))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("primaryEmail");
    assertThatThrownBy(
            () -> new AuthenticatedUserResponse(SAMPLE_PUBLIC_ID, "Morgan", "morgan@example..com"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("primaryEmail");
    assertThatThrownBy(
            () -> new AuthenticatedUserResponse(SAMPLE_PUBLIC_ID, "Morgan", "morgan @example.com"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("primaryEmail");
  }

  @Test
  void authenticatedUserResponse_oversizedOrControlChars_throwsIllegalArgumentException() {
    assertThatThrownBy(() ->
            new AuthenticatedUserResponse(SAMPLE_PUBLIC_ID, "a".repeat(201), "morgan@example.com"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new AuthenticatedUserResponse(SAMPLE_PUBLIC_ID, "Bad\nName", "morgan@example.com"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new AuthenticatedUserResponse(SAMPLE_PUBLIC_ID, "Bad\u007FName", "morgan@example.com"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new AuthenticatedUserResponse(
                SAMPLE_PUBLIC_ID, "Morgan", "a".repeat(244) + "@example.com"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> new AuthenticatedUserResponse(SAMPLE_PUBLIC_ID, "Morgan", "a\u0000b@example.com"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void authSessionResponse_unauthenticated_serializesClosedJsonWithoutUserField() {
    AuthSessionResponse response = new AuthSessionResponse.Unauthenticated(true);

    var json = jsonMapper.writeValueAsString(response);

    assertThat(response.authenticated()).isFalse();
    assertThat(response.googleLoginEnabled()).isTrue();
    assertThat(json).isEqualTo("{\"authenticated\":false,\"googleLoginEnabled\":true}");
    contractValidator.assertValidResponse(
        "GET", "/api/auth/session", 200, "application/json", json);
  }

  @Test
  void authSessionResponse_authenticated_serializesClosedJsonWithPublicUser() {
    var user = new AuthenticatedUserResponse(SAMPLE_PUBLIC_ID, "Morgan", "morgan@example.com");
    AuthSessionResponse response = new AuthSessionResponse.Authenticated(true, user);

    var json = jsonMapper.writeValueAsString(response);

    assertThat(response.authenticated()).isTrue();
    assertThat(response.googleLoginEnabled()).isTrue();
    assertThat(json)
        .isEqualTo(
            "{\"authenticated\":true,\"googleLoginEnabled\":true,"
                + "\"user\":{\"id\":\"f47ac10b-58cc-4372-a567-0e02b2c3d479\","
                + "\"displayName\":\"Morgan\",\"primaryEmail\":\"morgan@example.com\"}}");
    contractValidator.assertValidResponse(
        "GET", "/api/auth/session", 200, "application/json", json);
  }

  @Test
  void authProblemResponse_validFields_serializesOpenApiValidProblemDetail() {
    var problem =
        new AuthProblemResponse(
            URI.create("about:blank"),
            "Service Unavailable",
            503,
            "Google OIDC is not configured.",
            URI.create("/api/auth/login/google"));

    var json = jsonMapper.writeValueAsString(problem);

    contractValidator.assertValidResponse(
        "GET", "/api/auth/login/google", 503, "application/problem+json", json);
  }

  @Test
  void authProblemResponse_invalidFields_throwsIllegalArgumentException() {
    var type = URI.create("about:blank");
    var instance = URI.create("/api/auth/logout");

    assertThatThrownBy(() -> new AuthProblemResponse(type, "Bad", 399, "detail", instance))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new AuthProblemResponse(type, "Bad", 600, "detail", instance))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> new AuthProblemResponse(URI.create(""), "Bad", 400, "detail", instance))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new AuthProblemResponse(type, " ", 400, "detail", instance))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new AuthProblemResponse(type, "Bad", 400, " ", instance))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new AuthProblemResponse(type, "Bad", 400, "detail", URI.create("")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> new AuthProblemResponse(type, "a".repeat(129), 400, "detail", instance))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new AuthProblemResponse(type, "Bad\r\nTitle", 400, "detail", instance))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void loginStartResult_validRedirect_redactsBindingTokenAndQueryStringInToString() {
    var redirect =
        new LoginStartResult.Redirect(
            URI.create("https://accounts.google.com/o/oauth2/v2/auth?state=secret&nonce=n1"),
            "secret-binding-token",
            Duration.ofMinutes(10));
    var plainRedirect =
        new LoginStartResult.Redirect(
            URI.create("https://accounts.google.com/o/oauth2/v2/auth"),
            "secret-binding-token",
            Duration.ofMinutes(10));

    assertThat(redirect.authorizationUri().getHost()).isEqualTo("accounts.google.com");
    assertThat(redirect.browserBindingToken()).isEqualTo("secret-binding-token");
    assertThat(redirect.browserBindingTtl()).isEqualTo(Duration.ofMinutes(10));
    assertThat(redirect.toString())
        .contains("https://accounts.google.com/o/oauth2/v2/auth?[REDACTED]")
        .contains("browserBindingToken=[REDACTED]")
        .contains("PT10M")
        .doesNotContain("secret-binding-token")
        .doesNotContain("state=secret")
        .doesNotContain("nonce=n1");
    assertThat(plainRedirect.toString())
        .contains("https://accounts.google.com/o/oauth2/v2/auth,")
        .doesNotContain("?[REDACTED]");
  }

  @Test
  void loginStartResult_validation_enforcesHttpUriBindingTokenPositiveTtlAndNonBlankDetail() {
    var httpRedirect =
        new LoginStartResult.Redirect(
            URI.create("http://oidc-stub:8080/authorize"),
            "binding-token-1",
            Duration.ofMinutes(5));
    var unavailable = new LoginStartResult.Unavailable("Not configured");

    assertThat(httpRedirect.authorizationUri().getHost()).isEqualTo("oidc-stub");
    assertThat(unavailable.detail()).isEqualTo("Not configured");

    assertThatThrownBy(() ->
            new LoginStartResult.Redirect(
                URI.create("/relative"), "binding-token", Duration.ofMinutes(5)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new LoginStartResult.Redirect(
                URI.create("ftp://accounts.google.com"), "binding-token", Duration.ofMinutes(5)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new LoginStartResult.Redirect(
                URI.create("https:///no-host"), "binding-token", Duration.ofMinutes(5)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new LoginStartResult.Redirect(
                URI.create("https://accounts.google.com/o/oauth2/v2/auth"),
                "  ",
                Duration.ofMinutes(5)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new LoginStartResult.Redirect(
                URI.create("https://accounts.google.com/o/oauth2/v2/auth"),
                "binding-token",
                Duration.ZERO))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new LoginStartResult.Redirect(
                URI.create("https://accounts.google.com/o/oauth2/v2/auth"),
                "binding-token",
                Duration.ofSeconds(-1)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new LoginStartResult.Unavailable("   "))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void callbackResult_authenticatedValidation_enforcesTokenTtlBoundsAndRedaction() {
    var authenticated =
        new CallbackResult.Authenticated("opaque-token", AuthHttpSettings.MAX_SESSION_TTL);

    assertThat(authenticated.rawSessionToken()).isEqualTo("opaque-token");
    assertThat(authenticated.sessionTtl()).isEqualTo(AuthHttpSettings.MAX_SESSION_TTL);
    assertThat(authenticated.toString())
        .contains("[REDACTED]", "PT720H")
        .doesNotContain("opaque-token");

    assertThatThrownBy(() -> new CallbackResult.Authenticated(" ", Duration.ofHours(1)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CallbackResult.Authenticated("tok", Duration.ZERO))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CallbackResult.Authenticated("tok", Duration.ofMillis(999)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CallbackResult.Authenticated("tok", Duration.ofDays(31)))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void callbackResult_errorDetailValidation_enforcesNonBlankMaxLengthAndControlChars() {
    var maxDetail = "d".repeat(AuthProblemResponse.MAX_DETAIL_LENGTH);
    var tooLong = "d".repeat(AuthProblemResponse.MAX_DETAIL_LENGTH + 1);

    assertThat(new CallbackResult.BadRequest(maxDetail, false).detail()).hasSize(1024);
    assertThat(new CallbackResult.Unauthorized(maxDetail, true).detail()).hasSize(1024);
    assertThat(new CallbackResult.Conflict(maxDetail, true).detail()).hasSize(1024);
    assertThat(new CallbackResult.Unavailable(maxDetail, false).detail()).hasSize(1024);

    assertThatThrownBy(() -> new CallbackResult.BadRequest(" ", false))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CallbackResult.BadRequest(tooLong, false))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CallbackResult.BadRequest("bad\ndetail", false))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CallbackResult.Unauthorized(" ", false))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CallbackResult.Unauthorized(tooLong, false))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CallbackResult.Unauthorized("bad\u007Fdetail", false))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CallbackResult.Conflict(" ", true))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CallbackResult.Conflict(tooLong, true))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CallbackResult.Conflict("bad\u0085detail", true))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CallbackResult.Unavailable(" ", false))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CallbackResult.Unavailable(tooLong, false))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new CallbackResult.Unavailable("bad\rdetail", false))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
