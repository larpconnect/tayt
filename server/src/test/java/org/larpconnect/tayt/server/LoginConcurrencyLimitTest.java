package org.larpconnect.tayt.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.auth.OauthProviderRecord;
import org.larpconnect.tayt.database.auth.OauthProviderResolution;
import org.larpconnect.tayt.server.auth.OidcDiscoveryClient;
import org.larpconnect.tayt.server.auth.OidcDiscoveryResult;
import org.larpconnect.tayt.server.auth.OidcProviderMetadata;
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
      "tayt.auth.google.client-id=limit-client",
      "tayt.auth.google.client-secret=limit-secret",
      "tayt.auth.google.issuer-uri=https://accounts.google.com",
      "tayt.auth.public-base-url=http://localhost:8080",
      "tayt.auth.login.max-concurrency=1"
    })
final class LoginConcurrencyLimitTest {
  @MockitoBean private AdminAuthRepository adminAuthRepository;
  @MockitoBean private OidcDiscoveryClient oidcDiscoveryClient;

  private final RestTestClient publicClient;
  private final OpenApiContractValidator contractValidator =
      OpenApiContractValidator.fromDefaultClasspath();

  @Autowired
  LoginConcurrencyLimitTest(@LocalServerPort int serverPort) {
    this.publicClient =
        RestTestClient.bindToServer().baseUrl("http://localhost:" + serverPort).build();
  }

  @Test
  void loginGoogle_whenConcurrencyLimitReached_returnsOpenApiValid503ProblemDetail()
      throws Exception {
    var providerId = UuidGenerator.system().nextEntityId();
    var issuer = "https://accounts.google.com";
    when(adminAuthRepository.resolveEnabledProviderForIssuer("google", issuer))
        .thenReturn(
            new OauthProviderResolution.Resolved(
                new OauthProviderRecord(providerId, "google", issuer, "Google", true)));
    var entered = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    when(oidcDiscoveryClient.discover(any()))
        .thenAnswer(ignored -> {
          entered.countDown();
          if (!release.await(5, TimeUnit.SECONDS)) {
            throw new AssertionError("Timed out waiting for release latch");
          }
          return new OidcDiscoveryResult.Found(
              new OidcProviderMetadata(
                  issuer,
                  URI.create(issuer + "/authorize"),
                  URI.create(issuer + "/token"),
                  URI.create(issuer + "/jwks")));
        });

    try (var executor = Executors.newSingleThreadExecutor()) {
      final var firstFuture =
          executor.submit(() ->
              publicClient
                  .get()
                  .uri("/api/auth/login/google")
                  .exchange()
                  .expectBody()
                  .returnResult());
      assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();

      var secondResult =
          publicClient.get().uri("/api/auth/login/google").exchange().expectBody().returnResult();
      assertBusyLogin503(secondResult);

      release.countDown();
      var firstResult = firstFuture.get(5, TimeUnit.SECONDS);
      assertThat(firstResult.getStatus().value()).isEqualTo(302);
    }
  }

  private void assertBusyLogin503(EntityExchangeResult<byte[]> result) {
    assertThat(result.getStatus().value()).isEqualTo(503);
    assertThat(result.getResponseHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
    var bodyBytes = result.getResponseBodyContent();
    var body = bodyBytes == null ? "" : new String(bodyBytes, StandardCharsets.UTF_8);
    assertThat(body).contains("Service is temporarily busy; please retry");
    var mediaType = result.getResponseHeaders().getContentType();
    contractValidator.assertValidResponse(
        "GET",
        "/api/auth/login/google",
        503,
        mediaType == null ? null : mediaType.toString(),
        body,
        OpenApiContractValidator.headerMap(result.getResponseHeaders().headerSet()));
  }
}
