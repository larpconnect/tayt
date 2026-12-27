package org.larpconnect.tayt.integration.cucumber;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableListMultimap;
import com.google.common.collect.ImmutableMap;
import com.google.errorprone.annotations.Immutable;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import tools.jackson.databind.json.JsonMapper;

final class ProfileApiHttpSupport {

  static final String MY_PROFILE_PATH = "/api/v1/users/me/profile";
  static final String MY_ONBOARDING_PATH = "/api/v1/users/me:completeOnboarding";
  static final String PRONOUN_PRESETS_PATH = "/api/v1/pronounPresets";
  static final String FIRST_PRESET_UUID = "01a2afa5-ac00-7000-8000-000000000001";
  static final String UNKNOWN_PRESET_UUID = "01a2afa5-ac00-7000-8000-000000000999";
  static final int FORBIDDEN_RESPONSE_COUNT = 15;
  static final int UNSUPPORTED_MEDIA_RESPONSE_COUNT = 4;
  static final int PAYLOAD_TOO_LARGE_RESPONSE_COUNT = 2;
  static final int INVALID_PAYLOAD_RESPONSE_COUNT = 9;

  private static final String TEXT_PLAIN_MEDIA_TYPE = "text/plain";
  private static final String FORM_URLENCODED_MEDIA_TYPE = "application/x-www-form-urlencoded";
  private static final String NON_JSON_FORM_BODY = "displayName=Alice";
  private static final int OVERSIZED_BACKGROUND_CHARS = 35_840;
  private static final String TRAILING_TOKEN_PATCH_JSON = "{\"displayName\":\"Alice\"} trailing";
  private static final String TRAILING_TOKEN_ONBOARDING_JSON =
      "{\"profile\":{\"displayName\":\"Alice\"}} trailing";
  private static final JsonMapper jsonMapper = JsonMapper.builder().build();

  private ProfileApiHttpSupport() {}

  static String serializeJson(Map<String, ?> payload) {
    return jsonMapper.writeValueAsString(payload);
  }

  static String profileDisplayNameJson(String displayName) {
    return serializeJson(ImmutableMap.of("displayName", displayName));
  }

  static String onboardingDisplayNameJson(String displayName) {
    return serializeJson(ImmutableMap.of("profile", ImmutableMap.of("displayName", displayName)));
  }

  static AuthenticatedHttpUser authenticateViaHttpOidc(
      ServingStackFixture fixture, String displayName, String email, String subject) {
    fixture.selectOidcPersona(
        new ComposeOidcStubSupport.OidcPersona(subject, email, displayName, true, false));
    var initiated = AuthHttpFlowSupport.initiateLoginAndAuthorize(fixture);
    var callbackResponse =
        AuthHttpFlowSupport.sendCallbackWithOauthStateCookie(
            fixture, initiated.callbackPathWithQuery(), initiated.oauthStateCookieValue());
    var token =
        AuthHttpFlowSupport.assertSuccessfulCallbackAndExtractSessionToken(callbackResponse);
    var xsrfToken = AuthHttpFlowSupport.fetchXsrfToken(fixture, token);
    var normalizedEmail = email.trim().toLowerCase(Locale.ROOT);
    var persisted =
        ComposeAuthDatabaseInspector.inspectPersistedUserByEmail(fixture, normalizedEmail);
    return new AuthenticatedHttpUser(
        persisted.internalUserId(), persisted.publicUserId(), normalizedEmail, token, xsrfToken);
  }

  static ImmutableMap<String, String> cookieHeaders(String sessionToken) {
    return ImmutableMap.of(
        "Cookie", ComposeAuthBrowserSupport.SESSION_COOKIE_NAME + "=" + sessionToken);
  }

  static ImmutableMap<String, String> sameOriginCookieHeaders(AuthenticatedHttpUser user) {
    return fetchSiteCookieHeaders(
        user, ComposeOidcStubSupport.HAPROXY_PUBLIC_BASE_URL, "same-origin");
  }

  private static ImmutableMap<String, String> fetchSiteCookieHeaders(
      AuthenticatedHttpUser user, String origin, String secFetchSite) {
    return ImmutableMap.of(
        "Cookie",
        sessionAndXsrfCookieHeader(user.sessionToken(), user.xsrfToken()),
        "Origin",
        origin,
        "Sec-Fetch-Site",
        secFetchSite,
        AuthHttpFlowSupport.XSRF_HEADER_NAME,
        user.xsrfToken());
  }

  private static String sessionAndXsrfCookieHeader(String sessionToken, String xsrfToken) {
    return ComposeAuthBrowserSupport.SESSION_COOKIE_NAME
        + "="
        + sessionToken
        + "; "
        + AuthHttpFlowSupport.XSRF_COOKIE_NAME
        + "="
        + xsrfToken;
  }

