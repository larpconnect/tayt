package org.larpconnect.tayt.server;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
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
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.auth.UserSessionRecord;
import org.larpconnect.tayt.database.user.UserAccountRepository;
import org.larpconnect.tayt.database.user.UserAccountSnapshot;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "management.server.port=0",
      "tayt.auth.google.client-id=bulkhead-client",
      "tayt.auth.google.client-secret=bulkhead-secret",
      "tayt.auth.google.issuer-uri=https://accounts.google.com",
      "tayt.public-base-url=http://localhost:8080",
      "tayt.auth.admin.max-concurrency=5",
      "tayt.studios.create.max-concurrency=1",
      "tayt.studios.invites.max-concurrency=1",
      "tayt.studios.invites.inspect.max-concurrency=1",
      "tayt.studios.requests.max-concurrency=1"
    })
final class AdminAuthBulkheadConcurrencyLimitTest {
  private static final String SESSION_COOKIE = "tayt_session=bulkhead-session";
  private static final String STATE_COOKIE = "tayt_oauth_state=bulkhead-binding";
  private static final OpenApiContractValidator contractValidator =
      OpenApiContractValidator.fromDefaultClasspath();

  @MockitoBean private AdminAuthRepository adminAuthRepository;
  @MockitoBean private UserAccountRepository userAccountRepository;

  private final UuidGenerator uuidGenerator = UuidGenerator.system();
  private final RestTestClient publicClient;

  @Autowired
  AdminAuthBulkheadConcurrencyLimitTest(@LocalServerPort int serverPort) {
    this.publicClient =
        RestTestClient.bindToServer().baseUrl("http://localhost:" + serverPort).build();
  }

  @BeforeEach
  void resetMocks() {
    reset(adminAuthRepository, userAccountRepository);
  }

  @Test
  void sharedAdminAuthBulkhead_whenAllPermitsHeld_rejectsSessionLogoutAndCallbackWith503()
      throws Exception {
    var xsrfToken = fetchXsrfToken();
    var entered = new CountDownLatch(5);
    var release = new CountDownLatch(1);
    var userId = uuidGenerator.nextUserId();
    var publicId = uuidGenerator.nextPublicUserId();
    when(userAccountRepository.findAccountById(userId))
        .thenReturn(
            Optional.of(
                new UserAccountSnapshot(
                    userId, publicId, "Ada Lovelace", "ada@skein.dev", false, false, 0, 0)));
    when(adminAuthRepository.findActiveSession(any(), any()))
        .thenAnswer(ignored -> {
          entered.countDown();
          if (!release.await(5, TimeUnit.SECONDS)) {
            throw new AssertionError("Timed out waiting for release latch");
          }
          return Optional.of(
              new UserSessionRecord(
                  userId,
                  publicId,
                  Instant.now().minusSeconds(60),
                  Instant.now().plusSeconds(3600),
                  ImmutableList.of()));
        });

    try (var executor = Executors.newFixedThreadPool(5)) {
      try {
        final var holder1 = executor.submit(() -> getSession().getStatus().value());
        final var holder2 = executor.submit(() -> getSession().getStatus().value());
        final var holder3 = executor.submit(() -> getSession().getStatus().value());
        final var holder4 = executor.submit(() -> getSession().getStatus().value());
        final var holder5 = executor.submit(() -> getSession().getStatus().value());
        assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();

        assertBusy503("GET", "/api/auth/session", this::getSession);
        assertBusy503("POST", "/api/auth/logout", () -> postLogout(xsrfToken));
        assertBusy503("GET", "/api/auth/callback/google", this::getCallback);

        release.countDown();
        assertThat(holder1.get(5, TimeUnit.SECONDS)).isEqualTo(200);
        assertThat(holder2.get(5, TimeUnit.SECONDS)).isEqualTo(200);
        assertThat(holder3.get(5, TimeUnit.SECONDS)).isEqualTo(200);
        assertThat(holder4.get(5, TimeUnit.SECONDS)).isEqualTo(200);
        assertThat(holder5.get(5, TimeUnit.SECONDS)).isEqualTo(200);
      } finally {
        release.countDown();
      }
    }
  }

  private void assertBusy503(
      String method, String openApiPath, Supplier<EntityExchangeResult<byte[]>> call) {
    var result = call.get();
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
    var res = publicClient.get().uri("/api/auth/session").exchange().expectBody().returnResult();
    var cookies = requireNonNull(res.getResponseHeaders().get(HttpHeaders.SET_COOKIE));
    var xsrfCookie =
        cookies.stream()
            .filter(cookie -> cookie.startsWith("XSRF-TOKEN="))
            .findFirst()
            .orElseThrow();
    return xsrfCookie.split(";", 2)[0].substring("XSRF-TOKEN=".length());
  }

  private EntityExchangeResult<byte[]> getSession() {
    return publicClient
        .get()
        .uri("/api/auth/session")
        .header(HttpHeaders.COOKIE, SESSION_COOKIE)
        .exchange()
        .expectBody()
        .returnResult();
  }

  private EntityExchangeResult<byte[]> postLogout(String xsrfToken) {
    return publicClient
        .post()
        .uri("/api/auth/logout")
        .header(HttpHeaders.COOKIE, SESSION_COOKIE + "; XSRF-TOKEN=" + xsrfToken)
        .header("X-XSRF-TOKEN", xsrfToken)
        .header(HttpHeaders.ORIGIN, "http://localhost:8080")
        .exchange()
        .expectBody()
        .returnResult();
  }

  private EntityExchangeResult<byte[]> getCallback() {
    return publicClient
        .get()
        .uri("/api/auth/callback/google?code=c&state=s")
        .header(HttpHeaders.COOKIE, STATE_COOKIE)
        .exchange()
        .expectBody()
        .returnResult();
  }

  private static String readUtf8(byte @Nullable [] bytes) {
    return bytes == null ? "" : new String(bytes, StandardCharsets.UTF_8);
  }
}
