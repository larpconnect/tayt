package org.larpconnect.tayt.integration.cucumber;

import static com.google.common.base.Preconditions.checkArgument;
import static com.google.common.base.Preconditions.checkState;
import static org.larpconnect.tayt.integration.cucumber.ProfileApiHttpSupport.cookieHeaders;
import static org.larpconnect.tayt.integration.cucumber.ProfileApiHttpSupport.sameOriginCookieHeaders;
import static org.larpconnect.tayt.integration.cucumber.ProfileApiHttpSupport.serializeJson;

import com.google.common.base.Joiner;
import com.google.common.base.Strings;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.errorprone.annotations.Immutable;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.jspecify.annotations.Nullable;

final class StudioRequestApiHttpSupport {

  static final String STUDIO_REQUESTS_PATH = "/api/v1/studioRequests";
  static final String CANCEL_SUFFIX = ":cancel";
  static final String APPROVE_SUFFIX = ":approve";
  static final String REJECT_SUFFIX = ":reject";
  static final String EMPTY_JSON_OBJECT = "{}";
  static final String UNKNOWN_REQUEST_UUID_V7 = "0195a000-0000-7000-8000-000000000999";
  static final String NON_UUID_V7_REQUEST_ID = "550e8400-e29b-41d4-a716-446655440000";
  static final String MALFORMED_REQUEST_ID = "not-a-uuid";
  static final String INVALID_RESERVED_REQUESTS_ALIAS = "studio-requests";

  private static final Duration CONCURRENT_READY_TIMEOUT = Duration.ofSeconds(10);
  private static final Duration CONCURRENT_RESULT_TIMEOUT = Duration.ofSeconds(30);

  private StudioRequestApiHttpSupport() {}

  static HttpProbeResponse createStudioRequest(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser user,
      String displayName,
      String alias,
      @Nullable String description,
      @Nullable String requestNote) {
    var body = buildCreateBody(displayName, alias, description, requestNote);
    return fixture.sendJsonRequest(
        "POST", STUDIO_REQUESTS_PATH, body, sameOriginCookieHeaders(user));
  }

  static HttpProbeResponse createStudioRequestWithoutCsrf(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser user,
      String displayName,
      String alias) {
    var body = buildCreateBody(displayName, alias, null, null);
    return fixture.sendJsonRequest(
        "POST", STUDIO_REQUESTS_PATH, body, sameOriginWithoutCsrfHeaders(user));
  }

  static HttpProbeResponse createStudioRequestUnauthenticated(
      ServingStackFixture fixture, String displayName, String alias) {
    var anonymousXsrf = AuthHttpFlowSupport.fetchXsrfToken(fixture, null);
    var body = buildCreateBody(displayName, alias, null, null);
    return fixture.sendJsonRequest(
        "POST", STUDIO_REQUESTS_PATH, body, anonymousSameOriginHeaders(anonymousXsrf));
  }

  static HttpProbeResponse createStudioRequestUnsupportedMediaType(
      ServingStackFixture fixture, ProfileApiHttpSupport.AuthenticatedHttpUser user) {
    return fixture
        .httpClient()
        .sendWithBody(
            "POST", STUDIO_REQUESTS_PATH, "text/plain", "alias=bad", sameOriginCookieHeaders(user));
  }

  static HttpProbeResponse listStudioRequests(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser user,
      @Nullable Boolean mine,
      @Nullable String state,
      @Nullable Integer pageSize,
      @Nullable String pageToken) {
    var path = buildListPath(mine, state, pageSize, pageToken);
    return fixture.sendRequestWithHeaders("GET", path, cookieHeaders(user.sessionToken()));
  }

  static HttpProbeResponse listStudioRequestsUnauthenticated(ServingStackFixture fixture) {
    return fixture.sendRequest("GET", STUDIO_REQUESTS_PATH);
  }

  static HttpProbeResponse cancelStudioRequest(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser user,
      String requestId) {
    return fixture.sendJsonRequest(
        "POST",
        actionPath(requestId, CANCEL_SUFFIX),
        EMPTY_JSON_OBJECT,
        sameOriginCookieHeaders(user));
  }

  static HttpProbeResponse cancelStudioRequestWithoutCsrf(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser user,
      String requestId) {
    return fixture.sendJsonRequest(
        "POST",
        actionPath(requestId, CANCEL_SUFFIX),
        EMPTY_JSON_OBJECT,
        sameOriginWithoutCsrfHeaders(user));
  }

  static HttpProbeResponse cancelStudioRequestUnauthenticated(
      ServingStackFixture fixture, String requestId) {
    var anonymousXsrf = AuthHttpFlowSupport.fetchXsrfToken(fixture, null);
    return fixture.sendJsonRequest(
        "POST",
        actionPath(requestId, CANCEL_SUFFIX),
        EMPTY_JSON_OBJECT,
        anonymousSameOriginHeaders(anonymousXsrf));
  }

  static HttpProbeResponse approveStudioRequest(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser user,
      String requestId) {
    return fixture.sendJsonRequest(
        "POST",
        actionPath(requestId, APPROVE_SUFFIX),
        EMPTY_JSON_OBJECT,
        sameOriginCookieHeaders(user));
  }

  static HttpProbeResponse approveStudioRequestWithoutCsrf(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser user,
      String requestId) {
    return fixture.sendJsonRequest(
        "POST",
        actionPath(requestId, APPROVE_SUFFIX),
        EMPTY_JSON_OBJECT,
        sameOriginWithoutCsrfHeaders(user));
  }

