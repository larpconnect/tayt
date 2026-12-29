package org.larpconnect.tayt.integration.cucumber;

import static org.assertj.core.api.Assertions.assertThat;
import static org.larpconnect.tayt.integration.cucumber.ProfileApiHttpSupport.authenticateViaHttpOidc;
import static org.larpconnect.tayt.integration.cucumber.StudioStepAssertions.requireRecorded;

import io.cucumber.java.After;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.time.Duration;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;

/**
 * Cucumber step definitions exercising {@code ADMIN_ONLY} Studio registration, YAML-bootstrapped
 * Instance Admin reconciliation (first-login and startup), delegated {@code ownerEmail} creation
 * via headless Chromium, and dual UUIDv4/alias lookups.
 */
public final class StudioAdminOnlyStepDefinitions {

  private static final Duration BROWSER_TIMEOUT = Duration.ofSeconds(30);
  private static final String DELEGATED_STUDIO_DESCRIPTION = "Parlor larp guild.\nEst. 2026";

  private ComposeAuthBrowserSupport.@Nullable ActiveAuthBrowserSession activeBrowserSession;
  private ProfileApiHttpSupport.@Nullable AuthenticatedHttpUser regularHttpUser;
  private ProfileApiHttpSupport.@Nullable AuthenticatedHttpUser adminHttpUser;
  private @Nullable String regularUserEmail;
  private @Nullable String regularUserSubject;
  private @Nullable String regularUserDisplayName;
  private @Nullable String returningUserSessionToken;
  private ComposeStudioBrowserSupport.@Nullable WorkspaceStudiosSnapshot regularAdminOnlyWorkspace;
  private @Nullable HttpProbeResponse rejectedCreateResponse;
  private ComposeStudioBrowserSupport.@Nullable WorkspaceStudiosSnapshot adminInitialWorkspace;
  private ComposeStudioBrowserSupport.@Nullable StudioCreationBrowserOutcome
      delegatedBrowserOutcome;
  private @Nullable OpenApiContractValidator contractValidator;

  /** Closes browser sessions, resets OIDC stub, and restores default server YAML config. */
  @After
  public void cleanUpAdminOnlyScenario() {
    closeActiveBrowserSession();
    if (ServingStackFixture.isStarted()) {
      var fixture = ServingStackFixture.acquire();
      fixture.resetOidcStub();
      ComposeStudioConfigSupport.restoreDefaultConfigIfModified(fixture);
    }
  }

  /** Resets auth/studio tables and ensures server YAML runs in ADMIN_ONLY mode with bootstrap. */
  @Given(
      "authentication state is clean and server studio configuration is in ADMIN_ONLY mode with"
          + " bootstrap admin {string}")
  public void cleanStateAndAdminOnlyConfig(String bootstrapAdminEmail) {
    var fixture = ServingStackFixture.acquire();
    ComposeAuthDatabaseInspector.resetAuthTables(fixture);
    fixture.resetOidcStub();
    ComposeStudioConfigSupport.ensureConfig(
        fixture, ComposeStudioConfigSupport.adminOnlyConfig(bootstrapAdminEmail));
  }

  /** Registers and completes onboarding for a regular user via HTTP OIDC. */
  @Given("regular user {string} with email {string} and subject {string} has completed onboarding")
  public void regularUserHasCompletedOnboarding(String displayName, String email, String subject) {
    regularUserDisplayName = displayName;
    regularUserEmail = email.trim().toLowerCase(Locale.ROOT);
    regularUserSubject = subject;
    var fixture = ServingStackFixture.acquire();
    regularHttpUser = authenticateViaHttpOidc(fixture, displayName, email, subject);
    StudioApiHttpSupport.completeOnboardingViaHttp(fixture, regularHttpUser, displayName);
  }

  /** Authenticates a verified bootstrap-matching user and removes their instance_admins grant. */
  @Given(
      "verified user {string} with email {string} and subject {string} exists without an"
          + " instance_admins row")
  public void verifiedUserExistsWithoutInstanceAdminRow(
      String displayName, String email, String subject) {
    var fixture = ServingStackFixture.acquire();
    adminHttpUser = authenticateViaHttpOidc(fixture, displayName, email, subject);
    ComposeStudioDatabaseInspector.deleteInstanceAdminGrant(
        fixture, adminHttpUser.internalUserId());
    var beforeSession = StudioApiHttpSupport.fetchSession(fixture, adminHttpUser);
    StudioStepAssertions.assertSessionPolicy(
        validator(), beforeSession, false, "ADMIN_ONLY", 3, 0, false);
  }

