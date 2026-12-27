package org.larpconnect.tayt.integration.cucumber;

import static org.assertj.core.api.Assertions.assertThat;
import static org.larpconnect.tayt.integration.cucumber.ProfileApiHttpSupport.FIRST_PRESET_UUID;
import static org.larpconnect.tayt.integration.cucumber.ProfileApiHttpSupport.FORBIDDEN_RESPONSE_COUNT;
import static org.larpconnect.tayt.integration.cucumber.ProfileApiHttpSupport.INVALID_PAYLOAD_RESPONSE_COUNT;
import static org.larpconnect.tayt.integration.cucumber.ProfileApiHttpSupport.MY_ONBOARDING_PATH;
import static org.larpconnect.tayt.integration.cucumber.ProfileApiHttpSupport.MY_PROFILE_PATH;
import static org.larpconnect.tayt.integration.cucumber.ProfileApiHttpSupport.PAYLOAD_TOO_LARGE_RESPONSE_COUNT;
import static org.larpconnect.tayt.integration.cucumber.ProfileApiHttpSupport.PRONOUN_PRESETS_PATH;
import static org.larpconnect.tayt.integration.cucumber.ProfileApiHttpSupport.UNKNOWN_PRESET_UUID;
import static org.larpconnect.tayt.integration.cucumber.ProfileApiHttpSupport.UNSUPPORTED_MEDIA_RESPONSE_COUNT;
import static org.larpconnect.tayt.integration.cucumber.ProfileApiHttpSupport.authenticateViaHttpOidc;
import static org.larpconnect.tayt.integration.cucumber.ProfileApiHttpSupport.cookieHeaders;
import static org.larpconnect.tayt.integration.cucumber.ProfileApiHttpSupport.sameOriginCookieHeaders;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import tools.jackson.databind.json.JsonMapper;

/**
 * Cucumber step definitions verifying Google AIP {@code /api/v1/*} HTTP/JSON wire conformance,
 * OpenAPI 3.1 templated path validation, {@code X-Trace-Id} correlation, pagination, idempotent
 * onboarding completion, masked PATCH semantics, and fail-closed security responses.
 */
public final class ProfileApiStepDefinitions {

  private static final JsonMapper jsonMapper = JsonMapper.builder().build();
  private static final String JSON_MEDIA_TYPE = "application/json";
  private static final String PROBLEM_JSON_MEDIA_TYPE = "application/problem+json";
  private static final String SESSION_PATH = "/api/auth/session";
  private static final String TRACE_ID_PROBE = "7a6b5c4d3e2f1a0b9c8d7e6f5a4b3c2d";
  private static final String PARENT_SPAN_PROBE = "1234567890abcdef";
  private static final String NORMALIZED_BACKGROUND = "Nordic & chamber larp.\nHappy to GM.";

  private ProfileApiHttpSupport.@Nullable AuthenticatedHttpUser alice;
  private ProfileApiHttpSupport.@Nullable AuthenticatedHttpUser bob;
  private @Nullable HttpProbeResponse preOnboardingPatchResponse;
  private @Nullable HttpProbeResponse firstOnboardingResponse;
  private @Nullable HttpProbeResponse replayOnboardingResponse;
  private @Nullable String firstCompleteTime;
  private @Nullable String onboardingCompletedAtBeforePatch;
  private @Nullable HttpProbeResponse maskedPronounUpdateResponse;
  private @Nullable HttpProbeResponse clearPronounResponse;
  private @Nullable ImmutableList<HttpProbeResponse> paginatedPresetResponses;
  private @Nullable HttpProbeResponse singlePresetResponse;
  private ProfileApiHttpSupport.@Nullable NegativeApiBatch negativeApiBatch;
  private @Nullable OpenApiContractValidator contractValidator;

