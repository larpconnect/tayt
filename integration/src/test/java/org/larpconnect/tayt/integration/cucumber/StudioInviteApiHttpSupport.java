package org.larpconnect.tayt.integration.cucumber;

import static com.google.common.base.Preconditions.checkArgument;
import static com.google.common.base.Preconditions.checkState;
import static org.larpconnect.tayt.integration.cucumber.ProfileApiHttpSupport.cookieHeaders;
import static org.larpconnect.tayt.integration.cucumber.ProfileApiHttpSupport.sameOriginCookieHeaders;
import static org.larpconnect.tayt.integration.cucumber.ProfileApiHttpSupport.serializeJson;

import com.google.common.base.Joiner;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.errorprone.annotations.Immutable;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.jspecify.annotations.Nullable;

final class StudioInviteApiHttpSupport {

  static final String STUDIO_INVITES_PATH = "/api/v1/studioInvites";
  static final String INSPECT_STUDIO_INVITE_PATH = "/api/v1/studioInvites:inspect";
  static final String REVOKE_SUFFIX = ":revoke";
  static final String EMPTY_JSON_OBJECT = "{}";
  static final String UNKNOWN_INVITE_TOKEN = "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA";
  static final String MALFORMED_INVITE_TOKEN = "not-a-valid-token!";
  static final String SHORT_PRINTABLE_INVITE_TOKEN = "short-token";
  static final String UNKNOWN_INVITE_UUID_V7 = "0195a000-0000-7000-8000-000000000999";
  static final String NON_UUID_V7_INVITE_ID = "550e8400-e29b-41d4-a716-446655440000";
  static final String MALFORMED_INVITE_ID = "not-a-uuid";
  static final String TAMPERED_PAGE_TOKEN = "tampered-cursor";
  static final String JVM_OVERFLOW_PAGE_TOKEN =
      Base64.getUrlEncoder()
          .withoutPadding()
          .encodeToString(
              "v1|+1000000000-12-31T23:59:59Z|01960b6a-7e20-7c10-8000-000000000071"
                  .getBytes(StandardCharsets.UTF_8));
  static final String PG_OVERFLOW_PAGE_TOKEN =
      Base64.getUrlEncoder()
          .withoutPadding()
          .encodeToString(
              "v1|+300000-01-01T00:00:00Z|01960b6a-7e20-7c10-8000-000000000071"
                  .getBytes(StandardCharsets.UTF_8));

  private static final Duration CONCURRENT_READY_TIMEOUT = Duration.ofSeconds(10);
  private static final Duration CONCURRENT_RESULT_TIMEOUT = Duration.ofSeconds(30);

  private StudioInviteApiHttpSupport() {}

  static HttpProbeResponse createInvite(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser user,
      @Nullable String restrictedEmail,
      @Nullable String label) {
    var body = buildCreateInviteBody(restrictedEmail, label);
    return fixture.sendJsonRequest(
        "POST", STUDIO_INVITES_PATH, body, sameOriginCookieHeaders(user));
  }

  static HttpProbeResponse createInviteWithoutCsrf(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser user,
      @Nullable String restrictedEmail,
      @Nullable String label) {
    var body = buildCreateInviteBody(restrictedEmail, label);
    return fixture.sendJsonRequest(
        "POST", STUDIO_INVITES_PATH, body, sameOriginWithoutCsrfHeaders(user));
  }

  static HttpProbeResponse createInviteUnauthenticated(ServingStackFixture fixture) {
    var anonymousXsrf = AuthHttpFlowSupport.fetchXsrfToken(fixture, null);
    return fixture.sendJsonRequest(
        "POST", STUDIO_INVITES_PATH, EMPTY_JSON_OBJECT, anonymousSameOriginHeaders(anonymousXsrf));
  }

  static HttpProbeResponse createInviteWithUnsupportedMediaType(
      ServingStackFixture fixture, ProfileApiHttpSupport.AuthenticatedHttpUser user) {
    return fixture
        .httpClient()
        .sendWithBody(
            "POST", STUDIO_INVITES_PATH, "text/plain", "label=bad", sameOriginCookieHeaders(user));
  }

