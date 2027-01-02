package org.larpconnect.tayt.integration.cucumber;

import static org.assertj.core.api.Assertions.assertThat;
import static org.larpconnect.tayt.integration.cucumber.ProfileApiHttpSupport.cookieHeaders;
import static org.larpconnect.tayt.integration.cucumber.ProfileApiHttpSupport.sameOriginCookieHeaders;
import static org.larpconnect.tayt.integration.cucumber.ProfileApiHttpSupport.serializeJson;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.errorprone.annotations.Immutable;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.jspecify.annotations.Nullable;

final class StudioApiHttpSupport {

  static final String STUDIOS_PATH = "/api/v1/studios";
  static final String SESSION_PATH = "/api/auth/session";
  static final String INVALID_LEADING_DIGIT_ALIAS = "1st-guild";
  static final String INVALID_RESERVED_ALIAS = "studios";
  static final String INVALID_HYPHENATED_UUID_ALIAS = "a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d";
  static final String INVALID_COMPACT_UUID_ALIAS = "abcdef0123456789abcdef0123456789";

  private static final Duration CONCURRENT_RESULT_TIMEOUT = Duration.ofSeconds(30);

  private StudioApiHttpSupport() {}

  static HttpProbeResponse fetchSession(
      ServingStackFixture fixture, ProfileApiHttpSupport.AuthenticatedHttpUser user) {
    return fetchSessionByToken(fixture, user.sessionToken());
  }

  static HttpProbeResponse fetchSessionByToken(ServingStackFixture fixture, String sessionToken) {
    return fixture.sendRequestWithHeaders("GET", SESSION_PATH, cookieHeaders(sessionToken));
  }

  static String reauthenticateViaHttpOidcReturningSessionToken(
      ServingStackFixture fixture, String displayName, String transientEmail, String subject) {
    fixture.selectOidcPersona(
        new ComposeOidcStubSupport.OidcPersona(subject, transientEmail, displayName, true, false));
    var initiated = AuthHttpFlowSupport.initiateLoginAndAuthorize(fixture);
    var callbackResponse =
        AuthHttpFlowSupport.sendCallbackWithOauthStateCookie(
            fixture, initiated.callbackPathWithQuery(), initiated.oauthStateCookieValue());
    return AuthHttpFlowSupport.assertSuccessfulCallbackAndExtractSessionToken(callbackResponse);
  }

  static void completeOnboardingViaHttp(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser user,
      String displayName) {
    var body = ProfileApiHttpSupport.onboardingDisplayNameJson(displayName);
    var response =
        fixture.sendJsonRequest(
            "POST", ProfileApiHttpSupport.MY_ONBOARDING_PATH, body, sameOriginCookieHeaders(user));
    assertThat(response.statusCode())
        .as("HTTP onboarding completion for %s", user.email())
        .isEqualTo(200);
  }

  static HttpProbeResponse createStudio(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser user,
      String displayName,
      String alias,
      @Nullable String description,
      @Nullable String ownerEmail) {
    return createStudio(fixture, user, displayName, alias, description, ownerEmail, null);
  }

  static HttpProbeResponse createStudio(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser user,
      String displayName,
      String alias,
      @Nullable String description,
      @Nullable String ownerEmail,
      @Nullable String inviteToken) {
    var body = buildCreateStudioBody(displayName, alias, description, ownerEmail, inviteToken);
    return fixture.sendJsonRequest("POST", STUDIOS_PATH, body, sameOriginCookieHeaders(user));
  }

  static HttpProbeResponse createStudioWithoutCsrf(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser user,
      String displayName,
      String alias) {
    var body = buildCreateStudioBody(displayName, alias, null, null, null);
    var headers =
        ImmutableMap.of(
            "Cookie",
            ComposeAuthBrowserSupport.SESSION_COOKIE_NAME
                + "="
                + user.sessionToken()
                + "; "
                + AuthHttpFlowSupport.XSRF_COOKIE_NAME
                + "="
                + user.xsrfToken(),
            "Origin",
            ComposeOidcStubSupport.HAPROXY_PUBLIC_BASE_URL,
            "Sec-Fetch-Site",
            "same-origin");
    return fixture.sendJsonRequest("POST", STUDIOS_PATH, body, headers);
  }

  static HttpProbeResponse createStudioUnauthenticated(
      ServingStackFixture fixture, String displayName, String alias) {
    var anonymousXsrf = AuthHttpFlowSupport.fetchXsrfToken(fixture, null);
    var body = buildCreateStudioBody(displayName, alias, null, null, null);
    var headers =
        ImmutableMap.of(
            "Cookie",
            AuthHttpFlowSupport.XSRF_COOKIE_NAME + "=" + anonymousXsrf,
            "Origin",
            ComposeOidcStubSupport.HAPROXY_PUBLIC_BASE_URL,
            "Sec-Fetch-Site",
            "same-origin",
            AuthHttpFlowSupport.XSRF_HEADER_NAME,
            anonymousXsrf);
    return fixture.sendJsonRequest("POST", STUDIOS_PATH, body, headers);
  }

  static HttpProbeResponse listStudios(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser user,
      boolean mine,
      @Nullable Integer pageSize,
      @Nullable String pageToken) {
    var path = buildListPath(mine, pageSize, pageToken);
    return fixture.sendRequestWithHeaders("GET", path, cookieHeaders(user.sessionToken()));
  }