  /** Loads the workspace in Chromium as the regular user and sends POST /api/v1/studios via API. */
  @When(
      "the regular user views the workspace in headless Chromium and attempts to create a studio"
          + " via API")
  public void regularUserViewsWorkspaceAndAttemptsCreateStudio() {
    var fixture = ServingStackFixture.acquire();
    var user = requireRecorded(regularHttpUser, "regular HTTP user");
    fixture.selectOidcPersona(
        new ComposeOidcStubSupport.OidcPersona(
            requireRecorded(regularUserSubject, "regular subject"),
            user.email(),
            requireRecorded(regularUserDisplayName, "regular display name"),
            true,
            false));
    var browser = ComposeBrowserSupport.acquire(fixture);
    try (var session =
        ComposeAuthBrowserSupport.openAndSignInExpectingWorkspace(browser, BROWSER_TIMEOUT)) {
      regularAdminOnlyWorkspace =
          ComposeStudioBrowserSupport.awaitAndCaptureWorkspaceStudios(
              session.driver(), BROWSER_TIMEOUT);
    }
    rejectedCreateResponse =
        StudioApiHttpSupport.createStudio(
            fixture, user, "Blocked Guild", "blocked-guild", null, null);
  }

  /** Signs in as the bootstrapped Instance Admin in Chromium and delegates a new Studio via UI. */
  @When(
      "bootstrapped Instance Admin {string} with email {string} and subject {string} signs in via"
          + " Chromium and creates studio {string} delegating ownership to {string}")
  public void bootstrappedAdminSignsInAndCreatesDelegatedStudio(
      String displayName, String email, String subject, String studioName, String ownerEmail) {
    var fixture = ServingStackFixture.acquire();
    fixture.selectOidcPersona(
        new ComposeOidcStubSupport.OidcPersona(subject, email, displayName, true, false));
    var browser = ComposeBrowserSupport.acquire(fixture);
    closeActiveBrowserSession();
    activeBrowserSession =
        ComposeAuthBrowserSupport.openAndSignInExpectingOnboarding(browser, BROWSER_TIMEOUT);
    ComposeProfileBrowserSupport.completeOnboarding(
        activeBrowserSession, null, "they/them", null, null, BROWSER_TIMEOUT);
    adminInitialWorkspace =
        ComposeStudioBrowserSupport.awaitAndCaptureWorkspaceStudios(
            activeBrowserSession.driver(), BROWSER_TIMEOUT);
    delegatedBrowserOutcome =
        ComposeStudioBrowserSupport.openCreateFormAndSubmit(
            activeBrowserSession.driver(),
            studioName,
            null,
            DELEGATED_STUDIO_DESCRIPTION,
            ownerEmail,
            BROWSER_TIMEOUT);
    adminHttpUser = captureAdminHttpSession(fixture, activeBrowserSession, email);
    closeActiveBrowserSession();
  }

  /** Restarts server keeping the mounted YAML so startup Instance Admin reconciliation executes. */
  @When("the server restarts to run Instance Admin startup reconciliation")
  public void serverRestartsForStartupReconciliation() {
    ComposeStudioConfigSupport.restartServerKeepingActiveConfig(ServingStackFixture.acquire());
  }

  /**
   * Re-authenticates a returning OIDC subject whose transient email claim switches to bootstrap.
   */
  @When(
      "returning OIDC subject {string} re-authenticates presenting transient bootstrap email claim"
          + " {string}")
  public void returningOidcSubjectReauthenticatesWithBootstrapEmailClaim(
      String subject, String transientBootstrapEmail) {
    var fixture = ServingStackFixture.acquire();
    var displayName = requireRecorded(regularUserDisplayName, "regular display name");
    returningUserSessionToken =
        StudioApiHttpSupport.reauthenticateViaHttpOidcReturningSessionToken(
            fixture, displayName, transientBootstrapEmail, subject);
  }

  /** Verifies ADMIN_ONLY workspace restriction notice and 403 rejection on POST /api/v1/studios. */
  @Then(
      "headless Chromium displays the ADMIN_ONLY studio restriction without a create button and"
          + " POST \\/api\\/v1\\/studios fails with OpenAPI-valid 403")
  public void chromiumShowsAdminOnlyRestrictionAndPostFailsWith403() {
    var workspace = requireRecorded(regularAdminOnlyWorkspace, "regular ADMIN_ONLY workspace");
    assertThat(workspace.hasInstanceAdminBadge()).isFalse();
    assertThat(workspace.registrationStatusText())
        .isEqualTo("Creating studios is currently restricted to Instance Admins.");
    assertThat(workspace.hasCreateStudioToggle()).isFalse();
    assertThat(workspace.hasStudiosEmpty()).isTrue();
    assertThat(workspace.severeConsoleErrors()).isEmpty();

    var fixture = ServingStackFixture.acquire();
    var user = requireRecorded(regularHttpUser, "regular HTTP user");
    var sessionResp = StudioApiHttpSupport.fetchSession(fixture, user);
    StudioStepAssertions.assertSessionPolicy(
        validator(), sessionResp, false, "ADMIN_ONLY", 3, 0, false);

    StudioStepAssertions.assertStudioProblemResponse(
        validator(), requireRecorded(rejectedCreateResponse, "rejected create response"), 403);
    assertThat(ComposeAuthDatabaseInspector.countTableRowsAsAdmin(fixture, "tayt_user.studios"))
        .isZero();
  }