  static ImmutableList<HttpProbeResponse> paginateAllPronounPresets(
      ServingStackFixture fixture, String sessionToken, int pageSize) {
    var headers = cookieHeaders(sessionToken);
    var pages = ImmutableList.<HttpProbeResponse>builder();
    var page1 =
        fixture.sendRequestWithHeaders(
            "GET", PRONOUN_PRESETS_PATH + "?pageSize=" + pageSize, headers);
    pages.add(page1);
    var token1 = ProfileStepAssertions.readNextPageToken(page1.body());
    var page2 =
        fixture.sendRequestWithHeaders(
            "GET",
            PRONOUN_PRESETS_PATH + "?pageSize=" + pageSize + "&pageToken=" + encodeQuery(token1),
            headers);
    pages.add(page2);
    var token2 = ProfileStepAssertions.readNextPageToken(page2.body());
    var page3 =
        fixture.sendRequestWithHeaders(
            "GET",
            PRONOUN_PRESETS_PATH + "?pageSize=" + pageSize + "&pageToken=" + encodeQuery(token2),
            headers);
    pages.add(page3);
    return pages.build();
  }

  static NegativeApiBatch sendNegativeApiProbes(
      ServingStackFixture fixture, AuthenticatedHttpUser aliceUser, AuthenticatedHttpUser bobUser) {
    return new NegativeApiBatch(
        sendUnauthProbes(fixture),
        sendForbiddenProbes(fixture, aliceUser, bobUser),
        sendUnsupportedMediaProbes(fixture, aliceUser),
        sendPayloadTooLargeProbes(fixture, aliceUser),
        sendInvalidPayloadProbes(fixture, aliceUser));
  }

  private static UnauthProbes sendUnauthProbes(ServingStackFixture fixture) {
    var staleHeaders =
        ImmutableMap.of("Cookie", ComposeAuthBrowserSupport.SESSION_COOKIE_NAME + "=stale-invalid");
    return new UnauthProbes(
        fixture.sendRequest("GET", MY_PROFILE_PATH),
        fixture.sendRequestWithHeaders("GET", MY_PROFILE_PATH, staleHeaders),
        fixture.sendRequest("GET", PRONOUN_PRESETS_PATH));
  }

  private static ImmutableList<HttpProbeResponse> sendForbiddenProbes(
      ServingStackFixture fixture, AuthenticatedHttpUser aliceUser, AuthenticatedHttpUser bobUser) {
    return ImmutableList.<HttpProbeResponse>builder()
        .addAll(sendCrossUserForbiddenProbes(fixture, aliceUser, bobUser))
        .addAll(sendFetchSiteForbiddenProbes(fixture, aliceUser))
        .addAll(sendDuplicateOriginForbiddenProbes(fixture, aliceUser))
        .addAll(sendCsrfTokenForbiddenProbes(fixture, aliceUser))
        .build();
  }

  private static ImmutableList<HttpProbeResponse> sendCrossUserForbiddenProbes(
      ServingStackFixture fixture, AuthenticatedHttpUser aliceUser, AuthenticatedHttpUser bobUser) {
    var bobProfilePath = "/api/v1/users/" + bobUser.publicUserId() + "/profile";
    var crossUserGet =
        fixture.sendRequestWithHeaders(
            "GET", bobProfilePath, cookieHeaders(aliceUser.sessionToken()));
    var aliceSameOrigin = sameOriginCookieHeaders(aliceUser);
    var crossUserPatch =
        fixture.sendJsonRequest(
            "PATCH",
            bobProfilePath + "?updateMask=displayName",
            profileDisplayNameJson("Spoofed Bob"),
            aliceSameOrigin);
    var crossUserOnboard =
        fixture.sendJsonRequest(
            "POST",
            "/api/v1/users/" + bobUser.publicUserId() + ":completeOnboarding",
            onboardingDisplayNameJson("Spoofed Bob"),
            aliceSameOrigin);
    return ImmutableList.of(crossUserGet, crossUserPatch, crossUserOnboard);
  }

