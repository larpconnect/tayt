package org.larpconnect.tayt.integration.cucumber;

import static org.assertj.core.api.Assertions.assertThat;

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
 * Cucumber step definitions exercising HTTP-level OIDC protocol security contracts through HAProxy:
 * Login CSRF {@code tayt_oauth_state} binding, HAProxy {@code 503} passthrough, consumed-state
 * replay, unverified-email and tampered-nonce rejections, conditional cookie clearing, {@code 409
 * Conflict} account-takeover prevention, and fail-closed immutable issuer mismatch protection.
 */
public final class AuthProtocolStepDefinitions {

  private static final Duration SERVER_RESTART_TIMEOUT = Duration.ofSeconds(30);
  private static final String SESSION_PATH = "/api/auth/session";
  private static final String JSON_MEDIA_TYPE = "application/json";
  private static final String PROBLEM_JSON_MEDIA_TYPE = "application/problem+json";

  private AuthHttpFlowSupport.@Nullable InitiatedOidcCallback initiatedCallback;
  private @Nullable HttpProbeResponse lastLoginResponse;
  private @Nullable HttpProbeResponse lastCallbackResponse;
  private @Nullable HttpProbeResponse missingCookieCallbackResponse;
  private @Nullable HttpProbeResponse mismatchedCookieCallbackResponse;
  private @Nullable UUID linkedInternalUserId;
  private @Nullable String linkedOriginalSubject;
  private boolean googleIssuerMutated;
  private @Nullable OpenApiContractValidator contractValidator;

  /** Restores the Google OIDC provider issuer URI if mutated during a scenario. */
  @After
  public void restoreMutatedGoogleIssuerIfNeeded() {
    if (googleIssuerMutated && ServingStackFixture.isStarted()) {
      googleIssuerMutated = false;
      ComposeAuthDatabaseInspector.restoreGoogleProviderIssuerUri(ServingStackFixture.acquire());
    }
  }

  /** Resets auth state and configures the OIDC stub /token endpoint to return an error status. */
  @Given(
      "authentication state is clean and the OIDC stub token endpoint is configured to return HTTP"
          + " {int}")
  public void cleanStateWithTokenEndpointStatus(int tokenHttpStatus) {
    var fixture = ServingStackFixture.acquire();
    ComposeAuthDatabaseInspector.resetAuthTables(fixture);
    fixture.resetOidcStub();
    fixture.selectOidcPersona(
        new ComposeOidcStubSupport.OidcPersona(
            "google-sub-outage-001",
            "outage.visitor@example.org",
            "Outage Visitor",
            true,
            false,
            tokenHttpStatus));
  }

  /** Resets auth state and configures an OIDC persona whose email_verified claim is false. */
  @Given(
      "authentication state is clean and the Google OIDC identity has an unverified email {string}"
          + " and subject {string}")
  public void cleanStateWithUnverifiedEmailPersona(String email, String subject) {
    var fixture = ServingStackFixture.acquire();
    ComposeAuthDatabaseInspector.resetAuthTables(fixture);
    fixture.resetOidcStub();
    fixture.selectOidcPersona(
        new ComposeOidcStubSupport.OidcPersona(subject, email, "Unverified Visitor", false, false));
  }

  /** Resets auth state and configures an OIDC persona that signs a tampered ID token nonce. */
  @Given(
      "authentication state is clean and the Google OIDC identity returns a tampered nonce for"
          + " email {string} and subject {string}")
  public void cleanStateWithTamperedNoncePersona(String email, String subject) {
    var fixture = ServingStackFixture.acquire();
    ComposeAuthDatabaseInspector.resetAuthTables(fixture);
    fixture.resetOidcStub();
    fixture.selectOidcPersona(
        new ComposeOidcStubSupport.OidcPersona(subject, email, "Tampered Nonce", true, true));
  }