  /** Asserts Instance Admin badge, derived alias, ownerEmail field, and delegated creation text. */
  @Then(
      "headless Chromium shows the Instance Admin badge, auto-derives alias {string}, and confirms"
          + " delegated studio creation")
  public void chromiumShowsAdminBadgeDerivedAliasAndDelegatedSuccess(String expectedAlias) {
    var initial = requireRecorded(adminInitialWorkspace, "admin initial workspace");
    assertThat(initial.hasInstanceAdminBadge()).isTrue();
    assertThat(initial.instanceAdminBadgeText()).isEqualTo("Instance Admin");
    assertThat(initial.hasCreateStudioToggle()).isTrue();
    assertThat(initial.registrationStatusText())
        .isEqualTo(
            "Instance Admin access: you can create studios without ownership limits (0 owned).");

    var outcome = requireRecorded(delegatedBrowserOutcome, "delegated creation outcome");
    assertThat(outcome.hadOwnerEmailInput()).isTrue();
    assertThat(outcome.derivedAlias()).isEqualTo(expectedAlias);
    assertThat(outcome.successNotice())
        .contains("Raven Collective")
        .contains(expectedAlias)
        .contains(requireRecorded(regularUserEmail, "delegated owner email"));
    assertThat(outcome.updatedWorkspace().severeConsoleErrors()).isEmpty();
  }

  /** Verifies identical dual lookup payloads by UUIDv4 public_id and alias for delegated studio. */
  @Then(
      "GET \\/api\\/v1\\/studios by UUIDv4 public id and by alias {string} return identical"
          + " OpenAPI-valid payloads with canonical resource names")
  public void dualLookupReturnsIdenticalPayloadsForDelegatedStudio(String alias) {
    var fixture = ServingStackFixture.acquire();
    var admin = requireRecorded(adminHttpUser, "admin HTTP user");
    var regular = requireRecorded(regularHttpUser, "regular HTTP user");
    var adminByAlias = StudioApiHttpSupport.fetchStudio(fixture, admin, alias);
    var parsedAdmin = StudioStepAssertions.parseStudioPayload(adminByAlias.body());
    var adminById =
        StudioApiHttpSupport.fetchStudio(fixture, admin, parsedAdmin.publicId().toString());
    StudioStepAssertions.assertIdenticalDualStudioLookups(
        validator(),
        adminById,
        adminByAlias,
        parsedAdmin.publicId(),
        alias,
        "Raven Collective",
        DELEGATED_STUDIO_DESCRIPTION,
        false);

    var userById =
        StudioApiHttpSupport.fetchStudio(fixture, regular, parsedAdmin.publicId().toString());
    var userByAlias = StudioApiHttpSupport.fetchStudio(fixture, regular, alias);
    StudioStepAssertions.assertIdenticalDualStudioLookups(
        validator(),
        userById,
        userByAlias,
        parsedAdmin.publicId(),
        alias,
        "Raven Collective",
        DELEGATED_STUDIO_DESCRIPTION,
        true);
  }

  /** Verifies the delegated user sees the studio in GET /api/v1/studios?mine=true and Chromium. */
  @Then(
      "the delegated regular user sees {string} in GET \\/api\\/v1\\/studios with mine=true and in"
          + " the headless Chromium workspace")
  public void delegatedRegularUserSeesStudioInApiAndChromium(String expectedDisplayName) {
    var fixture = ServingStackFixture.acquire();
    var user = requireRecorded(regularHttpUser, "regular HTTP user");
    var mineResp = StudioApiHttpSupport.listStudios(fixture, user, true, null, null);
    var page = StudioStepAssertions.extractStudioPage(validator(), mineResp);
    assertThat(page.studios()).hasSize(1);
    assertThat(page.studios().getFirst().displayName()).isEqualTo(expectedDisplayName);
    assertThat(page.studios().getFirst().alias()).isEqualTo("raven-collective");
    assertThat(page.studios().getFirst().viewerIsStudioAdmin()).isTrue();
    assertThat(page.nextPageToken()).isEmpty();

    fixture.selectOidcPersona(
        new ComposeOidcStubSupport.OidcPersona(
            requireRecorded(regularUserSubject, "regular subject"),
            user.email(),
            requireRecorded(regularUserDisplayName, "regular display name"),
            true,
            false));
    var browser = ComposeBrowserSupport.acquire(fixture);
    try (var session =
        ComposeAuthBrowserSupport.openAndSignInExpectingWorkspace(browser, BROWSER_TIMEOUT)) {
      var workspace =
          ComposeStudioBrowserSupport.awaitAndCaptureWorkspaceStudios(
              session.driver(), BROWSER_TIMEOUT);
      StudioStepAssertions.assertWorkspaceStudioCardPresent(
          workspace, expectedDisplayName, "raven-collective", DELEGATED_STUDIO_DESCRIPTION);
    }
  }

