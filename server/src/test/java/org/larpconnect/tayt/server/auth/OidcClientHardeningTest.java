package org.larpconnect.tayt.server.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.larpconnect.tayt.server.auth.OidcTestServerSupport.createLoopbackRestClient;
import static org.larpconnect.tayt.server.auth.OidcTestServerSupport.generateRsaKey;
import static org.larpconnect.tayt.server.auth.OidcTestServerSupport.sendJson;
import static org.larpconnect.tayt.server.auth.OidcTestServerSupport.signRs256;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.sun.net.httpserver.HttpServer;
import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.server.auth.OidcHttpClientFactory.BoundedClientHttpResponse;
import org.larpconnect.tayt.server.auth.OidcHttpClientFactory.BoundedInputStream;
import org.larpconnect.tayt.server.auth.OidcTestServerSupport.MutableClock;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClientException;

final class OidcClientHardeningTest {
  private static final Instant BASE_TIME = Instant.parse("2026-12-25T12:00:00Z");

  private HttpServer server;
  private URI baseUri;
  private RSAKey signingKey;
  private String jwksJson;
  private String discoveryJson;
  private final AtomicInteger requestCount = new AtomicInteger();
  private final AtomicInteger discoveryCalls = new AtomicInteger();
  private final AtomicInteger jwksCalls = new AtomicInteger();
  private final AtomicInteger discoveryStatus = new AtomicInteger(200);
  private final AtomicInteger tokenStatus = new AtomicInteger(200);
  private final AtomicInteger jwksStatus = new AtomicInteger(200);
  private volatile CountDownLatch discoveryEntered;
  private volatile CountDownLatch discoveryRelease;

  @BeforeEach
  void setUp() throws Exception {
    signingKey = generateRsaKey("hardening-key");
    discoveryEntered = new CountDownLatch(1);
    discoveryRelease = new CountDownLatch(0);
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
    baseUri = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
    jwksJson = new JWKSet(signingKey.toPublicJWK()).toString();
    discoveryJson = validDiscoveryJson(baseUri.toString());

    registerOidcRoutes();
    registerOversizedRoutes();
    server.start();
  }