  private static ImmutableList<HttpProbeResponse> sendFetchSiteForbiddenProbes(
      ServingStackFixture fixture, AuthenticatedHttpUser aliceUser) {
    var patchBody = profileDisplayNameJson("Evil");
    var onboardBody = onboardingDisplayNameJson("Evil");
    var crossSite = fetchSiteCookieHeaders(aliceUser, "https://evil.example", "cross-site");
    var sameSite =
        fetchSiteCookieHeaders(
            aliceUser, ComposeOidcStubSupport.HAPROXY_PUBLIC_BASE_URL, "same-site");
    var noneSite =
        fetchSiteCookieHeaders(aliceUser, ComposeOidcStubSupport.HAPROXY_PUBLIC_BASE_URL, "none");
    return ImmutableList.of(
        fixture.sendJsonRequest("PATCH", MY_PROFILE_PATH, patchBody, crossSite),
        fixture.sendJsonRequest("POST", MY_ONBOARDING_PATH, onboardBody, crossSite),
        fixture.sendJsonRequest("PATCH", MY_PROFILE_PATH, patchBody, sameSite),
        fixture.sendJsonRequest("POST", MY_ONBOARDING_PATH, onboardBody, sameSite),
        fixture.sendJsonRequest("PATCH", MY_PROFILE_PATH, patchBody, noneSite),
        fixture.sendJsonRequest("POST", MY_ONBOARDING_PATH, onboardBody, noneSite));
  }

  private static ImmutableList<HttpProbeResponse> sendDuplicateOriginForbiddenProbes(
      ServingStackFixture fixture, AuthenticatedHttpUser aliceUser) {
    var duplicateOriginHeaders =
        ImmutableListMultimap.<String, String>builder()
            .put(
                "Cookie",
                sessionAndXsrfCookieHeader(aliceUser.sessionToken(), aliceUser.xsrfToken()))
            .put("Origin", ComposeOidcStubSupport.HAPROXY_PUBLIC_BASE_URL)
            .put("Origin", ComposeOidcStubSupport.HAPROXY_PUBLIC_BASE_URL)
            .put("Sec-Fetch-Site", "same-origin")
            .put(AuthHttpFlowSupport.XSRF_HEADER_NAME, aliceUser.xsrfToken())
            .build();
    var client = fixture.httpClient();
    return ImmutableList.of(
        client.sendWithJsonBodyAndMultiHeaders(
            "PATCH", MY_PROFILE_PATH, profileDisplayNameJson("Evil"), duplicateOriginHeaders),
        client.sendWithJsonBodyAndMultiHeaders(
            "POST", MY_ONBOARDING_PATH, onboardingDisplayNameJson("Evil"), duplicateOriginHeaders));
  }

  private static ImmutableList<HttpProbeResponse> sendCsrfTokenForbiddenProbes(
      ServingStackFixture fixture, AuthenticatedHttpUser aliceUser) {
    var patchBody = profileDisplayNameJson("Evil");
    var onboardBody = onboardingDisplayNameJson("Evil");
    var missingCsrfHeaders =
        ImmutableMap.of(
            "Cookie",
            sessionAndXsrfCookieHeader(aliceUser.sessionToken(), aliceUser.xsrfToken()),
            "Origin",
            ComposeOidcStubSupport.HAPROXY_PUBLIC_BASE_URL,
            "Sec-Fetch-Site",
            "same-origin");
    var mismatchedCsrfHeaders =
        ImmutableMap.of(
            "Cookie",
            sessionAndXsrfCookieHeader(aliceUser.sessionToken(), aliceUser.xsrfToken()),
            "Origin",
            ComposeOidcStubSupport.HAPROXY_PUBLIC_BASE_URL,
            "Sec-Fetch-Site",
            "same-origin",
            AuthHttpFlowSupport.XSRF_HEADER_NAME,
            "mismatched-xsrf-token");
    return ImmutableList.of(
        fixture.sendJsonRequest("PATCH", MY_PROFILE_PATH, patchBody, missingCsrfHeaders),
        fixture.sendJsonRequest("POST", MY_ONBOARDING_PATH, onboardBody, missingCsrfHeaders),
        fixture.sendJsonRequest("PATCH", MY_PROFILE_PATH, patchBody, mismatchedCsrfHeaders),
        fixture.sendJsonRequest("POST", MY_ONBOARDING_PATH, onboardBody, mismatchedCsrfHeaders));
  }

  private static ImmutableList<HttpProbeResponse> sendUnsupportedMediaProbes(
      ServingStackFixture fixture, AuthenticatedHttpUser aliceUser) {
    var sameOrigin = sameOriginCookieHeaders(aliceUser);
    var client = fixture.httpClient();
    return ImmutableList.of(
        client.sendWithBody(
            "PATCH", MY_PROFILE_PATH, TEXT_PLAIN_MEDIA_TYPE, NON_JSON_FORM_BODY, sameOrigin),
        client.sendWithBody(
            "PATCH", MY_PROFILE_PATH, FORM_URLENCODED_MEDIA_TYPE, NON_JSON_FORM_BODY, sameOrigin),
        client.sendWithBody(
            "POST", MY_ONBOARDING_PATH, TEXT_PLAIN_MEDIA_TYPE, NON_JSON_FORM_BODY, sameOrigin),
        client.sendWithBody(
            "POST",
            MY_ONBOARDING_PATH,
            FORM_URLENCODED_MEDIA_TYPE,
            NON_JSON_FORM_BODY,
            sameOrigin));
  }

