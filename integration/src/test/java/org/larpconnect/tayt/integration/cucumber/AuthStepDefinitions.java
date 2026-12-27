package org.larpconnect.tayt.integration.cucumber;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import io.cucumber.java.After;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.time.Duration;
import java.util.Locale;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;

/**
 * Cucumber step definitions verifying end-to-end Google OIDC browser login, post-auth onboarding
 * gate, 3NF-5NF persistence, PostgreSQL forced RLS, session revocation, and CSRF contracts.
 */
public final class AuthStepDefinitions {

  private static final Duration BROWSER_TIMEOUT = Duration.ofSeconds(30);
  private static final String SESSION_PATH = "/api/auth/session";
  private static final String LOGOUT_PATH = "/api/auth/logout";
  private static final String JSON_MEDIA_TYPE = "application/json";
  private static final String PROBLEM_JSON_MEDIA_TYPE = "application/problem+json";
  private static final ComposeOidcStubSupport.OidcPersona ALICE_PERSONA =
      new ComposeOidcStubSupport.OidcPersona(
          "google-sub-alice-rls", "alice.rls@example.org", "Alice Mercer", true, false);
  private static final ComposeOidcStubSupport.OidcPersona BOB_PERSONA =
      new ComposeOidcStubSupport.OidcPersona(
          "google-sub-bob-rls", "bob.rls@example.org", "Bob Thorne", true, false);

  private ComposeAuthBrowserSupport.@Nullable SignedOutViewSnapshot signedOutSnapshot;
  private ComposeAuthBrowserSupport.@Nullable ActiveAuthBrowserSession activeBrowserSession;
  private ComposeAuthBrowserSupport.@Nullable LogoutBrowserOutcome logoutOutcome;
  private @Nullable HttpProbeResponse lastAuthResponse;
  private @Nullable String capturedRawSessionToken;
  private @Nullable String selectedNormalizedEmail;
  private @Nullable UUID firstInternalUserId;
  private @Nullable UUID firstPublicUserId;
  private @Nullable UUID aliceInternalUserId;
  private @Nullable UUID bobInternalUserId;
  private @Nullable RlsAuditResult rlsAuditResult;
  private ComposeDatabaseSupport.@Nullable CommandOutcome composeNoOidcOutcome;
  private @Nullable OpenApiContractValidator contractValidator;

  /** Closes any active Selenium browser session and resets stub state after each scenario. */
  @After
  public void cleanUpAuthBrowserSession() {
    closeActiveBrowserSession();
    if (ServingStackFixture.isStarted()) {
      ServingStackFixture.acquire().resetOidcStub();
    }
  }

  /** Clears persisted user/session rows and resets the OIDC stub before a scenario. */
  @Given("authentication state is clean")
  public void authenticationStateIsClean() {
    var fixture = ServingStackFixture.acquire();
    ComposeAuthDatabaseInspector.resetAuthTables(fixture);
    fixture.resetOidcStub();
    selectedNormalizedEmail = null;
  }

  /** Resets authentication tables and selects the active Google OIDC test persona. */
  @Given(
      "authentication state is clean and the Google OIDC identity is {string} with email {string}"
          + " and subject {string}")
  public void authenticationStateIsCleanAndIdentitySelected(
      String displayName, String email, String subject) {
    var fixture = ServingStackFixture.acquire();
    ComposeAuthDatabaseInspector.resetAuthTables(fixture);
    fixture.resetOidcStub();
    selectedNormalizedEmail = email.trim().toLowerCase(Locale.ROOT);
    fixture.selectOidcPersona(
        new ComposeOidcStubSupport.OidcPersona(subject, email, displayName, true, false));
  }

  /** Completes an initial browser Google sign-in landing on onboarding and records its IDs. */
  @Given("the visitor has completed an initial Google sign-in in headless Chromium")
  public void theVisitorHasCompletedInitialGoogleSignIn() {
    var fixture = ServingStackFixture.acquire();
    var browser = ComposeBrowserSupport.acquire(fixture);
    closeActiveBrowserSession();
    activeBrowserSession =
        ComposeAuthBrowserSupport.openAndSignInExpectingOnboarding(browser, BROWSER_TIMEOUT);
    capturedRawSessionToken = requireSessionCookie(activeBrowserSession).value();
    var persisted =
        ComposeAuthDatabaseInspector.inspectPersistedUserByEmail(
            fixture, requireRecorded(selectedNormalizedEmail, "selected OIDC persona email"));
    firstInternalUserId = persisted.internalUserId();
    firstPublicUserId = persisted.publicUserId();
  }

