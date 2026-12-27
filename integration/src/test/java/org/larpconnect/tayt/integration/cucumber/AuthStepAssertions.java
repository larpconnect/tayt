package org.larpconnect.tayt.integration.cucumber;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableList;
import java.util.Locale;
import java.util.UUID;
import org.larpconnect.tayt.common.id.UuidVersions;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import tools.jackson.databind.json.JsonMapper;

final class AuthStepAssertions {

  private static final JsonMapper jsonMapper = JsonMapper.builder().build();

  private AuthStepAssertions() {}

  static void assertSignedOutViewValid(ComposeAuthBrowserSupport.SignedOutViewSnapshot view) {
    assertThat(view.healthStatus()).as("signed-out health status").isEqualTo("UP");
    assertThat(view.hasSignedOutView()).as("signed-out view present").isTrue();
    assertThat(view.hasGoogleLoginLink()).as("Google login link present").isTrue();
    assertThat(view.loginHref()).as("Google login href").isEqualTo("/api/auth/login/google");
    assertThat(view.hasOnboardingView()).as("onboarding view omitted").isFalse();
    assertThat(view.hasSignedInView()).as("signed-in view omitted").isFalse();
    assertThat(view.hasLogoutButton()).as("logout button omitted").isFalse();
    assertThat(view.severeConsoleErrors()).as("severe Chromium console errors").isEmpty();
  }

  static void assertOnboardingViewValid(
      ComposeAuthBrowserSupport.OnboardingViewSnapshot view, String expectedDisplayName) {
    assertThat(view.healthStatus()).as("onboarding health status").isEqualTo("UP");
    assertThat(view.hasOnboardingView()).as("onboarding view present").isTrue();
    assertThat(view.hasSignedInView())
        .as("signed-in workspace omitted during onboarding")
        .isFalse();
    assertThat(view.hasSignedOutView()).as("signed-out view omitted during onboarding").isFalse();
    assertThat(view.hasGoogleLoginLink()).as("google login link omitted").isFalse();
    assertThat(view.hasLogoutButton()).as("logout button present on onboarding view").isTrue();
    assertThat(view.prefilledDisplayName())
        .as("pre-filled display name input")
        .isEqualTo(expectedDisplayName);
    assertThat(view.pronounPresetLabels())
        .as("ordered pronoun quick-pick chips")
        .containsExactlyElementsOf(ComposeProfileDatabaseInspector.EXPECTED_PRONOUN_PRESET_LABELS);
    assertThat(view.severeConsoleErrors()).as("severe Chromium console errors").isEmpty();
  }

  static void assertSignedInWorkspaceValid(
      ComposeAuthBrowserSupport.SignedInViewSnapshot view,
      String expectedDisplayName,
      String expectedPrimaryEmail) {
    assertThat(view.healthStatus()).as("signed-in health status").isEqualTo("UP");
    assertThat(view.hasSignedInView()).as("signed-in workspace present").isTrue();
    assertThat(view.hasOnboardingView()).as("onboarding view omitted in workspace").isFalse();
    assertThat(view.hasEditProfileButton()).as("edit profile button present").isTrue();
    assertThat(view.hasLogoutButton()).as("logout button present").isTrue();
    assertThat(view.displayName()).as("rendered displayName").isEqualTo(expectedDisplayName);
    assertThat(view.primaryEmail()).as("rendered primaryEmail").isEqualTo(expectedPrimaryEmail);
    assertThat(view.hasSignedOutView()).as("signed-out view omitted").isFalse();
    assertThat(view.hasGoogleLoginLink()).as("google login link omitted").isFalse();
    assertThat(view.severeConsoleErrors()).as("severe Chromium console errors").isEmpty();
  }

  static void assertSessionCookieValid(
      ServingStackFixture fixture, ComposeAuthBrowserSupport.SessionCookieSnapshot cookie) {
    assertThat(cookie.name()).isEqualTo(ComposeAuthBrowserSupport.SESSION_COOKIE_NAME);
    assertThat(cookie.value()).isNotBlank();
    assertThat(cookie.httpOnly()).as("session cookie HttpOnly").isTrue();
    assertThat(cookie.sameSite())
        .as("session cookie SameSite")
        .isNotNull()
        .satisfies(val -> assertThat(val.toLowerCase(Locale.ROOT)).isEqualTo("lax"));
    assertThat(cookie.path()).as("session cookie Path").isEqualTo("/");
    var matchingRows =
        ComposeAuthDatabaseInspector.countSessionsMatchingRawToken(fixture, cookie.value());
    assertThat(matchingRows).as("matching hashed session rows").isEqualTo(1);
    var factors =
        ComposeAuthDatabaseInspector.findSessionFactorsForRawToken(fixture, cookie.value());
    assertThat(factors)
        .as("persisted authentication factors in tayt_admin.user_session_factors")
        .containsExactly("FACTOR_AUTHORIZATION_CODE");
  }