  /** Resets auth state and authenticates one user via HTTP OIDC without completing onboarding. */
  @Given(
      "authentication state is clean and {string} with email {string} and subject {string} is"
          + " authenticated via HTTP OIDC")
  public void singleUserAuthenticatedViaHttpOidc(String displayName, String email, String subject) {
    var fixture = ServingStackFixture.acquire();
    ComposeAuthDatabaseInspector.resetAuthTables(fixture);
    fixture.resetOidcStub();
    alice = authenticateViaHttpOidc(fixture, displayName, email, subject);
    bob = null;
  }

  /** Resets auth state and authenticates Alice and Bob via HTTP OIDC for cross-user API tests. */
  @Given("authentication state is clean and Alice and Bob are authenticated via HTTP OIDC")
  public void aliceAndBobAuthenticatedViaHttpOidc() {
    var fixture = ServingStackFixture.acquire();
    ComposeAuthDatabaseInspector.resetAuthTables(fixture);
    fixture.resetOidcStub();
    alice =
        authenticateViaHttpOidc(
            fixture, "Alice Vane", "Alice.Vane@Example.org", "google-sub-alice-api");
    bob =
        authenticateViaHttpOidc(
            fixture, "Bob Thorne", "Bob.Thorne@Example.org", "google-sub-bob-api");
  }

  /** Patches displayName before onboarding using updateMask=displayName. */
  @When("the authenticated HTTP client updates display name to {string} before onboarding")
  public void authenticatedClientPatchesDisplayNameBeforeOnboarding(String updatedDisplayName) {
    var user = requireRecorded(alice, "Alice authenticated HTTP session");
    var body = jsonMapper.writeValueAsString(ImmutableMap.of("displayName", updatedDisplayName));
    preOnboardingPatchResponse =
        ServingStackFixture.acquire()
            .sendJsonRequest(
                "PATCH",
                MY_PROFILE_PATH + "?updateMask=displayName",
                body,
                sameOriginCookieHeaders(user));
  }

  /** Completes onboarding with pronouns and CRLF multi-line background, then replays it. */
  @When(
      "the authenticated HTTP client completes onboarding for {string} with pronouns {string} and a"
          + " multi-line background and replays completeOnboarding")
  public void authenticatedClientCompletesAndReplaysOnboarding(
      String displayName, String pronouns) {
    var fixture = ServingStackFixture.acquire();
    var user = requireRecorded(alice, "Alice authenticated HTTP session");
    var body =
        jsonMapper.writeValueAsString(
            ImmutableMap.of(
                "profile",
                ImmutableMap.of(
                    "displayName",
                    displayName,
                    "pronouns",
                    pronouns,
                    "background",
                    "Nordic & chamber larp.\r\nHappy to GM.")));
    firstOnboardingResponse =
        fixture.sendJsonRequest("POST", MY_ONBOARDING_PATH, body, sameOriginCookieHeaders(user));
    replayOnboardingResponse =
        fixture.sendJsonRequest("POST", MY_ONBOARDING_PATH, body, sameOriginCookieHeaders(user));
  }

  /** Patches only pronouns via updateMask=pronouns and then clears pronouns via empty body. */
  @When(
      "the authenticated HTTP client patches only pronouns to {string} via updateMask and then"
          + " clears pronouns via updateMask")
  public void authenticatedClientPatchesAndClearsPronouns(String updatedPronouns) {
    var fixture = ServingStackFixture.acquire();
    var user = requireRecorded(alice, "Alice authenticated HTTP session");
    onboardingCompletedAtBeforePatch =
        ComposeProfileDatabaseInspector.inspectProfileByEmail(fixture, user.email()).completedAt();
    var headers = sameOriginCookieHeaders(user);
    maskedPronounUpdateResponse =
        fixture.sendJsonRequest(
            "PATCH",
            MY_PROFILE_PATH + "?updateMask=pronouns",
            jsonMapper.writeValueAsString(ImmutableMap.of("pronouns", updatedPronouns)),
            headers);
    clearPronounResponse =
        fixture.sendJsonRequest(
            "PATCH",
            MY_PROFILE_PATH + "?updateMask=pronouns",
            jsonMapper.writeValueAsString(ImmutableMap.of()),
            headers);
  }