  static HttpProbeResponse listInvites(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser user,
      @Nullable Integer pageSize,
      @Nullable String pageToken) {
    var path = buildListPath(pageSize, pageToken);
    return fixture.sendRequestWithHeaders("GET", path, cookieHeaders(user.sessionToken()));
  }

  static HttpProbeResponse listInvitesUnauthenticated(ServingStackFixture fixture) {
    return fixture.sendRequest("GET", STUDIO_INVITES_PATH);
  }

  static HttpProbeResponse revokeInvite(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser user,
      String inviteId) {
    var path = revokePath(inviteId);
    return fixture.sendJsonRequest("POST", path, EMPTY_JSON_OBJECT, sameOriginCookieHeaders(user));
  }

  static HttpProbeResponse revokeInviteWithoutCsrf(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser user,
      String inviteId) {
    var path = revokePath(inviteId);
    return fixture.sendJsonRequest(
        "POST", path, EMPTY_JSON_OBJECT, sameOriginWithoutCsrfHeaders(user));
  }

  static HttpProbeResponse revokeInviteUnauthenticated(
      ServingStackFixture fixture, String inviteId) {
    var anonymousXsrf = AuthHttpFlowSupport.fetchXsrfToken(fixture, null);
    var path = revokePath(inviteId);
    return fixture.sendJsonRequest(
        "POST", path, EMPTY_JSON_OBJECT, anonymousSameOriginHeaders(anonymousXsrf));
  }

  static HttpProbeResponse revokeInviteWithoutJsonContentType(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser user,
      String inviteId) {
    var path = revokePath(inviteId);
    return fixture.sendRequestWithHeaders("POST", path, sameOriginCookieHeaders(user));
  }

  static HttpProbeResponse inspectInvite(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser user,
      String inviteToken) {
    var body = serializeJson(ImmutableMap.of("inviteToken", inviteToken));
    return fixture.sendJsonRequest(
        "POST", INSPECT_STUDIO_INVITE_PATH, body, sameOriginCookieHeaders(user));
  }

  static HttpProbeResponse inspectInviteRawBody(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser user,
      String rawJsonBody) {
    return fixture.sendJsonRequest(
        "POST", INSPECT_STUDIO_INVITE_PATH, rawJsonBody, sameOriginCookieHeaders(user));
  }

  static HttpProbeResponse inspectInviteWithoutCsrf(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser user,
      String inviteToken) {
    var body = serializeJson(ImmutableMap.of("inviteToken", inviteToken));
    return fixture.sendJsonRequest(
        "POST", INSPECT_STUDIO_INVITE_PATH, body, sameOriginWithoutCsrfHeaders(user));
  }

  static HttpProbeResponse inspectInviteUnauthenticated(
      ServingStackFixture fixture, String inviteToken) {
    var anonymousXsrf = AuthHttpFlowSupport.fetchXsrfToken(fixture, null);
    var body = serializeJson(ImmutableMap.of("inviteToken", inviteToken));
    return fixture.sendJsonRequest(
        "POST", INSPECT_STUDIO_INVITE_PATH, body, anonymousSameOriginHeaders(anonymousXsrf));
  }