  static void assertValidOpenApiJson(
      OpenApiContractValidator validator,
      HttpProbeResponse response,
      int expectedStatus,
      String expectedMediaType) {
    assertThat(response.statusCode())
        .as("HTTP status for %s", response.path())
        .isEqualTo(expectedStatus);
    assertThat(response.normalizedMediaType())
        .as("normalized media type for %s", response.path())
        .isEqualTo(expectedMediaType);
    validator.assertValidResponse(
        response.method(),
        response.path(),
        response.statusCode(),
        response.contentType(),
        response.body(),
        response.headers());
  }

  static void assertUnauthenticatedSessionBody(String body, boolean expectedGoogleLoginEnabled) {
    var json = jsonMapper.readTree(body);
    assertThat(json.path("authenticated").asBoolean(true)).isFalse();
    assertThat(json.path("googleLoginEnabled").asBoolean(false))
        .isEqualTo(expectedGoogleLoginEnabled);
    assertThat(json.has("user")).isFalse();
  }

  static void assertAuthenticatedSessionMatchesDatabase(
      ServingStackFixture fixture, String responseBody, boolean expectedOnboardingCompleted) {
    var json = jsonMapper.readTree(responseBody);
    assertThat(json.path("authenticated").asBoolean(false)).isTrue();
    assertThat(json.path("googleLoginEnabled").asBoolean(false)).isTrue();
    var userNode = json.path("user");
    assertThat(userNode.has("onboardingCompleted")).as("user.onboardingCompleted present").isTrue();
    assertThat(userNode.path("onboardingCompleted").asBoolean(!expectedOnboardingCompleted))
        .as("user.onboardingCompleted")
        .isEqualTo(expectedOnboardingCompleted);
    var exposedUserId = UUID.fromString(userNode.path("id").asString());
    assertThat(UuidVersions.isVersion(exposedUserId, UuidVersions.VERSION_4))
        .as("exposed user.id must be RFC 9562 UUIDv4")
        .isTrue();
    var persisted =
        ComposeAuthDatabaseInspector.inspectPersistedUserByEmail(
            fixture, userNode.path("primaryEmail").asString());
    assertThat(UuidVersions.isVersion(persisted.internalUserId(), UuidVersions.VERSION_7))
        .as("tayt_user.users.id must be RFC 9562 UUIDv7")
        .isTrue();
    assertThat(persisted.publicUserId()).isEqualTo(exposedUserId);
    assertThat(persisted.internalUserId()).isNotEqualTo(exposedUserId);
  }

  static void assertPersistedNormalizedRecords(
      ComposeAuthDatabaseInspector.PersistedUserSnapshot persisted, String normalizedEmail) {
    assertThat(UuidVersions.isVersion(persisted.internalUserId(), UuidVersions.VERSION_7)).isTrue();
    assertThat(UuidVersions.isVersion(persisted.publicUserId(), UuidVersions.VERSION_4)).isTrue();
    assertThat(UuidVersions.isVersion(persisted.emailId(), UuidVersions.VERSION_7)).isTrue();
    assertThat(persisted.primaryEmailId()).isEqualTo(persisted.emailId());
    assertThat(persisted.email()).isEqualTo(normalizedEmail);
    assertThat(persisted.verifiedAt()).isNotBlank();
    assertThat(persisted.providerKey()).isEqualTo("google");
    assertThat(persisted.providerIssuerUri())
        .isEqualTo(ComposeOidcStubSupport.OIDC_STUB_ISSUER_URI);
    assertThat(persisted.providerEnabled()).isTrue();
    assertThat(persisted.oauthSubject()).isNotBlank();
    assertThat(persisted.userSessionCount()).isEqualTo(1);
    assertThat(persisted.remainingAuthorizationRequestCount())
        .as("consumed oauth_authorization_requests rows")
        .isZero();
  }