  private static ImmutableList<HttpProbeResponse> sendPayloadTooLargeProbes(
      ServingStackFixture fixture, AuthenticatedHttpUser aliceUser) {
    var sameOrigin = sameOriginCookieHeaders(aliceUser);
    var oversizedText = "a".repeat(OVERSIZED_BACKGROUND_CHARS);
    var oversizedPatchRawJson = "{\"background\":\"" + oversizedText + "\"}";
    var oversizedOnboardingRawJson = "{\"profile\":{\"background\":\"" + oversizedText + "\"}}";
    return ImmutableList.of(
        fixture.sendJsonRequest("PATCH", MY_PROFILE_PATH, oversizedPatchRawJson, sameOrigin),
        fixture.sendJsonRequest(
            "POST", MY_ONBOARDING_PATH, oversizedOnboardingRawJson, sameOrigin));
  }

  private static ImmutableList<HttpProbeResponse> sendInvalidPayloadProbes(
      ServingStackFixture fixture, AuthenticatedHttpUser aliceUser) {
    var sameOrigin = sameOriginCookieHeaders(aliceUser);
    return ImmutableList.<HttpProbeResponse>builder()
        .addAll(sendValidationFailureProbes(fixture, sameOrigin))
        .addAll(sendTrailingTokenAndBidiProbes(fixture, sameOrigin))
        .build();
  }

  private static ImmutableList<HttpProbeResponse> sendValidationFailureProbes(
      ServingStackFixture fixture, ImmutableMap<String, String> sameOrigin) {
    return ImmutableList.of(
        fixture.sendJsonRequest(
            "PATCH",
            MY_PROFILE_PATH + "?updateMask=displayName",
            profileDisplayNameJson("   "),
            sameOrigin),
        fixture.sendJsonRequest(
            "PATCH",
            MY_PROFILE_PATH + "?updateMask=displayName",
            profileDisplayNameJson("Line1\nLine2"),
            sameOrigin),
        fixture.sendJsonRequest(
            "PATCH",
            MY_PROFILE_PATH + "?updateMask=background",
            serializeJson(ImmutableMap.of("background", "Null\u0000Byte")),
            sameOrigin),
        fixture.sendJsonRequest(
            "PATCH",
            MY_PROFILE_PATH + "?updateMask=unknownField",
            profileDisplayNameJson("Alice Vane"),
            sameOrigin));
  }

  private static ImmutableList<HttpProbeResponse> sendTrailingTokenAndBidiProbes(
      ServingStackFixture fixture, ImmutableMap<String, String> sameOrigin) {
    return ImmutableList.of(
        fixture.sendJsonRequest("PATCH", MY_PROFILE_PATH, TRAILING_TOKEN_PATCH_JSON, sameOrigin),
        fixture.sendJsonRequest(
            "POST", MY_ONBOARDING_PATH, TRAILING_TOKEN_ONBOARDING_JSON, sameOrigin),
        fixture.sendJsonRequest(
            "PATCH",
            MY_PROFILE_PATH + "?updateMask=displayName",
            profileDisplayNameJson("Alice\u202EVane"),
            sameOrigin),
        fixture.sendJsonRequest(
            "PATCH",
            MY_PROFILE_PATH + "?updateMask=background",
            serializeJson(ImmutableMap.of("background", "Line 1\n\u202ESpoofed")),
            sameOrigin),
        fixture.sendJsonRequest(
            "POST", MY_ONBOARDING_PATH, onboardingDisplayNameJson("Alice\u202EVane"), sameOrigin));
  }

  private static String encodeQuery(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8);
  }

  @Immutable
  record AuthenticatedHttpUser(
      UUID internalUserId,
      UUID publicUserId,
      String email,
      String sessionToken,
      String xsrfToken) {}

  @Immutable
  record UnauthProbes(
      HttpProbeResponse noCookie, HttpProbeResponse staleCookie, HttpProbeResponse unauthPresets) {}

  @Immutable
  record NegativeApiBatch(
      UnauthProbes unauth,
      ImmutableList<HttpProbeResponse> forbiddenResponses,
      ImmutableList<HttpProbeResponse> unsupportedMediaResponses,
      ImmutableList<HttpProbeResponse> payloadTooLargeResponses,
      ImmutableList<HttpProbeResponse> invalidPayloadResponses) {}
}
