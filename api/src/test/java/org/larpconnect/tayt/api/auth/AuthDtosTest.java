package org.larpconnect.tayt.api.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.api.TestOpenApiValidators;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import tools.jackson.databind.json.JsonMapper;

final class AuthDtosTest {
  private static final UserId SAMPLE_USER_ID = UserId.parse("01960b6a-7e20-7c10-8000-000000000010");
  private static final PublicUserId SAMPLE_PUBLIC_ID =
      PublicUserId.parse("f47ac10b-58cc-4372-a567-0e02b2c3d479");
  private static final JsonMapper jsonMapper = JsonMapper.builder().build();
  private static final OpenApiContractValidator contractValidator =
      TestOpenApiValidators.defaultValidator();

  @Test
  void taytAuthenticatedPrincipal_getName_returnsExternalUuidV4NeverInternalUserId() {
    var principal = new TaytAuthenticatedPrincipal(SAMPLE_USER_ID, SAMPLE_PUBLIC_ID);

    assertThat(principal.userId()).isEqualTo(SAMPLE_USER_ID);
    assertThat(principal.publicId()).isEqualTo(SAMPLE_PUBLIC_ID);
    assertThat(principal.getName())
        .isEqualTo("f47ac10b-58cc-4372-a567-0e02b2c3d479")
        .doesNotContain(SAMPLE_USER_ID.value().toString());
  }

  @Test
  void authCeremonyRoutes_all_listsFilterOwnedOidcAndLogoutRoutes() {
    assertThat(AuthCeremonyRoutes.ALL)
        .containsExactlyInAnyOrder(
            new AuthCeremonyRoutes.CeremonyRoute("GET", "/api/auth/login/google"),
            new AuthCeremonyRoutes.CeremonyRoute("GET", "/api/auth/callback/google"),
            new AuthCeremonyRoutes.CeremonyRoute("POST", "/api/auth/logout"));
  }

  @Test
  void authenticatedUserResponse_validFields_serializesPublicUserIdAsUuidV4String() {
    var user =
        new AuthenticatedUserResponse(
            SAMPLE_PUBLIC_ID, "Morgan", "morgan@example.com", true, false);

    var json = jsonMapper.writeValueAsString(user);

    assertThat(json)
        .isEqualTo(
            "{\"id\":\"f47ac10b-58cc-4372-a567-0e02b2c3d479\","
                + "\"displayName\":\"Morgan\",\"primaryEmail\":\"morgan@example.com\","
                + "\"onboardingCompleted\":true,\"instanceAdmin\":false}");
  }

  @Test
  void authenticatedUserResponse_invalidFields_throwsIllegalArgumentException() {
    assertThatThrownBy(() ->
            new AuthenticatedUserResponse(
                SAMPLE_PUBLIC_ID, "   ", "morgan@example.com", false, false))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("displayName");
    assertInvalidEmail("");
    assertInvalidEmail("  ");
    assertInvalidEmail("a@");
    assertInvalidEmail("@example.com");
    assertInvalidEmail("no-at.example.com");
    assertInvalidEmail("a@b@example.com");
    assertInvalidEmail("morgan@localhost");
    assertInvalidEmail("morgan@.example.com");
    assertInvalidEmail("morgan@example.com.");
    assertInvalidEmail("morgan@example..com");
    assertInvalidEmail("morgan @example.com");
    assertInvalidEmail("morgan\u00A0@example.com");
    assertInvalidEmail("morgan\u0085@example.com");
    assertInvalidEmail("morgan\u202E@example.com");
  }

  private static void assertInvalidEmail(String email) {
    assertThatThrownBy(
            () -> new AuthenticatedUserResponse(SAMPLE_PUBLIC_ID, "Morgan", email, false, false))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("primaryEmail");
  }