  /** Paginates GET /api/v1/pronounPresets with pageSize=3 across all pages and fetches one item. */
  @When(
      "the authenticated HTTP client lists pronoun presets with pageSize 3 across all pages and"
          + " fetches a single seeded preset by UUIDv7")
  public void authenticatedClientPaginatesAndFetchesSinglePreset() {
    var fixture = ServingStackFixture.acquire();
    var user = requireRecorded(alice, "Alice authenticated HTTP session");
    paginatedPresetResponses =
        ProfileApiHttpSupport.paginateAllPronounPresets(fixture, user.sessionToken(), 3);
    singlePresetResponse =
        fixture.sendRequestWithHeaders(
            "GET",
            PRONOUN_PRESETS_PATH + "/" + FIRST_PRESET_UUID,
            cookieHeaders(user.sessionToken()));
  }

  /** Sends unauthenticated, cross-user, non-same-origin, non-JSON, oversized, and bad probes. */
  @When(
      "clients send unauthenticated, cross-user, non-same-origin, non-JSON, oversized, and"
          + " invalid profile requests to \\/api\\/v1 endpoints")
  public void clientsSendNegativeApiRequests() {
    negativeApiBatch =
        ProfileApiHttpSupport.sendNegativeApiProbes(
            ServingStackFixture.acquire(),
            requireRecorded(alice, "Alice authenticated HTTP session"),
            requireRecorded(bob, "Bob authenticated HTTP session"));
  }