  private void registerOidcRoutes() {
    server.createContext(
        "/.well-known/openid-configuration",
        exchange -> {
          requestCount.incrementAndGet();
          discoveryCalls.incrementAndGet();
          discoveryEntered.countDown();
          try {
            discoveryRelease.await(5, TimeUnit.SECONDS);
          } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
          }
          sendJson(exchange, discoveryStatus.get(), discoveryJson, "application/json");
        });
    server.createContext(
        "/token",
        exchange -> {
          requestCount.incrementAndGet();
          sendJson(exchange, tokenStatus.get(), "{\"id_token\":\"jwt\"}", "application/json");
        });
    server.createContext(
        "/jwks",
        exchange -> {
          requestCount.incrementAndGet();
          jwksCalls.incrementAndGet();
          sendJson(exchange, jwksStatus.get(), jwksJson, "application/json");
        });
  }

  private void registerOversizedRoutes() {
    server.createContext(
        "/oversized-length",
        exchange -> {
          var bytes = "x".repeat(512).getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().set("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, bytes.length);
          try (var out = exchange.getResponseBody()) {
            out.write(bytes);
          }
        });
    server.createContext(
        "/oversized-chunked",
        exchange -> {
          var bytes = "y".repeat(512).getBytes(StandardCharsets.UTF_8);
          exchange.getResponseHeaders().set("Content-Type", "application/json");
          exchange.sendResponseHeaders(200, 0);
          try (var out = exchange.getResponseBody()) {
            out.write(bytes);
          }
        });
  }

  @AfterEach
  void tearDown() {
    server.stop(0);
  }

  @Test
  void oidcHttpClientFactory_externalAddressFilter_blocksLoopbackWithoutConnecting()
      throws Exception {
    var restClient =
        OidcHttpClientFactory.createRestClient(
            Duration.ofSeconds(2),
            Duration.ofSeconds(2),
            true,
            OidcHttpClientFactory.DEFAULT_MAX_RESPONSE_BYTES);
    var clock = new MutableClock(BASE_TIME);
    var discoveryClient =
        DefaultOidcDiscoveryClient.create(restClient, clock, Duration.ofMinutes(5));
    var tokenClient = GoogleOidcClient.create(settingsFor(baseUri), restClient);
    var verifier =
        DefaultOidcIdTokenVerifier.create(settingsFor(baseUri), restClient, clock, clock);
    var jwt = signTestIdToken("nonce", BASE_TIME.plusSeconds(300));

    assertThat(discoveryClient.discover(baseUri)).isInstanceOf(OidcDiscoveryResult.Failed.class);
    assertThat(
            tokenClient.exchangeAuthorizationCode(
                URI.create(baseUri + "/token"), "code", "verifier", "http://localhost/cb"))
        .isInstanceOf(OidcTokenExchangeResult.Unavailable.class);
    assertThatThrownBy(() -> verifier.decoderFor(URI.create(baseUri + "/jwks")).decode(jwt))
        .isInstanceOf(OidcJwksUnavailableException.class);
    assertThat(requestCount.get()).isZero();
  }

  @Test
  void outboundOidcCallers_http302WithJsonBody_failClosed() throws Exception {
    discoveryStatus.set(302);
    tokenStatus.set(302);
    jwksStatus.set(302);
    var clock = new MutableClock(BASE_TIME);
    var restClient = createLoopbackRestClient(Duration.ofSeconds(2), Duration.ofSeconds(2));
    var discoveryClient =
        DefaultOidcDiscoveryClient.create(restClient, clock, Duration.ofMinutes(5));
    var tokenClient = GoogleOidcClient.create(settingsFor(baseUri), restClient);
    var verifier =
        DefaultOidcIdTokenVerifier.create(settingsFor(baseUri), restClient, clock, clock);
    var jwt = signTestIdToken("nonce-302", BASE_TIME.plusSeconds(300));

    assertThat(discoveryClient.discover(baseUri)).isInstanceOf(OidcDiscoveryResult.Failed.class);
    assertThat(
            tokenClient.exchangeAuthorizationCode(
                URI.create(baseUri + "/token"), "code", "verifier", "http://localhost/cb"))
        .isInstanceOf(OidcTokenExchangeResult.Unavailable.class);
    assertThatThrownBy(() -> verifier.decoderFor(URI.create(baseUri + "/jwks")).decode(jwt))
        .isInstanceOf(OidcJwksUnavailableException.class);
  }

  @Test
  void oidcHttpClientFactory_responseSizeCap_blocksContentLengthAndChunkedOverflow() {
    assertThatThrownBy(() ->
            OidcHttpClientFactory.createRestClient(
                Duration.ofSeconds(1), Duration.ofSeconds(1), false, 0))
        .isInstanceOf(IllegalArgumentException.class);
    var cappedClient =
        OidcHttpClientFactory.createRestClient(
            Duration.ofSeconds(2), Duration.ofSeconds(2), false, 128);

    assertThatThrownBy(() ->
            cappedClient.get().uri(baseUri + "/oversized-length").retrieve().body(String.class))
        .isInstanceOf(ResourceAccessException.class)
        .hasMessageContaining("exceeded maximum allowed size");
    assertThatThrownBy(() ->
            cappedClient.get().uri(baseUri + "/oversized-chunked").retrieve().body(String.class))
        .isInstanceOf(RestClientException.class)
        .hasRootCauseInstanceOf(IOException.class)
        .hasRootCauseMessage("Outbound OIDC response exceeded maximum allowed size");
  }

  @Test
  void boundedInputStream_largeBufferRead_capsDelegateReadLengthAndRejectsOverflow()
      throws Exception {
    var maxRequestedLength = new AtomicInteger();
    var recordingStream =
        new RecordingLengthInputStream(
            "abcdef".getBytes(StandardCharsets.UTF_8), maxRequestedLength);
    try (var bounded = BoundedInputStream.create(recordingStream, 4)) {
      var buffer = new byte[1024];
      assertThatThrownBy(() -> assertThat(bounded.read(buffer, 0, buffer.length)).isGreaterThan(0))
          .isInstanceOf(IOException.class)
          .hasMessageContaining("exceeded maximum allowed size");
      assertThat(maxRequestedLength.get()).isEqualTo(5);
    }
  }

  @Test
  void boundedInputStream_skip_tracksSkippedBytesAndRejectsOverflow() throws Exception {
    try (var bounded =
        BoundedInputStream.create(
            new ByteArrayInputStream("0123456789".getBytes(StandardCharsets.UTF_8)), 6)) {
      assertThat(bounded.skip(0L)).isZero();
      assertThat(bounded.skip(-5L)).isZero();
      assertThat(bounded.skip(4L)).isEqualTo(4L);
      assertThatThrownBy(() -> assertThat(bounded.skip(10L)).isGreaterThan(0L))
          .isInstanceOf(IOException.class)
          .hasMessageContaining("exceeded maximum allowed size");
    }
    try (var exact =
        BoundedInputStream.create(
            new ByteArrayInputStream("1234".getBytes(StandardCharsets.UTF_8)), 4)) {
      assertThat(exact.skip(4L)).isEqualTo(4L);
      assertThat(exact.skip(4L)).isZero();
    }
  }

  @Test
  void boundedClientHttpResponse_repeatedGetBody_reusesSingleBoundedStream() throws Exception {
    var bodyCalls = new AtomicInteger();
    var delegate =
        new StubClientHttpResponse("12345678".getBytes(StandardCharsets.UTF_8), bodyCalls);
    var response = BoundedClientHttpResponse.create(delegate, 5);

    var firstStream = response.getBody();
    var secondStream = response.getBody();
    assertThat(secondStream).isSameAs(firstStream);
    assertThat(bodyCalls.get()).isEqualTo(1);
    assertThat(firstStream.read(new byte[3])).isEqualTo(3);
    assertThatThrownBy(() -> assertThat(secondStream.read(new byte[4])).isGreaterThan(0))
        .isInstanceOf(IOException.class)
        .hasMessageContaining("exceeded maximum allowed size");
  }

  @Test
  void discoveryClient_concurrentRequests_coalesceToSingleUpstreamFetch() throws Exception {
    discoveryEntered = new CountDownLatch(1);
    discoveryRelease = new CountDownLatch(1);
    var bothLookupsArrived = new CountDownLatch(2);
    var clock = new MutableClock(BASE_TIME);
    var restClient = createLoopbackRestClient(Duration.ofSeconds(2), Duration.ofSeconds(2));
    var client =
        DefaultOidcDiscoveryClient.create(
            restClient, clock, Duration.ofMinutes(5), bothLookupsArrived::countDown);

    try (var executor = Executors.newFixedThreadPool(2)) {
      final Future<OidcDiscoveryResult> first = executor.submit(() -> client.discover(baseUri));
      assertThat(discoveryEntered.await(5, TimeUnit.SECONDS)).isTrue();
      final Future<OidcDiscoveryResult> second = executor.submit(() -> client.discover(baseUri));
      assertThat(bothLookupsArrived.await(5, TimeUnit.SECONDS)).isTrue();
      discoveryRelease.countDown();

      assertThat(first.get(5, TimeUnit.SECONDS)).isInstanceOf(OidcDiscoveryResult.Found.class);
      assertThat(second.get(5, TimeUnit.SECONDS)).isInstanceOf(OidcDiscoveryResult.Found.class);
    }
    assertThat(discoveryCalls.get()).isEqualTo(1);
  }

  @Test
  void discoveryClient_userInfoOrFragmentInEndpoints_rejectsDocument() {
    var badUserInfo =
        new DefaultOidcDiscoveryClient.OidcDiscoveryDocument(
            baseUri.toString(),
            "http://user:pass@127.0.0.1/auth",
            baseUri + "/token",
            baseUri + "/jwks");
    var badFragment =
        new DefaultOidcDiscoveryClient.OidcDiscoveryDocument(
            baseUri.toString(), baseUri + "/auth#frag", baseUri + "/token", baseUri + "/jwks");

    assertThat(DefaultOidcDiscoveryClient.validateDocument(baseUri, badUserInfo))
        .isInstanceOf(OidcDiscoveryResult.Failed.class);
    assertThat(DefaultOidcDiscoveryClient.validateDocument(baseUri, badFragment))
        .isInstanceOf(OidcDiscoveryResult.Failed.class);
  }

  @Test
  void idTokenVerifier_afterTtlOrInvalidJwksUri_evictsCacheAndRejects() throws Exception {
    var clock = new MutableClock(BASE_TIME);
    var restClient = createLoopbackRestClient(Duration.ofSeconds(2), Duration.ofSeconds(2));
    var httpVerifier =
        DefaultOidcIdTokenVerifier.create(settingsFor(baseUri), restClient, clock, clock);
    var jwt = signTestIdToken("nonce-1", BASE_TIME.plusSeconds(7200));
    var jwksUri = URI.create(baseUri + "/jwks");

    assertThat(
            OidcClaimsValidator.extractVerifiedIdentity(
                httpVerifier.decoderFor(jwksUri).decode(jwt)))
        .isInstanceOf(IdTokenVerificationResult.Verified.class);
    assertThat(
            OidcClaimsValidator.extractVerifiedIdentity(
                httpVerifier.decoderFor(jwksUri).decode(jwt)))
        .isInstanceOf(IdTokenVerificationResult.Verified.class);
    assertThat(jwksCalls.get()).isEqualTo(1);

    clock.advance(DefaultOidcIdTokenVerifier.DECODER_CACHE_TTL.plusSeconds(1));
    assertThat(
            OidcClaimsValidator.extractVerifiedIdentity(
                httpVerifier.decoderFor(jwksUri).decode(jwt)))
        .isInstanceOf(IdTokenVerificationResult.Verified.class);
    assertThat(jwksCalls.get()).isEqualTo(2);

    var httpsVerifier =
        DefaultOidcIdTokenVerifier.create(
            settingsFor(URI.create("https://accounts.google.com")), restClient, clock, clock);
    assertThatThrownBy(() -> httpsVerifier.decoderFor(jwksUri).decode(jwt))
        .isInstanceOf(JwtException.class);
    assertThatThrownBy(() ->
            httpsVerifier
                .decoderFor(URI.create("https://user@accounts.google.com/jwks"))
                .decode(jwt))
        .isInstanceOf(JwtException.class);
    assertThatThrownBy(() ->
            httpsVerifier
                .decoderFor(URI.create("https://accounts.google.com/jwks#frag"))
                .decode(jwt))
        .isInstanceOf(JwtException.class);
  }

  private String signTestIdToken(String nonce, Instant expiresAt) throws Exception {
    return signRs256(
        signingKey,
        new JWTClaimsSet.Builder()
            .issuer(baseUri.toString())
            .audience("client-id")
            .subject("sub-1")
            .expirationTime(Date.from(expiresAt))
            .claim("nonce", nonce)
            .claim("email", "ada@example.com")
            .claim("email_verified", true)
            .build());
  }

  private static GoogleOidcSettings settingsFor(URI issuer) {
    return new GoogleOidcSettings(
        "client-id",
        "client-secret",
        issuer,
        Duration.ofMinutes(5),
        Duration.ofSeconds(2),
        Duration.ofSeconds(2));
  }

  private static String validDiscoveryJson(String issuer) {
    return "{\"issuer\":\""
        + issuer
        + "\",\"authorization_endpoint\":\""
        + issuer
        + "/authorize\",\"token_endpoint\":\""
        + issuer
        + "/token\",\"jwks_uri\":\""
        + issuer
        + "/jwks\"}";
  }

  private static final class RecordingLengthInputStream extends FilterInputStream {
    private final AtomicInteger maxRequestedLength;

    private RecordingLengthInputStream(byte[] payload, AtomicInteger maxRequestedLength) {
      super(new ByteArrayInputStream(payload));
      this.maxRequestedLength = maxRequestedLength;
    }

    @Override
    public int read(byte[] buffer, int offset, int length) throws IOException {
      maxRequestedLength.accumulateAndGet(length, Math::max);
      return super.read(buffer, offset, length);
    }
  }

  private static final class StubClientHttpResponse implements ClientHttpResponse {
    private final byte[] payload;
    private final AtomicInteger bodyCalls;

    private StubClientHttpResponse(byte[] payload, AtomicInteger bodyCalls) {
      this.payload = payload;
      this.bodyCalls = bodyCalls;
    }

    @Override
    public HttpStatusCode getStatusCode() {
      return HttpStatus.OK;
    }

    @Override
    public String getStatusText() {
      return "OK";
    }

    @Override
    public void close() {}

    @Override
    public InputStream getBody() {
      bodyCalls.incrementAndGet();
      return new ByteArrayInputStream(payload);
    }

    @Override
    public HttpHeaders getHeaders() {
      return HttpHeaders.EMPTY;
    }
  }
}