  /** Registers and onboards two distinct Google users (Alice and Bob) through headless Chromium. */
  @Given(
      "authentication state is clean and two distinct Google users have signed in and completed"
          + " onboarding through headless Chromium")
  public void twoDistinctGoogleUsersHaveSignedInAndOnboarded() {
    var fixture = ServingStackFixture.acquire();
    ComposeAuthDatabaseInspector.resetAuthTables(fixture);
    fixture.resetOidcStub();
    var browser = ComposeBrowserSupport.acquire(fixture);
    signInOnboardAndClose(fixture, browser, ALICE_PERSONA, "she/they", "Alice larp bio.");
    signInOnboardAndClose(fixture, browser, BOB_PERSONA, "he/him", "Bob larp bio.");
    aliceInternalUserId =
        ComposeAuthDatabaseInspector.inspectPersistedUserByEmail(fixture, ALICE_PERSONA.email())
            .internalUserId();
    bobInternalUserId =
        ComposeAuthDatabaseInspector.inspectPersistedUserByEmail(fixture, BOB_PERSONA.email())
            .internalUserId();
    assertThat(aliceInternalUserId).isNotEqualTo(bobInternalUserId);
  }

  /** Loads the web shell in a clean headless Chromium browser without signing in. */
  @When("an unauthenticated visitor loads the web shell in headless Chromium")
  public void unauthenticatedVisitorLoadsWebShell() {
    var browser = ComposeBrowserSupport.acquire(ServingStackFixture.acquire());
    signedOutSnapshot = ComposeAuthBrowserSupport.inspectSignedOutHome(browser, BROWSER_TIMEOUT);
  }

  /** Sends an unauthenticated GET /api/auth/session request through the Front Door Proxy. */
  @When("an unauthenticated client queries the authentication session API")
  public void unauthenticatedClientQueriesSessionApi() {
    lastAuthResponse = ServingStackFixture.acquire().sendRequest("GET", SESSION_PATH);
  }

  /** Opens the web shell and clicks Sign in with Google in headless Chromium. */
  @When("the visitor clicks Sign in with Google in headless Chromium")
  public void visitorClicksSignInWithGoogle() {
    var browser = ComposeBrowserSupport.acquire(ServingStackFixture.acquire());
    closeActiveBrowserSession();
    activeBrowserSession =
        ComposeAuthBrowserSupport.openAndSignInExpectingOnboarding(browser, BROWSER_TIMEOUT);
    capturedRawSessionToken = requireSessionCookie(activeBrowserSession).value();
  }

  /** Signs in a second time in a fresh Chromium session with the same un-onboarded OIDC subject. */
  @When("the same Google user completes a second sign-in in a fresh headless Chromium session")
  public void sameGoogleUserCompletesSecondSignIn() {
    closeActiveBrowserSession();
    var browser = ComposeBrowserSupport.acquire(ServingStackFixture.acquire());
    try (var secondSession =
        ComposeAuthBrowserSupport.openAndSignInExpectingOnboarding(browser, BROWSER_TIMEOUT)) {
      var onboardingView = requireOnboardingView(secondSession);
      assertThat(onboardingView.hasOnboardingView()).isTrue();
      assertThat(onboardingView.severeConsoleErrors()).isEmpty();
      assertThat(requireSessionCookie(secondSession).value()).isNotEqualTo(capturedRawSessionToken);
    }
  }