  /** Asserts pre-onboarding PATCH succeeded with OpenAPI JSON without completing onboarding. */
  @Then(
      "the pre-onboarding profile PATCH returns OpenAPI-valid JSON for {string} with X-Trace-Id"
          + " without completing onboarding")
  public void preOnboardingPatchSucceedsWithoutCompletingOnboarding(String expectedDisplayName) {
    var response = requireRecorded(preOnboardingPatchResponse, "pre-onboarding PATCH response");
    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator(), response, 200, JSON_MEDIA_TYPE);
    var user = requireRecorded(alice, "Alice authenticated HTTP session");
    ProfileStepAssertions.assertValidProfilePayload(
        response.body(), user.publicUserId(), expectedDisplayName, null, null);
    var fixture = ServingStackFixture.acquire();
    var sessionResp =
        fixture.sendRequestWithHeaders("GET", SESSION_PATH, cookieHeaders(user.sessionToken()));
    AuthStepAssertions.assertValidOpenApiJson(validator(), sessionResp, 200, JSON_MEDIA_TYPE);
    AuthStepAssertions.assertAuthenticatedSessionMatchesDatabase(
        fixture, sessionResp.body(), false);
    var dbSnapshot = ComposeProfileDatabaseInspector.inspectProfileByEmail(fixture, user.email());
    ProfileStepAssertions.assertPersistedProfileMatches(
        dbSnapshot, expectedDisplayName, false, null, null);
  }

  /** Asserts both completeOnboarding responses return OpenAPI JSON with identical completeTime. */
  @Then(
      "both completeOnboarding responses return OpenAPI-valid JSON for {string} with pronouns"
          + " {string} preserving original completeTime")
  public void bothCompleteOnboardingResponsesPreserveCompleteTime(
      String expectedDisplayName, String expectedPronouns) {
    var first = requireRecorded(firstOnboardingResponse, "first completeOnboarding response");
    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator(), first, 200, JSON_MEDIA_TYPE);
    var replay = requireRecorded(replayOnboardingResponse, "replayed completeOnboarding response");
    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator(), replay, 200, JSON_MEDIA_TYPE);
    var user = requireRecorded(alice, "Alice authenticated HTTP session");
    var t1 =
        ProfileStepAssertions.assertValidCompleteOnboardingPayload(
            first.body(),
            user.publicUserId(),
            expectedDisplayName,
            expectedPronouns,
            NORMALIZED_BACKGROUND);
    var t2 =
        ProfileStepAssertions.assertValidCompleteOnboardingPayload(
            replay.body(),
            user.publicUserId(),
            expectedDisplayName,
            expectedPronouns,
            NORMALIZED_BACKGROUND);
    assertThat(t2).as("idempotent replay must preserve original completeTime").isEqualTo(t1);
    firstCompleteTime = t1;
  }

  /** Verifies GET via users/me (with traceparent) and canonical UUIDv4 return canonical name. */
  @Then(
      "GET profile via users\\/me and canonical UUIDv4 public id both return canonical resource"
          + " name for {string} with pronouns {string}")
  public void getProfileViaMeAndPublicIdReturnCanonicalName(
      String expectedDisplayName, String expectedPronouns) {
    var user = requireRecorded(alice, "Alice authenticated HTTP session");
    var tracedHeaders =
        ImmutableMap.of(
            "Cookie",
            ComposeAuthBrowserSupport.SESSION_COOKIE_NAME + "=" + user.sessionToken(),
            "traceparent",
            "00-" + TRACE_ID_PROBE + "-" + PARENT_SPAN_PROBE + "-01");
    var fixture = ServingStackFixture.acquire();
    var meResp = fixture.sendRequestWithHeaders("GET", MY_PROFILE_PATH, tracedHeaders);
    var meTraceId =
        ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
            validator(), meResp, 200, JSON_MEDIA_TYPE);
    assertThat(meTraceId).as("W3C traceparent propagated to /api/v1").isEqualTo(TRACE_ID_PROBE);
    ProfileStepAssertions.assertValidProfilePayload(
        meResp.body(),
        user.publicUserId(),
        expectedDisplayName,
        expectedPronouns,
        NORMALIZED_BACKGROUND);

    var idResp =
        fixture.sendRequestWithHeaders(
            "GET",
            "/api/v1/users/" + user.publicUserId() + "/profile",
            cookieHeaders(user.sessionToken()));
    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator(), idResp, 200, JSON_MEDIA_TYPE);
    ProfileStepAssertions.assertValidProfilePayload(
        idResp.body(),
        user.publicUserId(),
        expectedDisplayName,
        expectedPronouns,
        NORMALIZED_BACKGROUND);
  }

  /** Asserts masked pronoun update preserved bio and clearing deleted the pronouns DB row. */
  @Then(
      "the masked pronoun update to {string} preserves the background for {string} and clearing"
          + " pronouns deletes the database projection row")
  public void maskedPronounUpdatePreservesBioAndClearingDeletesRow(
      String updatedPronouns, String expectedDisplayName) {
    var updated = requireRecorded(maskedPronounUpdateResponse, "masked pronoun PATCH response");
    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator(), updated, 200, JSON_MEDIA_TYPE);
    var user = requireRecorded(alice, "Alice authenticated HTTP session");
    ProfileStepAssertions.assertValidProfilePayload(
        updated.body(),
        user.publicUserId(),
        expectedDisplayName,
        updatedPronouns,
        NORMALIZED_BACKGROUND);

    var cleared = requireRecorded(clearPronounResponse, "clear pronouns PATCH response");
    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator(), cleared, 200, JSON_MEDIA_TYPE);
    ProfileStepAssertions.assertValidProfilePayload(
        cleared.body(), user.publicUserId(), expectedDisplayName, null, NORMALIZED_BACKGROUND);

    var dbAfter =
        ComposeProfileDatabaseInspector.inspectProfileByEmail(
            ServingStackFixture.acquire(), user.email());
    ProfileStepAssertions.assertPersistedProfileMatches(
        dbAfter, expectedDisplayName, true, null, NORMALIZED_BACKGROUND);
    assertThat(dbAfter.completedAt())
        .as("PATCH must not mutate user_onboarding_completions.completed_at")
        .isEqualTo(
            requireRecorded(onboardingCompletedAtBeforePatch, "pre-PATCH onboarding completed_at"));
    assertThat(requireRecorded(firstCompleteTime, "first completeTime")).isNotBlank();
  }

  /** Asserts paginated preset slices and single preset GET match all 8 ordered presets. */
  @Then(
      "every pronoun preset response conforms to OpenAPI 3.1 with X-Trace-Id and returns all 8"
          + " seeded presets in deterministic order")
  public void pronounPresetPaginationAndSingleGetValid() {
    var pages = requireRecorded(paginatedPresetResponses, "paginated pronoun preset responses");
    assertThat(pages).hasSize(3);
    var expectedSizes = ImmutableList.of(3, 3, 2);
    var collectedLabels = ImmutableList.<String>builder();
    for (var i = 0; i < pages.size(); i++) {
      var page = pages.get(i);
      ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
          validator(), page, 200, JSON_MEDIA_TYPE);
      collectedLabels.addAll(
          ProfileStepAssertions.extractAndValidatePronounPresetPage(
              page.body(), expectedSizes.get(i)));
      var nextToken = ProfileStepAssertions.readNextPageToken(page.body());
      if (i < pages.size() - 1) {
        assertThat(nextToken).as("non-final nextPageToken").isNotEmpty();
      } else {
        assertThat(nextToken).as("final nextPageToken").isEmpty();
      }
    }
    assertThat(collectedLabels.build())
        .containsExactlyElementsOf(ComposeProfileDatabaseInspector.EXPECTED_PRONOUN_PRESET_LABELS);

    var single = requireRecorded(singlePresetResponse, "single pronoun preset GET response");
    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator(), single, 200, JSON_MEDIA_TYPE);
    ProfileStepAssertions.assertValidPronounPresetPayload(
        single.body(), FIRST_PRESET_UUID, "he/him");
  }

  /** Verifies unknown UUIDv7 returns 404 while negative pageSize and bad pageToken return 400. */
  @Then(
      "requesting an unknown pronoun preset UUIDv7 returns OpenAPI-valid 404 while negative"
          + " pageSize and malformed pageToken return OpenAPI-valid 400")
  public void invalidPronounPresetRequestsFailClosed() {
    var fixture = ServingStackFixture.acquire();
    var user = requireRecorded(alice, "Alice authenticated HTTP session");
    var headers = cookieHeaders(user.sessionToken());
    var notFound =
        fixture.sendRequestWithHeaders(
            "GET", PRONOUN_PRESETS_PATH + "/" + UNKNOWN_PRESET_UUID, headers);
    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator(), notFound, 404, PROBLEM_JSON_MEDIA_TYPE);
    AuthStepAssertions.assertProblemDetailStatus(notFound, 404);

    var negPageSize =
        fixture.sendRequestWithHeaders("GET", PRONOUN_PRESETS_PATH + "?pageSize=-1", headers);
    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator(), negPageSize, 400, PROBLEM_JSON_MEDIA_TYPE);
    AuthStepAssertions.assertProblemDetailStatus(negPageSize, 400);

    var badToken =
        fixture.sendRequestWithHeaders(
            "GET", PRONOUN_PRESETS_PATH + "?pageToken=!!!not-base64!!!", headers);
    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator(), badToken, 400, PROBLEM_JSON_MEDIA_TYPE);
    AuthStepAssertions.assertProblemDetailStatus(badToken, 400);
  }

  /** Asserts unauthenticated /api/v1 requests return 401 and clear stale session cookies. */
  @Then(
      "unauthenticated \\/api\\/v1 requests return OpenAPI-valid 401 problem details clearing"
          + " stale cookies")
  public void unauthenticatedV1RequestsReturn401AndClearStaleCookie() {
    var unauth = requireRecorded(negativeApiBatch, "negative API batch").unauth();
    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator(), unauth.noCookie(), 401, PROBLEM_JSON_MEDIA_TYPE);
    assertThat(unauth.noCookie().headerValues("set-cookie"))
        .as("unauthenticated 401 without cookie must not emit tayt_session")
        .noneMatch(
            header -> header.startsWith(ComposeAuthBrowserSupport.SESSION_COOKIE_NAME + "="));

    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator(), unauth.staleCookie(), 401, PROBLEM_JSON_MEDIA_TYPE);
    ProfileStepAssertions.assertStaleSessionCookieCleared(unauth.staleCookie());

    ProfileStepAssertions.assertValidOpenApiJsonWithTraceId(
        validator(), unauth.unauthPresets(), 401, PROBLEM_JSON_MEDIA_TYPE);
  }

  /** Asserts cross-user, non-same-origin Sec-Fetch-Site, and duplicate Origin return 403. */
  @Then(
      "cross-user, non-same-origin Sec-Fetch-Site, and duplicate Origin \\/api\\/v1 requests"
          + " return OpenAPI-valid 403 problem details without mutating profiles")
  public void crossUserAndNonSameOriginRequestsReturn403WithoutMutation() {
    var forbidden = requireRecorded(negativeApiBatch, "negative API batch").forbiddenResponses();
    ProfileStepAssertions.assertAllProblemResponsesWithTraceId(
        validator(), forbidden, FORBIDDEN_RESPONSE_COUNT, 403);
    assertAliceAndBobProfilesUnmutated();
  }

  /** Asserts non-JSON Content-Type /api/v1 mutations return 415 without mutating profiles. */
  @Then(
      "non-JSON Content-Type \\/api\\/v1 mutations return OpenAPI-valid 415 problem details"
          + " without mutating profiles")
  public void nonJsonMutationsReturn415WithoutMutation() {
    var unsupported =
        requireRecorded(negativeApiBatch, "negative API batch").unsupportedMediaResponses();
    ProfileStepAssertions.assertAllProblemResponsesWithTraceId(
        validator(), unsupported, UNSUPPORTED_MEDIA_RESPONSE_COUNT, 415);
    assertAliceAndBobProfilesUnmutated();
  }

  /** Asserts oversized /api/v1 profile mutations return 413 with X-Trace-Id cleanly. */
  @Then(
      "oversized \\/api\\/v1 profile mutations return OpenAPI-valid 413 problem details with"
          + " X-Trace-Id without mutating profiles")
  public void oversizedMutationsReturn413WithTraceIdWithoutMutation() {
    var oversized =
        requireRecorded(negativeApiBatch, "negative API batch").payloadTooLargeResponses();
    ProfileStepAssertions.assertAllProblemResponsesWithTraceId(
        validator(), oversized, PAYLOAD_TOO_LARGE_RESPONSE_COUNT, 413);
    assertAliceAndBobProfilesUnmutated();
  }

  /** Asserts invalid blank, control-char, bidi, trailing-token, and mask requests return 400. */
  @Then(
      "invalid blank, control-character, bidi-override, trailing-token, and unknown updateMask"
          + " \\/api\\/v1 requests return OpenAPI-valid 400 problem details without mutating"
          + " profiles")
  public void invalidProfilePayloadsReturn400WithoutMutation() {
    var invalid = requireRecorded(negativeApiBatch, "negative API batch").invalidPayloadResponses();
    ProfileStepAssertions.assertAllProblemResponsesWithTraceId(
        validator(), invalid, INVALID_PAYLOAD_RESPONSE_COUNT, 400);
    assertAliceAndBobProfilesUnmutated();
  }

  private void assertAliceAndBobProfilesUnmutated() {
    var fixture = ServingStackFixture.acquire();
    var aliceSnapshot =
        ComposeProfileDatabaseInspector.inspectProfileByEmail(
            fixture, requireRecorded(alice, "Alice session").email());
    ProfileStepAssertions.assertPersistedProfileMatches(
        aliceSnapshot, "Alice Vane", false, null, null);
    var bobSnapshot =
        ComposeProfileDatabaseInspector.inspectProfileByEmail(
            fixture, requireRecorded(bob, "Bob session").email());
    ProfileStepAssertions.assertPersistedProfileMatches(
        bobSnapshot, "Bob Thorne", false, null, null);
  }

  private static <T> T requireRecorded(@Nullable T value, String description) {
    if (value == null) {
      throw new AssertionError("Missing " + description);
    }
    return value;
  }

  private OpenApiContractValidator validator() {
    if (contractValidator == null) {
      contractValidator = OpenApiContractValidator.fromDefaultClasspath();
    }
    return contractValidator;
  }
}