  /** Verifies startup reconciliation restored instanceAdmin=true and canCreateStudio=true. */
  @Then(
      "GET \\/api\\/auth\\/session reports OpenAPI-valid instanceAdmin true and canCreateStudio"
          + " true for {string}")
  public void sessionReportsInstanceAdminTrueAfterStartup(String expectedEmail) {
    var fixture = ServingStackFixture.acquire();
    var admin = requireRecorded(adminHttpUser, "admin HTTP user");
    assertThat(admin.email()).isEqualTo(expectedEmail.trim().toLowerCase(Locale.ROOT));
    var sessionResp = StudioApiHttpSupport.fetchSession(fixture, admin);
    StudioStepAssertions.assertSessionPolicy(
        validator(), sessionResp, true, "ADMIN_ONLY", 3, 0, true);
  }

  /** Verifies returning OIDC login with mismatched transient email claim is not elevated. */
  @Then(
      "GET \\/api\\/auth\\/session reports OpenAPI-valid instanceAdmin false and canCreateStudio"
          + " false for the returning user and instance_admins remains empty")
  public void returningUserIsNotElevatedToInstanceAdmin() {
    var fixture = ServingStackFixture.acquire();
    var sessionToken = requireRecorded(returningUserSessionToken, "returning user session token");
    var sessionResp = StudioApiHttpSupport.fetchSessionByToken(fixture, sessionToken);
    StudioStepAssertions.assertSessionPolicy(
        validator(), sessionResp, false, "ADMIN_ONLY", 3, 0, false);
    assertThat(
            ComposeAuthDatabaseInspector.countTableRowsAsAdmin(
                fixture, "tayt_admin.instance_admins"))
        .as("tayt_admin.instance_admins row count after unverified transient email login")
        .isZero();
  }

  /** Verifies unknown ownerEmail fails closed with OpenAPI-valid 404 ProblemDetail. */
  @Then(
      "POST \\/api\\/v1\\/studios by {string} with unknown ownerEmail {string} returns"
          + " OpenAPI-valid 404 problem details")
  public void unknownOwnerEmailReturns404(String adminEmail, String missingOwnerEmail) {
    var fixture = ServingStackFixture.acquire();
    var admin = requireRecorded(adminHttpUser, "admin HTTP user");
    assertThat(admin.email()).isEqualTo(adminEmail.trim().toLowerCase(Locale.ROOT));
    var response =
        StudioApiHttpSupport.createStudio(
            fixture, admin, "Ghost Studio", "ghost-studio", null, missingOwnerEmail);
    StudioStepAssertions.assertStudioProblemResponse(validator(), response, 404);
    assertThat(ComposeAuthDatabaseInspector.countTableRowsAsAdmin(fixture, "tayt_user.studios"))
        .isZero();
  }

  private static ProfileApiHttpSupport.AuthenticatedHttpUser captureAdminHttpSession(
      ServingStackFixture fixture,
      ComposeAuthBrowserSupport.ActiveAuthBrowserSession session,
      String email) {
    var normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
    var sessionCookie = requireRecorded(session.sessionCookie(), "admin cookie");
    var xsrf = AuthHttpFlowSupport.fetchXsrfToken(fixture, sessionCookie.value());
    var persisted =
        ComposeAuthDatabaseInspector.inspectPersistedUserByEmail(fixture, normalizedEmail);
    return new ProfileApiHttpSupport.AuthenticatedHttpUser(
        persisted.internalUserId(),
        persisted.publicUserId(),
        normalizedEmail,
        sessionCookie.value(),
        xsrf);
  }

  private void closeActiveBrowserSession() {
    var existing = activeBrowserSession;
    activeBrowserSession = null;
    if (existing != null) {
      existing.close();
    }
  }

  private OpenApiContractValidator validator() {
    if (contractValidator == null) {
      contractValidator = OpenApiContractValidator.fromDefaultClasspath();
    }
    return contractValidator;
  }
}