  @Test
  void authenticatedUserResponse_oversizedOrControlChars_throwsIllegalArgumentException() {
    assertThatThrownBy(() ->
            new AuthenticatedUserResponse(
                SAMPLE_PUBLIC_ID, "a".repeat(201), "morgan@example.com", false, false))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new AuthenticatedUserResponse(
                SAMPLE_PUBLIC_ID, "Bad\nName", "morgan@example.com", false, false))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new AuthenticatedUserResponse(
                SAMPLE_PUBLIC_ID, "Bad\u007FName", "morgan@example.com", false, false))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new AuthenticatedUserResponse(
                SAMPLE_PUBLIC_ID, "Morgan", "a".repeat(244) + "@example.com", false, false))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new AuthenticatedUserResponse(
                SAMPLE_PUBLIC_ID, "Morgan", "a\u0000b@example.com", false, false))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void studioRegistrationPolicyResponse_invalidBounds_throwsIllegalArgumentException() {
    assertThatThrownBy(() ->
            new StudioRegistrationPolicyResponse(
                StudioRegistrationMode.ADMIN_ONLY, 0, 0, false, 1, 0, false))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("maxOwnedStudiosPerUser");
    assertThatThrownBy(() ->
            new StudioRegistrationPolicyResponse(
                StudioRegistrationMode.SELF_SERVE, 3, -1, false, 1, 0, false))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("ownedStudioCount");
    assertThatThrownBy(() ->
            new StudioRegistrationPolicyResponse(
                StudioRegistrationMode.ADMIN_APPROVAL, 3, 0, false, 0, 0, false))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("maxOpenRequestsPerUser");
    assertThatThrownBy(() ->
            new StudioRegistrationPolicyResponse(
                StudioRegistrationMode.ADMIN_APPROVAL, 3, 0, false, 1, -1, false))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("openRequestCount");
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
  void authSessionResponse_authenticated_serializesClosedJsonWithPublicUserAndStudioPolicy() {
    var user =
        new AuthenticatedUserResponse(
            SAMPLE_PUBLIC_ID, "Morgan", "morgan@example.com", false, true);
    var policy =
        new StudioRegistrationPolicyResponse(
            StudioRegistrationMode.SELF_SERVE, 3, 1, true, 1, 0, false);
    AuthSessionResponse response = new AuthSessionResponse.Authenticated(true, user, policy);

    var json = jsonMapper.writeValueAsString(response);

    assertThat(response.authenticated()).isTrue();
    assertThat(response.googleLoginEnabled()).isTrue();
    assertThat(json)
        .isEqualTo(
            "{\"authenticated\":true,\"googleLoginEnabled\":true,"
                + "\"user\":{\"id\":\"f47ac10b-58cc-4372-a567-0e02b2c3d479\","
                + "\"displayName\":\"Morgan\",\"primaryEmail\":\"morgan@example.com\","
                + "\"onboardingCompleted\":false,\"instanceAdmin\":true},"
                + "\"studioRegistration\":{\"mode\":\"SELF_SERVE\","
                + "\"maxOwnedStudiosPerUser\":3,\"ownedStudioCount\":1,"
                + "\"canCreateStudio\":true,\"maxOpenRequestsPerUser\":1,"
                + "\"openRequestCount\":0,\"canRequestStudio\":false}}");
    contractValidator.assertValidResponse(
        "GET", "/api/auth/session", 200, "application/json", json);
  }

  @Test
  void authSessionResponse_inviteOnlyAndAdminApprovalModes_serializeClosedJsonAndMatchOpenApi() {
    var user =
        new AuthenticatedUserResponse(
            SAMPLE_PUBLIC_ID, "Morgan", "morgan@example.com", true, false);
    var invitePolicy =
        new StudioRegistrationPolicyResponse(
            StudioRegistrationMode.INVITE_ONLY, 3, 0, false, 1, 0, false);
    var inviteJson =
        jsonMapper.writeValueAsString(
            new AuthSessionResponse.Authenticated(true, user, invitePolicy));
    assertThat(inviteJson)
        .contains("\"mode\":\"INVITE_ONLY\"")
        .contains("\"canCreateStudio\":false");
    contractValidator.assertValidResponse(
        "GET", "/api/auth/session", 200, "application/json", inviteJson);

    var approvalPolicy =
        new StudioRegistrationPolicyResponse(
            StudioRegistrationMode.ADMIN_APPROVAL, 3, 0, false, 1, 0, true);
    var approvalJson =
        jsonMapper.writeValueAsString(
            new AuthSessionResponse.Authenticated(true, user, approvalPolicy));
    assertThat(approvalJson)
        .contains("\"mode\":\"ADMIN_APPROVAL\"")
        .contains("\"canCreateStudio\":false")
        .contains("\"canRequestStudio\":true");
    contractValidator.assertValidResponse(
        "GET", "/api/auth/session", 200, "application/json", approvalJson);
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
}