  /** Resets auth state and completes an initial HTTP OIDC sign-in for conflict verification. */
  @Given(
      "authentication state is clean and {string} has signed in via OIDC with email {string} and"
          + " subject {string}")
  public void cleanStateAndUserSignedInViaHttpOidc(
      String displayName, String email, String subject) {
    var fixture = ServingStackFixture.acquire();
    ComposeAuthDatabaseInspector.resetAuthTables(fixture);
    fixture.resetOidcStub();
    fixture.selectOidcPersona(
        new ComposeOidcStubSupport.OidcPersona(subject, email, displayName, true, false));
    var initiated = AuthHttpFlowSupport.initiateLoginAndAuthorize(fixture);
    var callbackResponse =
        AuthHttpFlowSupport.sendCallbackWithOauthStateCookie(
            fixture, initiated.callbackPathWithQuery(), initiated.oauthStateCookieValue());
    AuthHttpFlowSupport.assertSuccessfulCallbackAndExtractSessionToken(callbackResponse);
    var normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
    var persisted =
        ComposeAuthDatabaseInspector.inspectPersistedUserByEmail(fixture, normalizedEmail);
    linkedInternalUserId = persisted.internalUserId();
    linkedOriginalSubject = subject;
  }

  /** Mutates google issuer_uri in PostgreSQL and restarts server so its provider cache is cold. */
  @Given(
      "the Google OAuth provider issuer URI in PostgreSQL is mismatched and the server restarts"
          + " cold")
  public void googleProviderIssuerUriIsMismatchedAndServerRestartsCold() {
    var fixture = ServingStackFixture.acquire();
    googleIssuerMutated = true;
    ComposeAuthDatabaseInspector.setMismatchedGoogleProviderIssuerUri(fixture);
    fixture.stopServerContainer();
    fixture.startServerContainer();
    fixture.awaitHealthzStatus(200, SERVER_RESTART_TIMEOUT);
  }

  /** Requests GET /api/auth/login/google directly through the Front Door Proxy. */
  @When("an external client initiates Google login through the Front Door Proxy")
  public void externalClientInitiatesGoogleLogin() {
    lastLoginResponse =
        ServingStackFixture.acquire().sendRequest("GET", AuthHttpFlowSupport.LOGIN_PATH);
  }

  /** Sends a callback request carrying an unknown state token through the Front Door Proxy. */
  @When("an external client sends an OIDC callback with an unknown state parameter")
  public void externalClientSendsCallbackWithUnknownState() {
    lastCallbackResponse =
        ServingStackFixture.acquire()
            .sendRequest(
                "GET",
                AuthHttpFlowSupport.CALLBACK_PATH + "?code=invalid-code&state=unknown-state-token");
  }

  /** Initiates GET /api/auth/login/google and follows the oidc-stub /authorize redirect. */
  @When("an HTTP client initiates Google login and follows the OIDC authorization redirect")
  public void httpClientInitiatesLoginAndFollowsAuthorize() {
    initiatedCallback =
        AuthHttpFlowSupport.initiateLoginAndAuthorize(ServingStackFixture.acquire());
  }

  /** Submits the initiated callback without tayt_oauth_state and with a mismatched cookie value. */
  @When(
      "an attacker submits that OIDC callback without the tayt_oauth_state cookie and with a"
          + " mismatched cookie")
  public void attackerSubmitsCallbackWithoutAndWithMismatchedCookie() {
    var fixture = ServingStackFixture.acquire();
    var initiated = requireInitiatedCallback();
    missingCookieCallbackResponse =
        AuthHttpFlowSupport.sendCallbackWithoutCookie(fixture, initiated.callbackPathWithQuery());
    mismatchedCookieCallbackResponse =
        AuthHttpFlowSupport.sendCallbackWithOauthStateCookie(
            fixture, initiated.callbackPathWithQuery(), "mismatched-browser-binding-token");
  }

  /** Executes a full HTTP login initiation, /authorize redirect, and callback with cookie. */
  @When("an HTTP client completes a full OIDC login and callback through the Front Door Proxy")
  public void httpClientCompletesFullOidcLoginAndCallback() {
    var fixture = ServingStackFixture.acquire();
    var initiated = AuthHttpFlowSupport.initiateLoginAndAuthorize(fixture);
    initiatedCallback = initiated;
    lastCallbackResponse =
        AuthHttpFlowSupport.sendCallbackWithOauthStateCookie(
            fixture, initiated.callbackPathWithQuery(), initiated.oauthStateCookieValue());
  }