  static HttpProbeResponse listStudiosUnauthenticated(ServingStackFixture fixture) {
    return fixture.sendRequest("GET", STUDIOS_PATH);
  }

  static HttpProbeResponse fetchStudio(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser user,
      String target) {
    return fixture.sendRequestWithHeaders(
        "GET", STUDIOS_PATH + "/" + target, cookieHeaders(user.sessionToken()));
  }

  static ImmutableList<HttpProbeResponse> sendInvalidAliasProbes(
      ServingStackFixture fixture, ProfileApiHttpSupport.AuthenticatedHttpUser user) {
    var badAliases =
        ImmutableList.of(
            INVALID_LEADING_DIGIT_ALIAS,
            INVALID_RESERVED_ALIAS,
            INVALID_HYPHENATED_UUID_ALIAS,
            INVALID_COMPACT_UUID_ALIAS);
    var responses = ImmutableList.<HttpProbeResponse>builder();
    for (var alias : badAliases) {
      responses.add(createStudio(fixture, user, "Invalid Alias Studio", alias, null, null));
    }
    return responses.build();
  }

  static ImmutableList<HttpProbeResponse> sendInvalidPayloadProbes(
      ServingStackFixture fixture, ProfileApiHttpSupport.AuthenticatedHttpUser user) {
    return ImmutableList.of(
        createStudio(fixture, user, "Empty Owner Studio", "empty-owner-studio", null, ""),
        createStudio(fixture, user, "C1\u0085Studio", "c1-name-studio", null, null),
        createStudio(fixture, user, "Bidi\u202EStudio", "bidi-name-studio", null, null),
        createStudio(fixture, user, "Valid Name", "c1-desc-studio", "Line 1\nC1\u0085Desc", null),
        createStudio(
            fixture, user, "Valid Name", "bidi-desc-studio", "Line 1\nBidi\u202EDesc", null));
  }

  static ImmutableList<HttpProbeResponse> sendConcurrentCreateStudios(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser user,
      String firstDisplayName,
      String firstAlias,
      String secondDisplayName,
      String secondAlias) {
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var first =
          executor.submit(
              () -> createStudio(fixture, user, firstDisplayName, firstAlias, null, null));
      var second =
          executor.submit(
              () -> createStudio(fixture, user, secondDisplayName, secondAlias, null, null));
      return ImmutableList.of(awaitFuture(first, firstAlias), awaitFuture(second, secondAlias));
    }
  }

  private static String buildCreateStudioBody(
      String displayName,
      String alias,
      @Nullable String description,
      @Nullable String ownerEmail,
      @Nullable String inviteToken) {
    var payload = new LinkedHashMap<String, Object>();
    payload.put("displayName", displayName);
    payload.put("alias", alias);
    if (description != null) {
      payload.put("description", description);
    }
    if (ownerEmail != null) {
      payload.put("ownerEmail", ownerEmail);
    }
    if (inviteToken != null) {
      payload.put("inviteToken", inviteToken);
    }
    return serializeJson(payload);
  }

  private static String buildListPath(
      boolean mine, @Nullable Integer pageSize, @Nullable String pageToken) {
    var params = ImmutableList.<String>builder();
    if (mine) {
      params.add("mine=true");
    }
    if (pageSize != null) {
      params.add("pageSize=" + pageSize);
    }
    if (pageToken != null && !pageToken.isEmpty()) {
      params.add("pageToken=" + URLEncoder.encode(pageToken, StandardCharsets.UTF_8));
    }
    var list = params.build();
    return list.isEmpty() ? STUDIOS_PATH : STUDIOS_PATH + "?" + String.join("&", list);
  }

  private static HttpProbeResponse awaitFuture(Future<HttpProbeResponse> future, String alias) {
    try {
      return future.get(CONCURRENT_RESULT_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted awaiting concurrent create " + alias, ex);
    } catch (ExecutionException ex) {
      throw new IllegalStateException(
          "Concurrent studio creation failed for " + alias,
          ex.getCause() != null ? ex.getCause() : ex);
    } catch (TimeoutException ex) {
      throw new IllegalStateException("Timed out awaiting concurrent create " + alias, ex);
    }
  }

  @Immutable
  record SelfServeProbeBatch(
      HttpProbeResponse unauthList,
      HttpProbeResponse unauthCreate,
      HttpProbeResponse missingCsrfCreate,
      HttpProbeResponse ownerEmailEscalation,
      ImmutableList<HttpProbeResponse> invalidAliasResponses,
      ImmutableList<HttpProbeResponse> invalidPayloadResponses,
      HttpProbeResponse duplicateAliasResponse,
      HttpProbeResponse secondStudioCreate,
      HttpProbeResponse quotaExceededCreate,
      HttpProbeResponse directoryPage1,
      HttpProbeResponse directoryPage2,
      HttpProbeResponse mineListResponse,
      HttpProbeResponse byPublicIdResponse,
      HttpProbeResponse byAliasResponse,
      HttpProbeResponse byInternalUuidV7Response,
      HttpProbeResponse missingStudioResponse,
      ImmutableList<HttpProbeResponse> concurrentQuotaResponses) {}
}
