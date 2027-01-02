package org.larpconnect.tayt.server;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import com.google.common.collect.ImmutableList;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.auth.UserSessionRecord;
import org.larpconnect.tayt.database.studio.InstanceAdminRepository;
import org.larpconnect.tayt.database.studio.StudioPageResult;
import org.larpconnect.tayt.database.studio.StudioRepository;
import org.larpconnect.tayt.database.studio.StudioRequestAdminPageResult;
import org.larpconnect.tayt.database.studio.StudioRequestOwnPageResult;
import org.larpconnect.tayt.database.studio.StudioRequestRepository;
import org.larpconnect.tayt.database.user.UserAccountRepository;
import org.larpconnect.tayt.database.user.UserAccountSnapshot;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "management.server.port=0",
      "tayt.public-base-url=http://localhost:8080",
      "tayt.studios.registration.mode=ADMIN_APPROVAL",
      "tayt.auth.admin.max-concurrency=5",
      "tayt.studios.max-concurrency=1",
      "tayt.studios.create.max-concurrency=1",
      "tayt.studios.invites.max-concurrency=1",
      "tayt.studios.invites.inspect.max-concurrency=1",
      "tayt.studios.requests.max-concurrency=1"
    })
final class StudioRequestConcurrencyLimitTest {
  private static final String SESSION_TOKEN = "studio-request-concurrency-session";
  private static final String SESSION_COOKIE = "tayt_session=" + SESSION_TOKEN;
  private static final String CREATE_PAYLOAD =
      "{\"displayName\":\"Lantern Guild\",\"alias\":\"lantern-guild\"}";
  private static final OpenApiContractValidator contractValidator =
      OpenApiContractValidator.fromDefaultClasspath();

  @MockitoBean private AdminAuthRepository adminAuthRepository;
  @MockitoBean private UserAccountRepository userAccountRepository;
  @MockitoBean private StudioRepository studioRepository;
  @MockitoBean private StudioRequestRepository studioRequestRepository;
  @MockitoBean private InstanceAdminRepository instanceAdminRepository;

  private final UuidGenerator uuidGenerator = UuidGenerator.system();
  private final RestTestClient publicClient;

  @Autowired
  StudioRequestConcurrencyLimitTest(@LocalServerPort int serverPort) {
    this.publicClient =
        RestTestClient.bindToServer().baseUrl("http://localhost:" + serverPort).build();
  }

  @BeforeEach
  void resetMocks() {
    reset(
        adminAuthRepository,
        userAccountRepository,
        studioRepository,
        studioRequestRepository,
        instanceAdminRepository);
  }

  @Test
  void studioRequestBulkhead_whenSaturated_rejectsMutationsAndAdminQueueWhileMineAndSessionSucceed()
      throws Exception {
    var userId = uuidGenerator.nextUserId();
    var entered = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    stubSession(userId, uuidGenerator.nextPublicUserId());
    when(studioRequestRepository.listAdminRequests(
            eq(userId), eq(Optional.empty()), eq(20), eq(Optional.empty())))
        .thenAnswer(ignored ->
            blockAndReturn(
                entered,
                release,
                new StudioRequestAdminPageResult.Page(ImmutableList.of(), Optional.empty())));
    when(studioRequestRepository.listOwnRequests(
            eq(userId), eq(Optional.empty()), eq(20), eq(Optional.empty())))
        .thenReturn(new StudioRequestOwnPageResult.Page(ImmutableList.of(), Optional.empty()));
    var xsrfToken = fetchXsrfToken();
    var requestId = uuidGenerator.nextStudioRequestId().value();

    try (var executor = Executors.newSingleThreadExecutor()) {
      try {
        final var holder = executor.submit(() -> getAuthenticated("/api/v1/studioRequests"));
        assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();

        assertBusy503("GET", "/api/v1/studioRequests", getAuthenticated("/api/v1/studioRequests"));
        assertBusy503(
            "POST",
            "/api/v1/studioRequests",
            postSameOrigin("/api/v1/studioRequests", CREATE_PAYLOAD, xsrfToken));
        assertBusy503(
            "POST",
            "/api/v1/studioRequests/" + requestId + ":cancel",
            postSameOrigin("/api/v1/studioRequests/" + requestId + ":cancel", "{}", xsrfToken));
        assertBusy503(
            "POST",
            "/api/v1/studioRequests/" + requestId + ":approve",
            postSameOrigin("/api/v1/studioRequests/" + requestId + ":approve", "{}", xsrfToken));
        assertBusy503(
            "POST",
            "/api/v1/studioRequests/" + requestId + ":reject",
            postSameOrigin("/api/v1/studioRequests/" + requestId + ":reject", "{}", xsrfToken));

        var ownResult = getAuthenticated("/api/v1/studioRequests?mine=true");
        assertThat(ownResult.getStatus().value()).isEqualTo(200);
        assertThat(readUtf8(ownResult.getResponseBodyContent()))
            .isEqualTo("{\"studioRequests\":[]}");
        assertSessionAuthenticated();

        release.countDown();
        assertThat(holder.get(5, TimeUnit.SECONDS).getStatus().value()).isEqualTo(200);
      } finally {
        release.countDown();
      }
    }
  }