  static ImmutableList<HttpProbeResponse> sendConcurrentInviteRedemptions(
      ServingStackFixture fixture, ImmutableList<ConcurrentRedemptionAttempt> attempts) {
    checkArgument(attempts.size() >= 2, "Need at least 2 concurrent redemption attempts");
    var readyLatch = new CountDownLatch(attempts.size());
    var startLatch = new CountDownLatch(1);
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var futures = ImmutableList.<Future<HttpProbeResponse>>builder();
      for (var attempt : attempts) {
        futures.add(
            executor.submit(() -> {
              readyLatch.countDown();
              awaitLatch(startLatch, attempt.alias());
              return StudioApiHttpSupport.createStudio(
                  fixture,
                  attempt.user(),
                  attempt.displayName(),
                  attempt.alias(),
                  null,
                  null,
                  attempt.inviteToken());
            }));
      }
      awaitWorkersReady(readyLatch);
      startLatch.countDown();
      return collectConcurrentResponses(futures.build(), attempts);
    }
  }

  private static String buildCreateInviteBody(
      @Nullable String restrictedEmail, @Nullable String label) {
    var payload = ImmutableMap.<String, Object>builder();
    if (restrictedEmail != null) {
      payload.put("restrictedEmail", restrictedEmail);
    }
    if (label != null) {
      payload.put("label", label);
    }
    return serializeJson(payload.buildOrThrow());
  }

  private static String buildListPath(@Nullable Integer pageSize, @Nullable String pageToken) {
    var params = ImmutableList.<String>builder();
    if (pageSize != null) {
      params.add("pageSize=" + pageSize);
    }
    if (pageToken != null && !pageToken.isEmpty()) {
      params.add("pageToken=" + URLEncoder.encode(pageToken, StandardCharsets.UTF_8));
    }
    var list = params.build();
    return list.isEmpty()
        ? STUDIO_INVITES_PATH
        : STUDIO_INVITES_PATH + "?" + Joiner.on('&').join(list);
  }

  private static String revokePath(String inviteId) {
    checkArgument(!inviteId.isBlank(), "inviteId must not be blank");
    return STUDIO_INVITES_PATH + "/" + inviteId + REVOKE_SUFFIX;
  }

  private static ImmutableMap<String, String> sameOriginWithoutCsrfHeaders(
      ProfileApiHttpSupport.AuthenticatedHttpUser user) {
    return ImmutableMap.of(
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
  }

  private static ImmutableMap<String, String> anonymousSameOriginHeaders(String anonymousXsrf) {
    return ImmutableMap.of(
        "Cookie",
        AuthHttpFlowSupport.XSRF_COOKIE_NAME + "=" + anonymousXsrf,
        "Origin",
        ComposeOidcStubSupport.HAPROXY_PUBLIC_BASE_URL,
        "Sec-Fetch-Site",
        "same-origin",
        AuthHttpFlowSupport.XSRF_HEADER_NAME,
        anonymousXsrf);
  }

  private static void awaitWorkersReady(CountDownLatch readyLatch) {
    try {
      checkState(
          readyLatch.await(CONCURRENT_READY_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS),
          "Timed out waiting for concurrent invite redemption workers to reach barrier");
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted waiting for concurrent redemption barrier", ex);
    }
  }

  private static void awaitLatch(CountDownLatch startLatch, String alias) {
    try {
      checkState(
          startLatch.await(CONCURRENT_READY_TIMEOUT.toMillis(), TimeUnit.MILLISECONDS),
          "Timed out waiting for concurrent start signal for %s",
          alias);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted waiting for start latch for " + alias, ex);
    }
  }

  private static ImmutableList<HttpProbeResponse> collectConcurrentResponses(
      ImmutableList<Future<HttpProbeResponse>> futures,
      ImmutableList<ConcurrentRedemptionAttempt> attempts) {
    var results = ImmutableList.<HttpProbeResponse>builder();
    for (var idx = 0; idx < futures.size(); idx++) {
      results.add(awaitFuture(futures.get(idx), attempts.get(idx).alias()));
    }
    return results.build();
  }

  private static HttpProbeResponse awaitFuture(Future<HttpProbeResponse> future, String alias) {
    try {
      return future.get(CONCURRENT_RESULT_TIMEOUT.toSeconds(), TimeUnit.SECONDS);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(
          "Interrupted awaiting concurrent invite redemption " + alias, ex);
    } catch (ExecutionException ex) {
      throw new IllegalStateException(
          "Concurrent invite redemption failed for " + alias,
          ex.getCause() != null ? ex.getCause() : ex);
    } catch (TimeoutException ex) {
      throw new IllegalStateException(
          "Timed out awaiting concurrent invite redemption " + alias, ex);
    }
  }

  @Immutable
  record ConcurrentRedemptionAttempt(
      ProfileApiHttpSupport.AuthenticatedHttpUser user,
      String displayName,
      String alias,
      String inviteToken) {

    @Override
    public String toString() {
      return "ConcurrentRedemptionAttempt[user="
          + user.email()
          + ", alias="
          + alias
          + ", inviteToken=[REDACTED]]";
    }
  }
}
