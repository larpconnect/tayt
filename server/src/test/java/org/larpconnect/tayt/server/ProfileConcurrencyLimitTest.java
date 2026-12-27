package org.larpconnect.tayt.server;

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
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.auth.UserSessionRecord;
import org.larpconnect.tayt.database.user.OnboardingCompletionRecord;
import org.larpconnect.tayt.database.user.PronounPresetRecord;
import org.larpconnect.tayt.database.user.PronounPresetRepository;
import org.larpconnect.tayt.database.user.UserAccountRepository;
import org.larpconnect.tayt.database.user.UserProfileRecord;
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
      "tayt.auth.public-base-url=http://localhost:8080",
      "tayt.profile.max-concurrency=1",
      "tayt.profile.presets.max-concurrency=1"
    })
final class ProfileConcurrencyLimitTest {
  private static final String SESSION_TOKEN = "profile-concurrency-limit-session";
  private static final String SESSION_COOKIE = "tayt_session=" + SESSION_TOKEN;
  private static final Instant COMPLETE_TIME = Instant.parse("2026-12-26T10:00:00Z");
  private static final Instant UPDATE_TIME = Instant.parse("2026-12-26T12:00:00Z");

  @MockitoBean private AdminAuthRepository adminAuthRepository;
  @MockitoBean private UserAccountRepository userAccountRepository;
  @MockitoBean private PronounPresetRepository pronounPresetRepository;

  private final UuidGenerator uuidGenerator = UuidGenerator.system();
  private final RestTestClient publicClient;
  private final OpenApiContractValidator contractValidator =
      OpenApiContractValidator.fromDefaultClasspath();

  @Autowired
  ProfileConcurrencyLimitTest(@LocalServerPort int serverPort) {
    this.publicClient =
        RestTestClient.bindToServer().baseUrl("http://localhost:" + serverPort).build();
  }

  @BeforeEach
  void resetMocks() {
    reset(adminAuthRepository, userAccountRepository, pronounPresetRepository);
  }

  @Test
  void fetchProfile_whenConcurrencyLimitReached_returnsOpenApiValid503ProblemDetail()
      throws Exception {
    var userId = uuidGenerator.nextUserId();
    var profile = sampleProfile(userId);
    when(userAccountRepository.findProfileById(userId)).thenReturn(Optional.of(profile));

    assertConcurrentOverflowReturns503(
        userId,
        "GET",
        "/api/v1/users/me/profile",
        () -> getAuthenticated("/api/v1/users/me/profile"));
  }

  @Test
  void updateProfile_whenConcurrencyLimitReached_returnsOpenApiValid503ProblemDetail()
      throws Exception {
    var userId = uuidGenerator.nextUserId();
    var profile = sampleProfile(userId);
    when(userAccountRepository.findProfileById(userId)).thenReturn(Optional.of(profile));
    when(userAccountRepository.updateProfile(eq(userId), any(), any()))
        .thenReturn(Optional.of(profile));

    assertConcurrentOverflowReturns503(
        userId,
        "PATCH",
        "/api/v1/users/me/profile",
        () -> patchSameOrigin("/api/v1/users/me/profile", "{\"displayName\":\"Rowan Vale\"}"));
  }

  @Test
  void completeOnboarding_whenConcurrencyLimitReached_returnsOpenApiValid503ProblemDetail()
      throws Exception {
    var userId = uuidGenerator.nextUserId();
    var profile = sampleProfile(userId);
    when(userAccountRepository.findProfileById(userId)).thenReturn(Optional.of(profile));
    when(userAccountRepository.updateProfileForCompletedOnboarding(eq(userId), any(), any()))
        .thenReturn(Optional.of(new OnboardingCompletionRecord(profile, COMPLETE_TIME)));

    assertConcurrentOverflowReturns503(
        userId,
        "POST",
        "/api/v1/users/me:completeOnboarding",
        () ->
            postSameOrigin(
                "/api/v1/users/me:completeOnboarding",
                "{\"profile\":{\"displayName\":\"Rowan Vale\"}}"));
  }