  static HttpProbeResponse approveStudioRequestUnauthenticated(
      ServingStackFixture fixture, String requestId) {
    var anonymousXsrf = AuthHttpFlowSupport.fetchXsrfToken(fixture, null);
    return fixture.sendJsonRequest(
        "POST",
        actionPath(requestId, APPROVE_SUFFIX),
        EMPTY_JSON_OBJECT,
        anonymousSameOriginHeaders(anonymousXsrf));
  }

  static HttpProbeResponse rejectStudioRequest(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser user,
      String requestId,
      @Nullable String sharedReason,
      @Nullable String privateReason) {
    var body = buildRejectBody(sharedReason, privateReason);
    return fixture.sendJsonRequest(
        "POST", actionPath(requestId, REJECT_SUFFIX), body, sameOriginCookieHeaders(user));
  }

  static HttpProbeResponse rejectStudioRequestWithoutCsrf(
      ServingStackFixture fixture,
      ProfileApiHttpSupport.AuthenticatedHttpUser user,
      String requestId) {
    return fixture.sendJsonRequest(
        "POST",
        actionPath(requestId, REJECT_SUFFIX),
        EMPTY_JSON_OBJECT,
        sameOriginWithoutCsrfHeaders(user));
  }

  static HttpProbeResponse rejectStudioRequestUnauthenticated(
      ServingStackFixture fixture, String requestId) {
    var anonymousXsrf = AuthHttpFlowSupport.fetchXsrfToken(fixture, null);
    return fixture.sendJsonRequest(
        "POST",
        actionPath(requestId, REJECT_SUFFIX),
        EMPTY_JSON_OBJECT,
        anonymousSameOriginHeaders(anonymousXsrf));
  }

  static ImmutableList<HttpProbeResponse> sendConcurrentStudioRequests(
      ServingStackFixture fixture, ImmutableList<ConcurrentRequestAttempt> attempts) {
    checkArgument(attempts.size() >= 2, "Need at least 2 concurrent studio request attempts");
    var readyLatch = new CountDownLatch(attempts.size());
    var startLatch = new CountDownLatch(1);
    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      var futures = ImmutableList.<Future<HttpProbeResponse>>builder();
      for (var attempt : attempts) {
        futures.add(
            executor.submit(() -> {
              readyLatch.countDown();
              awaitLatch(startLatch, attempt.alias());
              return createStudioRequest(
                  fixture,
                  attempt.user(),
                  attempt.displayName(),
                  attempt.alias(),
                  attempt.description(),
                  attempt.requestNote());
            }));
      }
      awaitWorkersReady(readyLatch);
      startLatch.countDown();
      return collectConcurrentResponses(futures.build(), attempts);
    }
  }

  private static String buildCreateBody(
      String displayName,
      String alias,
      @Nullable String description,
      @Nullable String requestNote) {
    var payload = ImmutableMap.<String, Object>builder();
    payload.put("displayName", displayName);
    payload.put("alias", alias);
    if (description != null) {
      payload.put("description", description);
    }
    if (requestNote != null) {
      payload.put("requestNote", requestNote);
    }
    return serializeJson(payload.buildOrThrow());
  }

  private static String buildRejectBody(
      @Nullable String sharedReason, @Nullable String privateReason) {
    var payload = ImmutableMap.<String, Object>builder();
    if (sharedReason != null) {
      payload.put("sharedReason", sharedReason);
    }
    if (privateReason != null) {
      payload.put("privateReason", privateReason);
    }
    return serializeJson(payload.buildOrThrow());
  }

  private static String buildListPath(
      @Nullable Boolean mine,
      @Nullable String state,
      @Nullable Integer pageSize,
      @Nullable String pageToken) {
    var params = ImmutableList.<String>builder();
    if (mine != null) {
      params.add("mine=" + mine);
    }
    if (state != null) {
      params.add("state=" + URLEncoder.encode(state, StandardCharsets.UTF_8));
    }
    if (pageSize != null) {
      params.add("pageSize=" + pageSize);
    }
    if (!Strings.isNullOrEmpty(pageToken)) {
      params.add("pageToken=" + URLEncoder.encode(pageToken, StandardCharsets.UTF_8));
    }
    var list = params.build();
    return list.isEmpty()
        ? STUDIO_REQUESTS_PATH
        : STUDIO_REQUESTS_PATH + "?" + Joiner.on('&').join(list);
  }

  private static String actionPath(String requestId, String suffix) {
    checkArgument(!requestId.isBlank(), "requestId must not be blank");
    return STUDIO_REQUESTS_PATH + "/" + requestId + suffix;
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
          "Timed out waiting for concurrent studio request workers to reach barrier");
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted waiting for concurrent request barrier", ex);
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
      ImmutableList<ConcurrentRequestAttempt> attempts) {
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
      throw new IllegalStateException("Interrupted awaiting concurrent request " + alias, ex);
    } catch (ExecutionException ex) {
      throw new IllegalStateException(
          "Concurrent studio request failed for " + alias,
          ex.getCause() != null ? ex.getCause() : ex);
    } catch (TimeoutException ex) {
      throw new IllegalStateException("Timed out awaiting concurrent request " + alias, ex);
    }
  }

  @Immutable
  record ConcurrentRequestAttempt(
      ProfileApiHttpSupport.AuthenticatedHttpUser user,
      String displayName,
      String alias,
      @Nullable String description,
      @Nullable String requestNote) {}
}