  /** Completes a valid OIDC callback and immediately replays the exact same code/state/cookie. */
  @When(
      "an HTTP client completes a valid OIDC login and callback and then replays the exact same"
          + " callback with the same tayt_oauth_state cookie")
  public void httpClientCompletesCallbackAndReplaysExactCallback() {
    var fixture = ServingStackFixture.acquire();
    var initiated = AuthHttpFlowSupport.initiateLoginAndAuthorize(fixture);
    initiatedCallback = initiated;
    var firstCallback =
        AuthHttpFlowSupport.sendCallbackWithOauthStateCookie(
            fixture, initiated.callbackPathWithQuery(), initiated.oauthStateCookieValue());
    AuthHttpFlowSupport.assertSuccessfulCallbackAndExtractSessionToken(firstCallback);
    assertThat(ComposeAuthDatabaseInspector.countTableRowsAsAdmin(fixture, "tayt_user.users"))
        .isEqualTo(1);
    assertThat(
            ComposeAuthDatabaseInspector.countTableRowsAsAdmin(fixture, "tayt_admin.user_sessions"))
        .isEqualTo(1);
    lastCallbackResponse =
        AuthHttpFlowSupport.sendCallbackWithOauthStateCookie(
            fixture, initiated.callbackPathWithQuery(), initiated.oauthStateCookieValue());
  }

  /** Attempts sign-in with a second OIDC subject carrying an already-registered email address. */
  @When(
      "a second Google OIDC subject {string} attempts to sign in with verified email {string} for"
          + " {string}")
  public void secondOidcSubjectAttemptsSignInWithExistingEmail(
      String secondSubject, String email, String displayName) {
    var fixture = ServingStackFixture.acquire();
    fixture.selectOidcPersona(
        new ComposeOidcStubSupport.OidcPersona(secondSubject, email, displayName, true, false));
    var initiated = AuthHttpFlowSupport.initiateLoginAndAuthorize(fixture);
    lastCallbackResponse =
        AuthHttpFlowSupport.sendCallbackWithOauthStateCookie(
            fixture, initiated.callbackPathWithQuery(), initiated.oauthStateCookieValue());
  }

  /** Asserts uncorrelated callback returned ProblemDetail without Set-Cookie and wrote 0 rows. */
  @Then(
      "the callback fails with OpenAPI-valid status {int} problem details without setting cookies"
          + " and persists zero users or sessions")
  public void uncorrelatedCallbackFailsWithOpenApiProblemDetails(int expectedStatus) {
    assertUncorrelatedCallbackProblemResponse(requireLastCallbackResponse(), expectedStatus);
    assertZeroPersistedAuthRows(ServingStackFixture.acquire());
  }

  /** Asserts consumed callback failed with ProblemDetail, cleared state cookie, wrote 0 rows. */
  @Then(
      "the callback fails with OpenAPI-valid status {int} problem details, clears tayt_oauth_state,"
          + " and persists zero users or sessions")
  public void consumedCallbackFailsWithOpenApiProblemDetails(int expectedStatus) {
    assertConsumedCallbackProblemResponse(requireLastCallbackResponse(), expectedStatus);
    assertZeroPersistedAuthRows(ServingStackFixture.acquire());
  }

  /** Asserts both missing-cookie and mismatched-cookie CSRF attempts returned 401 cleanly. */
  @Then(
      "both forged callbacks fail with OpenAPI-valid status 401 problem details without issuing a"
          + " session cookie or persisting records")
  public void bothForgedCallbacksFailWith401AndZeroRows() {
    assertUncorrelatedCallbackProblemResponse(requireMissingCookieCallbackResponse(), 401);
    assertUncorrelatedCallbackProblemResponse(requireMismatchedCookieCallbackResponse(), 401);
    assertZeroPersistedAuthRows(ServingStackFixture.acquire());
  }