  static void assertAdminTablesDenied(
      ImmutableList<ComposeAuthDatabaseInspector.AdminTableAccessResult> results) {
    assertThat(results).hasSize(5);
    for (var access : results) {
      assertThat(access.exitCode())
          .as("tayt_user exit code querying %s", access.tableName())
          .isNotZero();
      assertThat(access.stderr().toLowerCase(Locale.ROOT))
          .as("tayt_user permission denied stderr for %s", access.tableName())
          .contains("permission denied");
    }
  }

  static void assertZeroUserlandRows(ComposeAuthDatabaseInspector.UserlandRlsView unset) {
    assertThat(unset.usersCount()).isZero();
    assertThat(unset.profilesCount()).isZero();
    assertThat(unset.emailsCount()).isZero();
    assertThat(unset.verificationsCount()).isZero();
    assertThat(unset.primaryEmailsCount()).isZero();
    assertThat(unset.onboardingCompletionsCount()).isZero();
    assertThat(unset.profilePronounsCount()).isZero();
    assertThat(unset.profileBackgroundsCount()).isZero();
    assertThat(unset.visibleUserIds()).isEmpty();
    assertThat(unset.visibleOnboardingUserIds()).isEmpty();
    assertThat(unset.visiblePronounUserIds()).isEmpty();
    assertThat(unset.visibleBackgroundUserIds()).isEmpty();
  }

  static void assertProblemDetailStatus(HttpProbeResponse response, int expectedStatus) {
    var json = jsonMapper.readTree(response.body());
    assertThat(json.path("status").asInt(-1))
        .as("ProblemDetail JSON status for %s", response.path())
        .isEqualTo(expectedStatus);
  }

  static void assertUserWritesDenied(
      ImmutableList<ComposeAuthDatabaseInspector.AdminTableAccessResult> results) {
    assertThat(results).hasSize(5);
    assertAllPermissionDenied(results);
  }

  static void assertV3AdminWritesDenied(
      ImmutableList<ComposeAuthDatabaseInspector.AdminTableAccessResult> results) {
    assertThat(results).hasSize(6);
    assertAllPermissionDenied(results);
  }

  static void assertPronounPresetsReadableByUser(ImmutableList<String> labels) {
    assertThat(labels)
        .as("tayt_user SELECT on tayt_admin.pronoun_presets")
        .containsExactlyElementsOf(ComposeProfileDatabaseInspector.EXPECTED_PRONOUN_PRESET_LABELS);
  }

  static void assertOwnProfileWritesAllowed(
      ImmutableList<ComposeAuthDatabaseInspector.AdminTableAccessResult> results) {
    assertThat(results).hasSize(2);
    for (var access : results) {
      assertThat(access.exitCode())
          .as("tayt_user own-row write %s (stderr: %s)", access.tableName(), access.stderr())
          .isZero();
    }
  }

  static void assertCrossUserProfileWriteDenied(
      ComposeAuthDatabaseInspector.AdminTableAccessResult result) {
    assertThat(result.exitCode()).as("tayt_user cross-user insert exit code").isNotZero();
    assertThat(result.stderr().toLowerCase(Locale.ROOT))
        .as("tayt_user cross-user RLS violation stderr")
        .contains("row-level security policy");
  }

  static void assertSingleUserRlsView(
      ComposeAuthDatabaseInspector.UserlandRlsView view, UUID expectedUserId) {
    assertThat(view.usersCount()).isEqualTo(1);
    assertThat(view.profilesCount()).isEqualTo(1);
    assertThat(view.emailsCount()).isEqualTo(1);
    assertThat(view.verificationsCount()).isEqualTo(1);
    assertThat(view.primaryEmailsCount()).isEqualTo(1);
    assertThat(view.onboardingCompletionsCount()).isEqualTo(1);
    assertThat(view.profilePronounsCount()).isEqualTo(1);
    assertThat(view.profileBackgroundsCount()).isEqualTo(1);
    assertThat(view.visibleUserIds()).containsExactly(expectedUserId);
    assertThat(view.visibleOnboardingUserIds()).containsExactly(expectedUserId);
    assertThat(view.visiblePronounUserIds()).containsExactly(expectedUserId);
    assertThat(view.visibleBackgroundUserIds()).containsExactly(expectedUserId);
  }

  private static void assertAllPermissionDenied(
      ImmutableList<ComposeAuthDatabaseInspector.AdminTableAccessResult> results) {
    for (var access : results) {
      assertThat(access.exitCode())
          .as("tayt_user exit code executing %s", access.tableName())
          .isNotZero();
      assertThat(access.stderr().toLowerCase(Locale.ROOT))
          .as("tayt_user permission denied stderr for %s", access.tableName())
          .contains("permission denied");
    }
  }
}