  /** Audits tayt_user schema ACLs, preset reads, write denials, fail-closed RLS, and scoping. */
  @When(
      "PostgreSQL schema ACLs and forced Row-Level Security policies are audited as role tayt_user")
  public void postgresSchemaAclsAndForcedRlsAreAudited() {
    var fixture = ServingStackFixture.acquire();
    var aliceId = requireRecorded(aliceInternalUserId, "Alice internal user ID");
    var bobId = requireRecorded(bobInternalUserId, "Bob internal user ID");
    rlsAuditResult =
        new RlsAuditResult(
            ComposeAuthDatabaseInspector.probeUserRoleOnAdminTables(fixture),
            ComposeProfileDatabaseInspector.queryPronounPresetsAsUser(fixture),
            ComposeAuthDatabaseInspector.probeUserRoleWriteDenials(fixture, aliceId),
            ComposeProfileDatabaseInspector.probeV3AdminWriteDenials(fixture, aliceId),
            ComposeProfileDatabaseInspector.probeOwnProfileWritesAllowed(fixture, aliceId),
            ComposeProfileDatabaseInspector.probeCrossUserProfileWriteDenied(
                fixture, aliceId, bobId),
            ComposeAuthDatabaseInspector.queryUserlandRlsView(fixture, null),
            ComposeAuthDatabaseInspector.queryUserlandRlsView(fixture, aliceId),
            ComposeAuthDatabaseInspector.queryUserlandRlsView(fixture, bobId));
  }

  /** Clicks the Sign out button inside the active authenticated headless Chromium session. */
  @When("the authenticated user clicks Sign out in headless Chromium")
  public void authenticatedUserClicksSignOut() {
    logoutOutcome =
        ComposeAuthBrowserSupport.clickSignOutAndVerify(
            requireActiveBrowserSession(), BROWSER_TIMEOUT);
  }

  /** Sends a cross-site POST /api/auth/logout carrying the active session cookie. */
  @When("a cross-site client posts to logout with the active session cookie")
  public void crossSiteClientPostsToLogout() {
    var token = requireRecorded(capturedRawSessionToken, "raw session cookie token");
    lastAuthResponse =
        ServingStackFixture.acquire()
            .sendRequestWithHeaders(
                "POST",
                LOGOUT_PATH,
                ImmutableMap.of(
                    "Cookie",
                    ComposeAuthBrowserSupport.SESSION_COOKIE_NAME + "=" + token,
                    "Sec-Fetch-Site",
                    "cross-site",
                    "Origin",
                    "https://evil.example"));
  }

  /** Sends a same-site POST /api/auth/logout with Sec-Fetch-Site: same-site and no Origin. */
  @When("a same-site client posts to logout with Sec-Fetch-Site same-site and no Origin header")
  public void sameSiteClientPostsToLogoutWithoutOrigin() {
    var token = requireRecorded(capturedRawSessionToken, "raw session cookie token");
    lastAuthResponse =
        ServingStackFixture.acquire()
            .sendRequestWithHeaders(
                "POST",
                LOGOUT_PATH,
                ImmutableMap.of(
                    "Cookie",
                    ComposeAuthBrowserSupport.SESSION_COOKIE_NAME + "=" + token,
                    "Sec-Fetch-Site",
                    "same-site"));
  }

  /** Validates compose.yaml with all optional Google OIDC environment variables removed. */
  @When("Docker Compose evaluates compose.yaml without optional Google OIDC environment variables")
  public void dockerComposeEvaluatesWithoutOptionalOidcVars() {
    composeNoOidcOutcome =
        ComposeOidcStubSupport.runComposeConfigWithoutOidcCredentials(
            ServingStackFixture.resolveComposeFile());
  }

  /** Asserts headless Chromium rendered the signed-out welcome view with Google login CTA. */
  @Then(
      "headless Chromium renders the signed-out welcome view with a Google sign-in link and"
          + " healthy status")
  public void headlessChromiumRendersSignedOutView() {
    AuthStepAssertions.assertSignedOutViewValid(
        requireRecorded(signedOutSnapshot, "signed-out browser snapshot"));
  }

  /** Asserts GET /api/auth/session returned OpenAPI-valid signed-out JSON with Google enabled. */
  @Then("the session API returns OpenAPI-valid unauthenticated JSON with Google login enabled")
  public void sessionApiReturnsValidUnauthenticatedJson() {
    var response = requireRecorded(lastAuthResponse, "auth HTTP response");
    AuthStepAssertions.assertValidOpenApiJson(validator(), response, 200, JSON_MEDIA_TYPE);
    AuthStepAssertions.assertUnauthenticatedSessionBody(response.body(), true);
  }