  /** Verifies the legitimate browser with the real tayt_oauth_state cookie can still redeem it. */
  @Then(
      "the original browser presenting its real tayt_oauth_state cookie can still redeem the"
          + " callback to sign in")
  public void originalBrowserCanStillRedeemCallback() {
    var fixture = ServingStackFixture.acquire();
    var initiated = requireInitiatedCallback();
    var redeemResponse =
        AuthHttpFlowSupport.sendCallbackWithOauthStateCookie(
            fixture, initiated.callbackPathWithQuery(), initiated.oauthStateCookieValue());
    var rawSessionToken =
        AuthHttpFlowSupport.assertSuccessfulCallbackAndExtractSessionToken(redeemResponse);
    var sessionResponse =
        fixture.sendRequestWithHeaders(
            "GET",
            SESSION_PATH,
            ImmutableMap.of(
                "Cookie", AuthHttpFlowSupport.SESSION_COOKIE_NAME + "=" + rawSessionToken));
    AuthStepAssertions.assertValidOpenApiJson(validator(), sessionResponse, 200, JSON_MEDIA_TYPE);
    AuthStepAssertions.assertAuthenticatedSessionMatchesDatabase(
        fixture, sessionResponse.body(), false);
    assertThat(
            ComposeAuthDatabaseInspector.countTableRowsAsAdmin(
                fixture, "tayt_admin.oauth_authorization_requests"))
        .isZero();
  }

  /** Asserts HAProxy preserved HTTP 503 ProblemDetail without rewriting it to 500. */
  @Then(
      "the Front Door Proxy preserves OpenAPI-valid status 503 problem details without persisting"
          + " records and the OIDC stub resets cleanly")
  public void frontDoorPreserves503ProblemDetailsAndResetsStub() {
    var fixture = ServingStackFixture.acquire();
    try {
      assertConsumedCallbackProblemResponse(requireLastCallbackResponse(), 503);
      assertZeroPersistedAuthRows(fixture);
    } finally {
      fixture.resetOidcStub();
    }
  }

  /** Asserts replaying a consumed state returned 401 ProblemDetail with no new session row. */
  @Then(
      "the replayed callback fails with OpenAPI-valid status 401 problem details without issuing a"
          + " new session")
  public void replayedCallbackFailsWith401AndNoNewSession() {
    assertUncorrelatedCallbackProblemResponse(requireLastCallbackResponse(), 401);
    var fixture = ServingStackFixture.acquire();
    assertThat(ComposeAuthDatabaseInspector.countTableRowsAsAdmin(fixture, "tayt_user.users"))
        .isEqualTo(1);
    assertThat(
            ComposeAuthDatabaseInspector.countTableRowsAsAdmin(
                fixture, "tayt_admin.oauth_identities"))
        .isEqualTo(1);
    assertThat(
            ComposeAuthDatabaseInspector.countTableRowsAsAdmin(fixture, "tayt_admin.user_sessions"))
        .as("replayed callback must not create a second session row")
        .isEqualTo(1);
  }

  /** Asserts a second subject with an existing email returns 409 and does not link accounts. */
  @Then(
      "the callback fails with OpenAPI-valid status 409 problem details, clears tayt_oauth_state,"
          + " and leaves exactly 1 user, 1 OAuth identity, and 1 session")
  public void callbackFailsWith409AndDoesNotLinkExistingUser() {
    assertConsumedCallbackProblemResponse(requireLastCallbackResponse(), 409);
    var fixture = ServingStackFixture.acquire();
    var internalUserId = requireLinkedInternalUserId();
    assertThat(ComposeAuthDatabaseInspector.countTableRowsAsAdmin(fixture, "tayt_user.users"))
        .isEqualTo(1);
    assertThat(ComposeAuthDatabaseInspector.countTableRowsAsAdmin(fixture, "tayt_user.user_emails"))
        .isEqualTo(1);
    assertThat(
            ComposeAuthDatabaseInspector.countTableRowsAsAdmin(
                fixture, "tayt_admin.oauth_identities"))
        .isEqualTo(1);
    assertThat(
            ComposeAuthDatabaseInspector.countTableRowsAsAdmin(fixture, "tayt_admin.user_sessions"))
        .isEqualTo(1);
    assertThat(
            ComposeAuthDatabaseInspector.countTableRowsAsAdmin(
                fixture, "tayt_admin.oauth_authorization_requests"))
        .isZero();
    assertThat(ComposeAuthDatabaseInspector.findOauthSubjectsForUser(fixture, internalUserId))
        .containsExactly(requireLinkedOriginalSubject());
  }

