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
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.auth.UserSessionRecord;
import org.larpconnect.tayt.database.studio.CreateStudioOutcome;
import org.larpconnect.tayt.database.studio.StudioPageResult;
import org.larpconnect.tayt.database.studio.StudioRecord;
import org.larpconnect.tayt.database.studio.StudioRepository;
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
      "tayt.studios.max-concurrency=1",
      "tayt.studios.create.max-concurrency=1",
      "tayt.studios.registration.mode=SELF_SERVE"
    })
final class StudioConcurrencyLimitTest {
  private static final String SESSION_TOKEN = "studio-concurrency-limit-session";
  private static final String SESSION_COOKIE = "tayt_session=" + SESSION_TOKEN;
  private static final Instant CREATED_AT = Instant.parse("2026-12-29T01:00:00Z");
  private static final OpenApiContractValidator contractValidator =
      OpenApiContractValidator.fromDefaultClasspath();

  @MockitoBean private AdminAuthRepository adminAuthRepository;
  @MockitoBean private UserAccountRepository userAccountRepository;
  @MockitoBean private StudioRepository studioRepository;

  private final UuidGenerator uuidGenerator = UuidGenerator.system();
  private final RestTestClient publicClient;

  @Autowired
  StudioConcurrencyLimitTest(@LocalServerPort int serverPort) {
    this.publicClient =
        RestTestClient.bindToServer().baseUrl("http://localhost:" + serverPort).build();
  }

  @BeforeEach
  void resetMocks() {
    reset(adminAuthRepository, userAccountRepository, studioRepository);
  }

  @Test
  void listStudios_whenStudioReadConcurrencyLimitReached_returnsOpenApiValid503() throws Exception {
    var userId = uuidGenerator.nextUserId();
    var studio = sampleStudio();
    var entered = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    stubActiveSession(userId, uuidGenerator.nextPublicUserId());
    when(studioRepository.listStudios(userId, false, 20, null))
        .thenAnswer(ignored ->
            blockAndReturn(
                entered,
                release,
                new StudioPageResult.Page(ImmutableList.of(studio), Optional.empty())));

    assertConcurrentOverflowReturns503(
        entered,
        release,
        200,
        "GET",
        "/api/v1/studios",
        () -> getAuthenticated("/api/v1/studios"),
        () -> getAuthenticated("/api/v1/studios"));
  }

  @Test
  void fetchStudio_whenStudioReadConcurrencyLimitReached_returnsOpenApiValid503() throws Exception {
    var userId = uuidGenerator.nextUserId();
    var studio = sampleStudio();
    var entered = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    stubActiveSession(userId, uuidGenerator.nextPublicUserId());
    when(studioRepository.findStudioByAlias(userId, studio.alias()))
        .thenAnswer(ignored -> blockAndReturn(entered, release, Optional.of(studio)));
    var path = "/api/v1/studios/" + studio.alias().value();

    assertConcurrentOverflowReturns503(
        entered,
        release,
        200,
        "GET",
        path,
        () -> getAuthenticated(path),
        () -> getAuthenticated(path));
  }

  @Test
  void studioReadBulkhead_whenListStudiosInFlight_rejectsConcurrentFetchStudioWith503()
      throws Exception {
    var userId = uuidGenerator.nextUserId();
    var studio = sampleStudio();
    var entered = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    stubActiveSession(userId, uuidGenerator.nextPublicUserId());
    when(studioRepository.listStudios(userId, false, 20, null))
        .thenAnswer(ignored ->
            blockAndReturn(
                entered,
                release,
                new StudioPageResult.Page(ImmutableList.of(studio), Optional.empty())));
    var fetchPath = "/api/v1/studios/" + studio.alias().value();

    assertConcurrentOverflowReturns503(
        entered,
        release,
        200,
        "GET",
        fetchPath,
        () -> getAuthenticated("/api/v1/studios"),
        () -> getAuthenticated(fetchPath));
  }

  @Test
  void studioCreateBulkhead_whenCreateSaturated_rejectsSecondCreateWhileSessionLookupSucceeds()
      throws Exception {
    var userId = uuidGenerator.nextUserId();
    var publicId = uuidGenerator.nextPublicUserId();
    var studio = sampleStudio();
    var entered = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    stubActiveSession(userId, publicId);
    when(userAccountRepository.findAccountById(userId))
        .thenReturn(
            Optional.of(
                new UserAccountSnapshot(
                    userId, publicId, "Ada Lovelace", "ada@skein.dev", true, false, 0, 0)));
    when(studioRepository.createStudio(any()))
        .thenAnswer(ignored ->
            blockAndReturn(
                entered, release, new CreateStudioOutcome.Created(studio, Optional.empty())));
    var xsrfToken = fetchXsrfToken();
    Supplier<EntityExchangeResult<byte[]>> createCall =
        () ->
            postSameOrigin(
                "/api/v1/studios",
                "{\"displayName\":\"Emerald Troupe\",\"alias\":\"emerald-troupe\"}",
                xsrfToken);

    try (var executor = Executors.newSingleThreadExecutor()) {
      try {
        final var firstFuture = executor.submit(createCall::get);
        assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();

        assertBusy503("POST", "/api/v1/studios", createCall.get());

        var sessionResult = getAuthenticated("/api/auth/session");
        assertThat(sessionResult.getStatus().value()).isEqualTo(200);
        assertThat(readUtf8(sessionResult.getResponseBodyContent()))
            .contains("\"authenticated\":true");

        release.countDown();
        assertThat(firstFuture.get(5, TimeUnit.SECONDS).getStatus().value()).isEqualTo(201);
      } finally {
        release.countDown();
      }
    }
  }

  private void assertConcurrentOverflowReturns503(
      CountDownLatch entered,
      CountDownLatch release,
      int expectedFirstStatus,
      String method,
      String openApiPath,
      Supplier<EntityExchangeResult<byte[]>> firstCall,
      Supplier<EntityExchangeResult<byte[]>> overflowCall)
      throws Exception {
    try (var executor = Executors.newSingleThreadExecutor()) {
      try {
        final var firstFuture = executor.submit(firstCall::get);
        assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();

        var overflowResult = overflowCall.get();
        assertBusy503(method, openApiPath, overflowResult);

        release.countDown();
        var firstResult = firstFuture.get(5, TimeUnit.SECONDS);
        assertThat(firstResult.getStatus().value()).isEqualTo(expectedFirstStatus);
      } finally {
        release.countDown();
      }
    }
  }

  private void stubActiveSession(UserId userId, PublicUserId publicId) {
    when(adminAuthRepository.findActiveSession(eq(TokenDigests.sha256(SESSION_TOKEN)), any()))
        .thenReturn(
            Optional.of(
                new UserSessionRecord(
                    userId,
                    publicId,
                    Instant.now().minusSeconds(60),
                    Instant.now().plusSeconds(3600),
                    ImmutableList.of())));
  }

  private StudioRecord sampleStudio() {
    return new StudioRecord(
        uuidGenerator.nextStudioId(),
        uuidGenerator.nextPublicStudioId(),
        StudioAlias.parse("emerald-troupe"),
        "Emerald Troupe",
        Optional.empty(),
        true,
        CREATED_AT,
        CREATED_AT);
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