  /** Asserts headless Chromium rendered the post-auth onboarding view with pre-filled name. */
  @Then(
      "headless Chromium renders the post-authentication onboarding view pre-filled with {string}"
          + " and all 8 pronoun quick-pick chips")
  public void headlessChromiumRendersOnboardingView(String expectedDisplayName) {
    AuthStepAssertions.assertOnboardingViewValid(
        requireOnboardingView(requireActiveBrowserSession()), expectedDisplayName);
  }

  /** Asserts the browser session cookie has HttpOnly, SameSite=Lax, Path=/ and a DB hash row. */
  @Then(
      "the browser holds an HttpOnly SameSite Lax session cookie backed by a hashed database"
          + " session")
  public void browserHoldsHttpOnlySameSiteLaxCookieBackedByDb() {
    AuthStepAssertions.assertSessionCookieValid(
        ServingStackFixture.acquire(), requireSessionCookie(requireActiveBrowserSession()));
  }

  /**
   * Asserts GET /api/auth/session conforms to OpenAPI, exposes UUIDv4 != UUIDv7, and reports
   * onboardingCompleted false.
   */
  @Then(
      "the authenticated session API returns OpenAPI-valid JSON exposing a UUIDv4 user id distinct"
          + " from the internal UUIDv7 primary key with onboardingCompleted false")
  public void authenticatedSessionApiExposesUuidV4PublicIdAndOnboardingFalse() {
    var fixture = ServingStackFixture.acquire();
    var cookie = requireSessionCookie(requireActiveBrowserSession());
    var response =
        fixture.sendRequestWithHeaders(
            "GET", SESSION_PATH, ImmutableMap.of("Cookie", cookie.name() + "=" + cookie.value()));
    AuthStepAssertions.assertValidOpenApiJson(validator(), response, 200, JSON_MEDIA_TYPE);
    AuthStepAssertions.assertAuthenticatedSessionMatchesDatabase(fixture, response.body(), false);
  }

  /** Verifies all 3NF-5NF identity, email verification, OAuth, and consumed handshake rows. */
  @Then(
      "PostgreSQL persists complete 3NF-5NF identity, email verification, OAuth, and consumed"
          + " handshake records for {string}")
  public void postgresPersistsCompleteNormalizedRecords(String normalizedEmail) {
    var persisted =
        ComposeAuthDatabaseInspector.inspectPersistedUserByEmail(
            ServingStackFixture.acquire(), normalizedEmail);
    AuthStepAssertions.assertPersistedNormalizedRecords(persisted, normalizedEmail);
  }

  /** Verifies returning Google sign-in did not duplicate users or oauth_identities rows. */
  @Then(
      "PostgreSQL retains exactly {int} user and {int} OAuth identity row while recording {int}"
          + " active sessions for {string}")
  public void postgresRetainsSingleUserAndIdentityWithMultipleSessions(
      int expectedUsers, int expectedIdentities, int expectedSessions, String normalizedEmail) {
    var fixture = ServingStackFixture.acquire();
    assertThat(ComposeAuthDatabaseInspector.countTableRowsAsAdmin(fixture, "tayt_user.users"))
        .isEqualTo(expectedUsers);
    assertThat(
            ComposeAuthDatabaseInspector.countTableRowsAsAdmin(
                fixture, "tayt_admin.oauth_identities"))
        .isEqualTo(expectedIdentities);
    var persisted =
        ComposeAuthDatabaseInspector.inspectPersistedUserByEmail(fixture, normalizedEmail);
    assertThat(persisted.internalUserId()).isEqualTo(firstInternalUserId);
    assertThat(persisted.publicUserId()).isEqualTo(firstPublicUserId);
    assertThat(persisted.userSessionCount()).isEqualTo(expectedSessions);
  }

  /** Asserts tayt_user is denied the 4 secret tayt_admin tables while reading 8 pronoun presets. */
  @Then(
      "role tayt_user is denied access to secret tayt_admin authentication tables while reading all"
          + " 8 seeded pronoun presets")
  public void roleTaytUserDeniedSecretAdminTablesAndReadsPresets() {
    var audit = requireRecorded(rlsAuditResult, "RLS audit result");
    AuthStepAssertions.assertAdminTablesDenied(audit.adminAccessResults());
    AuthStepAssertions.assertPronounPresetsReadableByUser(audit.pronounPresetLabels());
  }