  /** Asserts issuer mismatch fails closed with OpenAPI-valid 503 and preserves issuer_uri. */
  @Then(
      "Google login fails closed with OpenAPI-valid status 503 problem details, creates zero"
          + " authorization requests, and keeps the provider issuer URI immutable")
  public void googleLoginFailsClosedWith503AndPreservesIssuerUri() {
    var response = requireLastLoginResponse();
    AuthStepAssertions.assertValidOpenApiJson(validator(), response, 503, PROBLEM_JSON_MEDIA_TYPE);
    AuthStepAssertions.assertProblemDetailStatus(response, 503);
    assertThat(response.header("location"))
        .as("no redirect Location may be emitted on issuer mismatch")
        .isNull();
    assertThat(response.headerValues("set-cookie"))
        .as("no Set-Cookie headers may be emitted on issuer mismatch")
        .isEmpty();
    var fixture = ServingStackFixture.acquire();
    assertThat(
            ComposeAuthDatabaseInspector.countTableRowsAsAdmin(
                fixture, "tayt_admin.oauth_authorization_requests"))
        .as("issuer mismatch must not insert oauth_authorization_requests rows")
        .isZero();
    assertThat(ComposeAuthDatabaseInspector.readGoogleProviderIssuerUri(fixture))
        .as("tayt_admin.oauth_providers.issuer_uri must remain immutable")
        .isEqualTo(ComposeAuthDatabaseInspector.MISMATCHED_ISSUER_URI);
  }

  private void assertUncorrelatedCallbackProblemResponse(
      HttpProbeResponse response, int expectedStatus) {
    AuthStepAssertions.assertValidOpenApiJson(
        validator(), response, expectedStatus, PROBLEM_JSON_MEDIA_TYPE);
    AuthStepAssertions.assertProblemDetailStatus(response, expectedStatus);
    AuthHttpFlowSupport.assertUncorrelatedCallbackFailureCookies(response);
  }

  private void assertConsumedCallbackProblemResponse(
      HttpProbeResponse response, int expectedStatus) {
    AuthStepAssertions.assertValidOpenApiJson(
        validator(), response, expectedStatus, PROBLEM_JSON_MEDIA_TYPE);
    AuthStepAssertions.assertProblemDetailStatus(response, expectedStatus);
    AuthHttpFlowSupport.assertConsumedCallbackFailureCookies(response);
  }

  private static void assertZeroPersistedAuthRows(ServingStackFixture fixture) {
    assertThat(ComposeAuthDatabaseInspector.countTableRowsAsAdmin(fixture, "tayt_user.users"))
        .isZero();
    assertThat(
            ComposeAuthDatabaseInspector.countTableRowsAsAdmin(
                fixture, "tayt_admin.oauth_identities"))
        .isZero();
    assertThat(
            ComposeAuthDatabaseInspector.countTableRowsAsAdmin(fixture, "tayt_admin.user_sessions"))
        .isZero();
  }

  private AuthHttpFlowSupport.InitiatedOidcCallback requireInitiatedCallback() {
    if (initiatedCallback == null) {
      throw new AssertionError("No initiated OIDC callback recorded");
    }
    return initiatedCallback;
  }

  private HttpProbeResponse requireLastLoginResponse() {
    if (lastLoginResponse == null) {
      throw new AssertionError("No OIDC login response recorded");
    }
    return lastLoginResponse;
  }

  private HttpProbeResponse requireLastCallbackResponse() {
    if (lastCallbackResponse == null) {
      throw new AssertionError("No OIDC callback response recorded");
    }
    return lastCallbackResponse;
  }

  private HttpProbeResponse requireMissingCookieCallbackResponse() {
    if (missingCookieCallbackResponse == null) {
      throw new AssertionError("No missing-cookie callback response recorded");
    }
    return missingCookieCallbackResponse;
  }

  private HttpProbeResponse requireMismatchedCookieCallbackResponse() {
    if (mismatchedCookieCallbackResponse == null) {
      throw new AssertionError("No mismatched-cookie callback response recorded");
    }
    return mismatchedCookieCallbackResponse;
  }

  private UUID requireLinkedInternalUserId() {
    if (linkedInternalUserId == null) {
      throw new AssertionError("No linked internal user ID recorded");
    }
    return linkedInternalUserId;
  }

  private String requireLinkedOriginalSubject() {
    if (linkedOriginalSubject == null) {
      throw new AssertionError("No original OIDC subject recorded");
    }
    return linkedOriginalSubject;
  }

  private OpenApiContractValidator validator() {
    if (contractValidator == null) {
      contractValidator = OpenApiContractValidator.fromDefaultClasspath();
    }
    return contractValidator;
  }
}