  @Test
  void listPronounPresets_whenConcurrencyLimitReached_returnsOpenApiValid503ProblemDetail()
      throws Exception {
    var userId = uuidGenerator.nextUserId();
    var presetId = uuidGenerator.nextEntityId();
    when(pronounPresetRepository.listAll())
        .thenReturn(ImmutableList.of(new PronounPresetRecord(presetId, "they/them", 1)));

    assertConcurrentOverflowReturns503(
        userId, "GET", "/api/v1/pronounPresets", () -> getAuthenticated("/api/v1/pronounPresets"));
  }

  @Test
  void fetchPronounPreset_whenConcurrencyLimitReached_returnsOpenApiValid503ProblemDetail()
      throws Exception {
    var userId = uuidGenerator.nextUserId();
    var presetId = uuidGenerator.nextEntityId();
    when(pronounPresetRepository.listAll())
        .thenReturn(ImmutableList.of(new PronounPresetRecord(presetId, "they/them", 1)));
    var path = "/api/v1/pronounPresets/" + presetId.value();

    assertConcurrentOverflowReturns503(userId, "GET", path, () -> getAuthenticated(path));
  }

  private void assertConcurrentOverflowReturns503(
      UserId userId,
      String method,
      String openApiPath,
      Supplier<EntityExchangeResult<byte[]>> requestCall)
      throws Exception {
    var entered = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    stubBlockingActiveSession(userId, entered, release);

    try (var executor = Executors.newSingleThreadExecutor()) {
      try {
        final var firstFuture = executor.submit(requestCall::get);
        assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();

        var overflowResult = requestCall.get();
        assertBusy503(method, openApiPath, overflowResult);

        release.countDown();
        var firstResult = firstFuture.get(5, TimeUnit.SECONDS);
        assertThat(firstResult.getStatus().value()).isEqualTo(200);
      } finally {
        release.countDown();
      }
    }
  }

  private void stubBlockingActiveSession(
      UserId userId, CountDownLatch entered, CountDownLatch release) {
    when(adminAuthRepository.findActiveSession(eq(sessionHash()), any()))
        .thenAnswer(ignored -> {
          entered.countDown();
          if (!release.await(5, TimeUnit.SECONDS)) {
            throw new AssertionError("Timed out waiting for release latch");
          }
          return Optional.of(
              new UserSessionRecord(
                  userId, Instant.now().minusSeconds(60), Instant.now().plusSeconds(3600)));
        });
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

  private UserProfileRecord sampleProfile(UserId userId) {
    return new UserProfileRecord(
        userId,
        uuidGenerator.nextPublicUserId(),
        "Rowan Vale",
        Optional.of("they/them"),
        Optional.empty(),
        UPDATE_TIME);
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

  private EntityExchangeResult<byte[]> patchSameOrigin(String uri, String body) {
    return publicClient
        .patch()
        .uri(uri)
        .header(HttpHeaders.COOKIE, SESSION_COOKIE)
        .header(HttpHeaders.ORIGIN, "http://localhost:8080")
        .header("Sec-Fetch-Site", "same-origin")
        .contentType(MediaType.APPLICATION_JSON)
        .body(body)
        .exchange()
        .expectBody()
        .returnResult();
  }

  private EntityExchangeResult<byte[]> postSameOrigin(String uri, String body) {
    return publicClient
        .post()
        .uri(uri)
        .header(HttpHeaders.COOKIE, SESSION_COOKIE)
        .header(HttpHeaders.ORIGIN, "http://localhost:8080")
        .header("Sec-Fetch-Site", "same-origin")
        .contentType(MediaType.APPLICATION_JSON)
        .body(body)
        .exchange()
        .expectBody()
        .returnResult();
  }

  private static byte[] sessionHash() {
    return TokenDigests.sha256(SESSION_TOKEN);
  }

  private static String readUtf8(byte @Nullable [] bytes) {
    return bytes == null ? "" : new String(bytes, StandardCharsets.UTF_8);
  }
}