  /** Asserts tayt_user sees zero rows across all 8 user-scoped tables without current_user_id. */
  @Then("role tayt_user sees zero userland and onboarding rows when tayt.current_user_id is unset")
  public void roleTaytUserSeesZeroRowsWhenUnset() {
    AuthStepAssertions.assertZeroUserlandRows(
        requireRecorded(rlsAuditResult, "RLS audit result").unsetView());
  }

  /** Asserts tayt_user sees exclusively the active user's rows when scoped via set_config. */
  @Then(
      "role tayt_user sees exclusively each user's own rows when scoped via transaction-local"
          + " tayt.current_user_id")
  public void roleTaytUserSeesOnlyScopedUserRows() {
    var audit = requireRecorded(rlsAuditResult, "RLS audit result");
    AuthStepAssertions.assertSingleUserRlsView(
        audit.aliceView(), requireRecorded(aliceInternalUserId, "Alice internal user ID"));
    AuthStepAssertions.assertSingleUserRlsView(
        audit.bobView(), requireRecorded(bobInternalUserId, "Bob internal user ID"));
  }

  /** Asserts tayt_user write permissions across protected identity/admin and own profile tables. */
  @Then(
      "role tayt_user can update its own profile details while denied writes to identity, preset,"
          + " onboarding completion, and other users' tables")
  public void roleTaytUserWriteBoundariesEnforced() {
    var audit = requireRecorded(rlsAuditResult, "RLS audit result");
    AuthStepAssertions.assertUserWritesDenied(audit.writeDenialResults());
    AuthStepAssertions.assertV3AdminWritesDenied(audit.v3AdminWriteDenialResults());
    AuthStepAssertions.assertOwnProfileWritesAllowed(audit.ownProfileWriteResults());
    AuthStepAssertions.assertCrossUserProfileWriteDenied(audit.crossUserProfileWriteDenial());
  }

  /** Asserts Chromium transitioned back to signed-out view and cleared tayt_session cookie. */
  @Then(
      "headless Chromium transitions back to the signed-out welcome view without a session cookie")
  public void headlessChromiumTransitionsBackToSignedOutView() {
    var outcome = requireRecorded(logoutOutcome, "logout outcome");
    AuthStepAssertions.assertSignedOutViewValid(outcome.signedOutView());
    assertThat(outcome.sessionCookieStillPresent())
        .as("tayt_session cookie must be cleared after logout")
        .isFalse();
  }

  /** Verifies the revoked session row was deleted and replaying the cookie returns signed-out. */
  @Then(
      "the revoked session is deleted from PostgreSQL and rejected as unauthenticated by the"
          + " session API")
  public void revokedSessionDeletedAndRejectedBySessionApi() {
    var fixture = ServingStackFixture.acquire();
    var token = requireRecorded(capturedRawSessionToken, "raw session cookie token");
    assertThat(ComposeAuthDatabaseInspector.countSessionsMatchingRawToken(fixture, token))
        .as("revoked session rows in tayt_admin.user_sessions")
        .isZero();
    assertThat(ComposeAuthDatabaseInspector.findSessionFactorsForRawToken(fixture, token))
        .as("cascaded rows in tayt_admin.user_session_factors")
        .isEmpty();
    var replay =
        fixture.sendRequestWithHeaders(
            "GET",
            SESSION_PATH,
            ImmutableMap.of("Cookie", ComposeAuthBrowserSupport.SESSION_COOKIE_NAME + "=" + token));
    AuthStepAssertions.assertValidOpenApiJson(validator(), replay, 200, JSON_MEDIA_TYPE);
    AuthStepAssertions.assertUnauthenticatedSessionBody(replay.body(), true);
  }

