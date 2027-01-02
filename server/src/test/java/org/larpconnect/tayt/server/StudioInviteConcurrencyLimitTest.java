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
import org.larpconnect.tayt.database.studio.InspectStudioInviteOutcome;
import org.larpconnect.tayt.database.studio.InstanceAdminRepository;
import org.larpconnect.tayt.database.studio.StudioInvitePageResult;
import org.larpconnect.tayt.database.studio.StudioInviteRepository;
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
      "tayt.auth.admin.max-concurrency=5",
      "tayt.studios.create.max-concurrency=1",
      "tayt.studios.invites.max-concurrency=1",
      "tayt.studios.invites.inspect.max-concurrency=1",
      "tayt.studios.requests.max-concurrency=1"
    })
final class StudioInviteConcurrencyLimitTest {
  private static final String SESSION_TOKEN = "studio-invite-concurrency-session";
  private static final String SESSION_COOKIE = "tayt_session=" + SESSION_TOKEN;
  private static final String VALID_RAW_TOKEN = "MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY";
  private static final String VALID_TOKEN_HASH = TokenDigests.sha256Base64Url(VALID_RAW_TOKEN);
  private static final String INSPECT_PAYLOAD = "{\"inviteToken\":\"" + VALID_RAW_TOKEN + "\"}";
  private static final OpenApiContractValidator contractValidator =
      OpenApiContractValidator.fromDefaultClasspath();

  @MockitoBean private AdminAuthRepository adminAuthRepository;
  @MockitoBean private UserAccountRepository userAccountRepository;
  @MockitoBean private StudioInviteRepository studioInviteRepository;
  @MockitoBean private InstanceAdminRepository instanceAdminRepository;

  private final UuidGenerator uuidGenerator = UuidGenerator.system();
  private final RestTestClient publicClient;

  @Autowired
  StudioInviteConcurrencyLimitTest(@LocalServerPort int serverPort) {
    this.publicClient =
        RestTestClient.bindToServer().baseUrl("http://localhost:" + serverPort).build();
  }

  @BeforeEach
  void resetMocks() {
    reset(
        adminAuthRepository,
        userAccountRepository,
        studioInviteRepository,
        instanceAdminRepository);
  }

  @Test
  void studioInviteBulkhead_whenAdminSaturated_rejectsAdminEndpointsWhileInspectAndSessionSucceed()
      throws Exception {
    var userId = uuidGenerator.nextUserId();
    var entered = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    stubAdminSession(userId, uuidGenerator.nextPublicUserId());
    when(studioInviteRepository.listInvites(eq(userId), eq(20), eq(Optional.empty()), any()))
        .thenAnswer(ignored ->
            blockAndReturn(
                entered,
                release,
                new StudioInvitePageResult.Page(ImmutableList.of(), Optional.empty())));
    when(studioInviteRepository.inspectInvite(eq(userId), eq(VALID_TOKEN_HASH), any()))
        .thenReturn(new InspectStudioInviteOutcome.InvalidToken());
    var xsrfToken = fetchXsrfToken();
    var revokePath =
        "/api/v1/studioInvites/" + uuidGenerator.nextStudioInviteId().value() + ":revoke";

    try (var executor = Executors.newSingleThreadExecutor()) {
      try {
        final var holder = executor.submit(() -> getAuthenticated("/api/v1/studioInvites"));
        assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();

        assertBusy503("GET", "/api/v1/studioInvites", getAuthenticated("/api/v1/studioInvites"));
        assertBusy503(
            "POST",
            "/api/v1/studioInvites",
            postSameOrigin("/api/v1/studioInvites", "{}", xsrfToken));
        assertBusy503("POST", revokePath, postSameOrigin(revokePath, "{}", xsrfToken));

        var inspectResult =
            postSameOrigin("/api/v1/studioInvites:inspect", INSPECT_PAYLOAD, xsrfToken);
        assertThat(inspectResult.getStatus().value()).isEqualTo(200);
        assertThat(readUtf8(inspectResult.getResponseBodyContent()))
            .isEqualTo("{\"status\":\"INVALID_TOKEN\"}");
        assertSessionAuthenticated();

        release.countDown();
        assertThat(holder.get(5, TimeUnit.SECONDS).getStatus().value()).isEqualTo(200);
      } finally {
        release.countDown();
      }
    }
  }

  @Test
  void studioInviteInspectBulkhead_whenInspectSaturated_rejectsInspectWhileAdminAndSessionSucceed()
      throws Exception {
    var userId = uuidGenerator.nextUserId();
    var entered = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    stubAdminSession(userId, uuidGenerator.nextPublicUserId());
    when(studioInviteRepository.inspectInvite(eq(userId), eq(VALID_TOKEN_HASH), any()))
        .thenAnswer(ignored ->
            blockAndReturn(entered, release, new InspectStudioInviteOutcome.InvalidToken()));
    when(studioInviteRepository.listInvites(eq(userId), eq(20), eq(Optional.empty()), any()))
        .thenReturn(new StudioInvitePageResult.Page(ImmutableList.of(), Optional.empty()));
    var xsrfToken = fetchXsrfToken();

    try (var executor = Executors.newSingleThreadExecutor()) {
      try {
        final var holder =
            executor.submit(
                () -> postSameOrigin("/api/v1/studioInvites:inspect", INSPECT_PAYLOAD, xsrfToken));
        assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();

        assertBusy503(
            "POST",
            "/api/v1/studioInvites:inspect",
            postSameOrigin("/api/v1/studioInvites:inspect", INSPECT_PAYLOAD, xsrfToken));
        assertThat(getAuthenticated("/api/v1/studioInvites").getStatus().value()).isEqualTo(200);
        assertSessionAuthenticated();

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

  private void stubAdminSession(UserId userId, PublicUserId publicId) {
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