  @Test
  void studioReadBulkhead_whenListStudiosInFlight_rejectsMineTrueStudioRequestsWith503()
      throws Exception {
    var userId = uuidGenerator.nextUserId();
    var entered = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    stubSession(userId, uuidGenerator.nextPublicUserId());
    when(studioRepository.listStudios(userId, false, 20, null))
        .thenAnswer(ignored ->
            blockAndReturn(
                entered, release, new StudioPageResult.Page(ImmutableList.of(), Optional.empty())));

    try (var executor = Executors.newSingleThreadExecutor()) {
      try {
        final var holder = executor.submit(() -> getAuthenticated("/api/v1/studios"));
        assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();

        assertBusy503(
            "GET", "/api/v1/studioRequests", getAuthenticated("/api/v1/studioRequests?mine=true"));

        release.countDown();
        assertThat(holder.get(5, TimeUnit.SECONDS).getStatus().value()).isEqualTo(200);
      } finally {
        release.countDown();
      }
    }
  }

  private void assertSessionAuthenticated() {
    var sessionResult = getAuthenticated("/api/auth/session");
    assertThat(sessionResult.getStatus().value()).isEqualTo(200);
    assertThat(readUtf8(sessionResult.getResponseBodyContent())).contains("\"authenticated\":true");
  }

  private void stubSession(UserId userId, PublicUserId publicId) {
    when(adminAuthRepository.findActiveSession(eq(TokenDigests.sha256(SESSION_TOKEN)), any()))
        .thenReturn(
            Optional.of(
                new UserSessionRecord(
                    userId,
                    publicId,
                    Instant.now().minusSeconds(60),
                    Instant.now().plusSeconds(3600),
                    ImmutableList.of())));
    when(userAccountRepository.findAccountById(userId))
        .thenReturn(
            Optional.of(
                new UserAccountSnapshot(
                    userId, publicId, "Ops Admin", "ops@skein.dev", true, true, 0, 0)));
  }

  private static <T> T blockAndReturn(CountDownLatch entered, CountDownLatch release, T value)
      throws InterruptedException {
    entered.countDown();
    if (!release.await(5, TimeUnit.SECONDS)) {
      throw new AssertionError("Timed out waiting for release latch");
    }
    return value;
  }

  private void assertBusy503(
      String method, String openApiPath, EntityExchangeResult<byte[]> result) {
    assertThat(result.getStatus().value()).isEqualTo(503);
    assertThat(result.getResponseHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
    var body = readUtf8(result.getResponseBodyContent());
    assertThat(body).contains("Service is temporarily busy; please retry");
    var mediaType = result.getResponseHeaders().getContentType();
    contractValidator.assertValidResponse(
        method,
        openApiPath,
        503,
        mediaType == null ? null : mediaType.toString(),
        body,
        OpenApiContractValidator.headerMap(result.getResponseHeaders().headerSet()));
  }

  private String fetchXsrfToken() {
    var sessionRes =
        publicClient.get().uri("/api/auth/session").exchange().expectBody().returnResult();
    var cookies = requireNonNull(sessionRes.getResponseHeaders().get(HttpHeaders.SET_COOKIE));
    var xsrfCookie =
        cookies.stream()
            .filter(cookie -> cookie.startsWith("XSRF-TOKEN="))
            .findFirst()
            .orElseThrow();
    return xsrfCookie.split(";", 2)[0].substring("XSRF-TOKEN=".length());
  }

  private EntityExchangeResult<byte[]> getAuthenticated(String uri) {
    return publicClient
        .get()
        .uri(uri)
        .header(HttpHeaders.COOKIE, SESSION_COOKIE)
        .exchange()
        .expectBody()
        .returnResult();
  }

  private EntityExchangeResult<byte[]> postSameOrigin(String uri, String body, String xsrfToken) {
    return publicClient
        .post()
        .uri(uri)
        .header(HttpHeaders.COOKIE, SESSION_COOKIE + "; XSRF-TOKEN=" + xsrfToken)
        .header("X-XSRF-TOKEN", xsrfToken)
        .header(HttpHeaders.ORIGIN, "http://localhost:8080")
        .header("Sec-Fetch-Site", "same-origin")
        .contentType(MediaType.APPLICATION_JSON)
        .body(body)
        .exchange()
        .expectBody()
        .returnResult();
  }

  private static String readUtf8(byte @Nullable [] bytes) {
    return bytes == null ? "" : new String(bytes, StandardCharsets.UTF_8);
  }
}