  /** Asserts cross-site logout returned OpenAPI-valid 403 ProblemDetail and kept session intact. */
  @Then(
      "the logout attempt fails with OpenAPI-valid status {int} problem details and leaves the"
          + " active session intact")
  public void logoutFailsWithProblemDetailsAndKeepsSession(int expectedStatus) {
    var response = requireRecorded(lastAuthResponse, "auth HTTP response");
    AuthStepAssertions.assertValidOpenApiJson(
        validator(), response, expectedStatus, PROBLEM_JSON_MEDIA_TYPE);
    var fixture = ServingStackFixture.acquire();
    var token = requireRecorded(capturedRawSessionToken, "raw session cookie token");
    assertThat(ComposeAuthDatabaseInspector.countSessionsMatchingRawToken(fixture, token))
        .as("active session must remain intact after rejected cross-site logout")
        .isEqualTo(1);
    assertThat(ComposeAuthDatabaseInspector.findSessionFactorsForRawToken(fixture, token))
        .as("session factors must remain intact after rejected logout")
        .containsExactly("FACTOR_AUTHORIZATION_CODE");
  }

  /** Asserts docker compose config succeeded with exit code 0 without OIDC env vars. */
  @Then("Compose configuration succeeds without error")
  public void composeConfigurationSucceedsWithoutError() {
    var outcome = composeNoOidcOutcome;
    if (outcome == null) {
      throw new AssertionError("No Compose config outcome recorded");
    }
    assertThat(outcome.exitCode())
        .as("docker compose config exit code (stderr: %s)", outcome.stderr())
        .isZero();
  }

  private static void signInOnboardAndClose(
      ServingStackFixture fixture,
      ComposeBrowserSupport browser,
      ComposeOidcStubSupport.OidcPersona persona,
      String pronounChip,
      String background) {
    fixture.selectOidcPersona(persona);
    try (var session =
        ComposeAuthBrowserSupport.openAndSignInExpectingOnboarding(browser, BROWSER_TIMEOUT)) {
      var workspace =
          ComposeProfileBrowserSupport.completeOnboarding(
              session, null, pronounChip, null, background, BROWSER_TIMEOUT);
      assertThat(workspace.primaryEmail()).isEqualTo(persona.email());
    }
  }

  private void closeActiveBrowserSession() {
    var existing = activeBrowserSession;
    activeBrowserSession = null;
    if (existing != null) {
      existing.close();
    }
  }

  private static <T> T requireRecorded(@Nullable T value, String description) {
    if (value == null) {
      throw new AssertionError("Missing " + description);
    }
    return value;
  }

  private ComposeAuthBrowserSupport.ActiveAuthBrowserSession requireActiveBrowserSession() {
    return requireRecorded(activeBrowserSession, "active authenticated browser session");
  }

  private static ComposeAuthBrowserSupport.OnboardingViewSnapshot requireOnboardingView(
      ComposeAuthBrowserSupport.ActiveAuthBrowserSession session) {
    return requireRecorded(session.onboardingView(), "onboarding view snapshot");
  }

  private static ComposeAuthBrowserSupport.SessionCookieSnapshot requireSessionCookie(
      ComposeAuthBrowserSupport.ActiveAuthBrowserSession session) {
    return requireRecorded(session.sessionCookie(), "tayt_session browser cookie");
  }

  private OpenApiContractValidator validator() {
    if (contractValidator == null) {
      contractValidator = OpenApiContractValidator.fromDefaultClasspath();
    }
    return contractValidator;
  }

  private record RlsAuditResult(
      ImmutableList<ComposeAuthDatabaseInspector.AdminTableAccessResult> adminAccessResults,
      ImmutableList<String> pronounPresetLabels,
      ImmutableList<ComposeAuthDatabaseInspector.AdminTableAccessResult> writeDenialResults,
      ImmutableList<ComposeAuthDatabaseInspector.AdminTableAccessResult> v3AdminWriteDenialResults,
      ImmutableList<ComposeAuthDatabaseInspector.AdminTableAccessResult> ownProfileWriteResults,
      ComposeAuthDatabaseInspector.AdminTableAccessResult crossUserProfileWriteDenial,
      ComposeAuthDatabaseInspector.UserlandRlsView unsetView,
      ComposeAuthDatabaseInspector.UserlandRlsView aliceView,
      ComposeAuthDatabaseInspector.UserlandRlsView bobView) {}
}
