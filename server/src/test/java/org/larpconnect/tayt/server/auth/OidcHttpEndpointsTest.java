package org.larpconnect.tayt.server.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.larpconnect.tayt.server.auth.OidcTestServerSupport.createLoopbackRestClient;
import static org.larpconnect.tayt.server.auth.OidcTestServerSupport.generateRsaKey;
import static org.larpconnect.tayt.server.auth.OidcTestServerSupport.parseForm;
import static org.larpconnect.tayt.server.auth.OidcTestServerSupport.sendJson;
import static org.larpconnect.tayt.server.auth.OidcTestServerSupport.signHs256;
import static org.larpconnect.tayt.server.auth.OidcTestServerSupport.signRs256;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.server.auth.OidcTestServerSupport.MutableClock;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtException;

final class OidcHttpEndpointsTest {
  private static final Instant BASE_TIME = Instant.parse("2026-12-25T12:00:00Z");

  private HttpServer server;
  private URI baseUri;
  private RSAKey signingKey;
  private RSAKey alternateKey;

  private final AtomicInteger discoveryCalls = new AtomicInteger();
  private final AtomicInteger jwksCalls = new AtomicInteger();
  private final AtomicReference<String> discoveryBody = new AtomicReference<>("");
  private final AtomicReference<Integer> discoveryStatus = new AtomicReference<>(200);
  private final AtomicReference<String> tokenBody = new AtomicReference<>("");
  private final AtomicReference<Integer> tokenStatus = new AtomicReference<>(200);
  private final AtomicReference<Map<String, String>> capturedTokenForm =
      new AtomicReference<>(Map.of());
  private final AtomicReference<String> jwksBody = new AtomicReference<>("");
  private final AtomicReference<Integer> jwksStatus = new AtomicReference<>(200);
  private final AtomicReference<String> jwksContentType =
      new AtomicReference<>(MediaType.APPLICATION_JSON_VALUE);

  @BeforeEach
  void setUp() throws Exception {
    signingKey = generateRsaKey("key-1");
    alternateKey = generateRsaKey("key-2");
    server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
    baseUri = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
    discoveryBody.set(validDiscoveryJson(baseUri.toString()));
    jwksBody.set(new JWKSet(signingKey.toPublicJWK()).toString());

    server.createContext(
        "/.well-known/openid-configuration",
        exchange -> {
          discoveryCalls.incrementAndGet();
          sendJson(exchange, discoveryStatus.get(), discoveryBody.get(), "application/json");
        });
    server.createContext(
        "/token",
        exchange -> {
          var rawBody =
              new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
          capturedTokenForm.set(parseForm(rawBody));
          sendJson(exchange, tokenStatus.get(), tokenBody.get(), "application/json");
        });
    server.createContext(
        "/jwks",
        exchange -> {
          jwksCalls.incrementAndGet();
          sendJson(exchange, jwksStatus.get(), jwksBody.get(), jwksContentType.get());
        });
    server.start();
  }

  @AfterEach
  void tearDown() {
    server.stop(0);
  }

  @Test
  void discoveryClient_repeatedAndExpiredRequests_cachesWithinTtlAndRefreshesAfterExpiry() {
    var clock = new MutableClock(BASE_TIME);
    var restClient = OidcHttpClientFactory.createRestClient(settingsFor(baseUri));
    var client =
        DefaultOidcDiscoveryClient.create(restClient, clock, OidcDiscoveryClient.DEFAULT_CACHE_TTL);
    assertThat(discoveryCalls.get()).isZero();

    var first = client.discover(baseUri);
    var second = client.discover(baseUri);
    clock.advance(OidcDiscoveryClient.DEFAULT_CACHE_TTL.plusSeconds(1));
    var third = client.discover(baseUri);

    assertThat(first).isInstanceOf(OidcDiscoveryResult.Found.class);
    assertThat(second).isEqualTo(first);
    assertThat(third).isEqualTo(first);
    assertThat(discoveryCalls.get()).isEqualTo(2);
    var metadata = ((OidcDiscoveryResult.Found) first).metadata();
    assertThat(metadata.issuer()).isEqualTo(baseUri.toString());
    assertThat(metadata.authorizationEndpoint()).isEqualTo(URI.create(baseUri + "/authorize"));
    assertThat(metadata.tokenEndpoint()).isEqualTo(URI.create(baseUri + "/token"));
    assertThat(metadata.jwksUri()).isEqualTo(URI.create(baseUri + "/jwks"));
  }

  @Test
  void discoveryClient_invalidIssuerEndpointsOrHttpError_failsWithoutCaching() {
    var client = OidcDiscoveryClient.create(settingsFor(baseUri));

    discoveryBody.set(validDiscoveryJson("https://wrong.issuer.example"));
    assertThat(client.discover(baseUri)).isInstanceOf(OidcDiscoveryResult.Failed.class);

    discoveryBody.set("{\"issuer\":\"" + baseUri + "\",\"authorization_endpoint\":\"/relative\"}");
    assertThat(client.discover(baseUri)).isInstanceOf(OidcDiscoveryResult.Failed.class);

    discoveryBody.set("");
    assertThat(client.discover(baseUri)).isInstanceOf(OidcDiscoveryResult.Failed.class);

    discoveryStatus.set(503);
    discoveryBody.set("{\"error\":\"down\"}");
    assertThat(client.discover(baseUri)).isInstanceOf(OidcDiscoveryResult.Failed.class);

    assertThat(client.discover(URI.create("http://127.0.0.1:1")))
        .isInstanceOf(OidcDiscoveryResult.Failed.class);

    discoveryStatus.set(200);
    discoveryBody.set(validDiscoveryJson(baseUri.toString()));
    assertThat(client.discover(baseUri)).isInstanceOf(OidcDiscoveryResult.Found.class);
    assertThat(discoveryCalls.get()).isEqualTo(5);
  }

  @Test
  void discoveryClient_nonPositiveCacheTtl_throwsIllegalArgumentException() {
    var restClient = createLoopbackRestClient(Duration.ofSeconds(1), Duration.ofSeconds(1));
    var ticker = OidcCacheTickers.systemTicker();
    assertThatThrownBy(() -> DefaultOidcDiscoveryClient.create(restClient, ticker, Duration.ZERO))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> DefaultOidcDiscoveryClient.create(restClient, ticker, Duration.ofSeconds(-5)))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void googleOidcClient_validCodeWithPkce_retainsIdTokenAndDiscardsOtherTokens() {
    tokenBody.set(
        """
        {
          "access_token": "google-access-token-discarded",
          "refresh_token": "google-refresh-token-discarded",
          "id_token": "  compact.jwt.value  ",
          "token_type": "Bearer"
        }
        """);
    var client = GoogleOidcClient.create(settingsFor(baseUri));

    var result =
        client.exchangeAuthorizationCode(
            URI.create(baseUri + "/token"),
            "auth-code-123",
            "pkce-verifier-value",
            "http://localhost:8080/api/auth/callback/google");

    assertThat(result).isEqualTo(new OidcTokenExchangeResult.Exchanged("compact.jwt.value"));
    assertThat(capturedTokenForm.get())
        .containsEntry("grant_type", "authorization_code")
        .containsEntry("code", "auth-code-123")
        .containsEntry("code_verifier", "pkce-verifier-value")
        .containsEntry("redirect_uri", "http://localhost:8080/api/auth/callback/google")
        .containsEntry("client_id", "test-client-id")
        .containsEntry("client_secret", "test-client-secret");
  }

  @Test
  void googleOidcClient_missingIdTokenOrHttp4xx_returnsFailed() {
    var client = GoogleOidcClient.create(settingsFor(baseUri));

    tokenBody.set("{\"access_token\":\"only-access\"}");
    assertThat(exchange(client, URI.create(baseUri + "/token")))
        .isInstanceOf(OidcTokenExchangeResult.Failed.class);

    tokenBody.set("{\"id_token\":\"   \"}");
    assertThat(exchange(client, URI.create(baseUri + "/token")))
        .isInstanceOf(OidcTokenExchangeResult.Failed.class);

    tokenBody.set("");
    assertThat(exchange(client, URI.create(baseUri + "/token")))
        .isInstanceOf(OidcTokenExchangeResult.Failed.class);

    tokenStatus.set(400);
    tokenBody.set("{\"error\":\"invalid_grant\"}");
    assertThat(exchange(client, URI.create(baseUri + "/token")))
        .isInstanceOf(OidcTokenExchangeResult.Failed.class);
  }

  @Test
  void googleOidcClient_http5xxOrUnreachableEndpoint_returnsUnavailable() {
    var client = GoogleOidcClient.create(settingsFor(baseUri));

    tokenStatus.set(503);
    tokenBody.set("{\"error\":\"temporarily_unavailable\"}");
    assertThat(exchange(client, URI.create(baseUri + "/token")))
        .isInstanceOf(OidcTokenExchangeResult.Unavailable.class);

    assertThat(exchange(client, URI.create("http://127.0.0.1:1/token")))
        .isInstanceOf(OidcTokenExchangeResult.Unavailable.class);
  }

  @Test
  void idTokenVerifier_validRs256Token_verifiesAndCachesDecoder() throws Exception {
    var verifier = newVerifier();
    var token =
        signRs256(
            signingKey,
            validVerifiedClaims(
                baseUri.toString(), "test-client-id", "nonce-1", BASE_TIME.plusSeconds(300)));
    var jwksUri = URI.create(baseUri + "/jwks");

    var first = decodeAndExtract(verifier, token, jwksUri);
    var second = decodeAndExtract(verifier, token, jwksUri);

    var expected =
        new IdTokenVerificationResult.Verified(
            new VerifiedOidcIdentity("sub-alice", "alice@example.com", "Alice Example"));
    assertThat(first).isEqualTo(expected);
    assertThat(second).isEqualTo(expected);
    assertThat(jwksCalls.get()).isEqualTo(1);
  }

  @Test
  void idTokenVerifier_multiAudienceValidAzp_verifies() throws Exception {
    var verifier = newVerifier();
    var claims =
        baseClaims(
                baseUri.toString(),
                List.of("test-client-id", "secondary-client"),
                "nonce-1",
                BASE_TIME.plusSeconds(300))
            .claim("azp", "test-client-id")
            .claim("email", "alice@example.com")
            .claim("email_verified", true)
            .claim("name", "Alice Example")
            .build();

    var result =
        decodeAndExtract(verifier, signRs256(signingKey, claims), URI.create(baseUri + "/jwks"));

    assertThat(result)
        .isEqualTo(
            new IdTokenVerificationResult.Verified(
                new VerifiedOidcIdentity("sub-alice", "alice@example.com", "Alice Example")));
  }

  @Test
  void idTokenVerifier_multiAudienceMissingAzp_rejects() throws Exception {
    var verifier = newVerifier();
    var claims =
        baseClaims(
                baseUri.toString(),
                List.of("test-client-id", "secondary-client"),
                "nonce-1",
                BASE_TIME.plusSeconds(300))
            .claim("email", "alice@example.com")
            .claim("email_verified", true)
            .build();

    assertRejected(verifier, signRs256(signingKey, claims), URI.create(baseUri + "/jwks"));
  }

  @Test
  void idTokenVerifier_multiAudienceWrongAzp_rejects() throws Exception {
    var verifier = newVerifier();
    var claims =
        baseClaims(
                baseUri.toString(),
                List.of("test-client-id", "secondary-client"),
                "nonce-1",
                BASE_TIME.plusSeconds(300))
            .claim("azp", "secondary-client")
            .claim("email", "alice@example.com")
            .claim("email_verified", true)
            .build();

    assertRejected(verifier, signRs256(signingKey, claims), URI.create(baseUri + "/jwks"));
  }

  @Test
  void idTokenVerifier_singleAudienceWrongAzp_rejects() throws Exception {
    var verifier = newVerifier();
    var claims =
        baseClaims(
                baseUri.toString(),
                List.of("test-client-id"),
                "nonce-1",
                BASE_TIME.plusSeconds(300))
            .claim("azp", "other-client")
            .claim("email", "alice@example.com")
            .claim("email_verified", true)
            .build();

    assertRejected(verifier, signRs256(signingKey, claims), URI.create(baseUri + "/jwks"));
  }

  @Test
  void idTokenVerifier_tamperedExpiredOrWrongAlgorithm_failsClosed() throws Exception {
    var verifier = newVerifier();
    var jwksUri = URI.create(baseUri + "/jwks");
    var issuer = baseUri.toString();
    var validExp = BASE_TIME.plusSeconds(300);

    var wrongKey =
        signRs256(alternateKey, validVerifiedClaims(issuer, "test-client-id", "nonce-1", validExp));
    assertRejected(verifier, wrongKey, jwksUri);
    assertRejected(verifier, wrongKey, URI.create("/relative-jwks"));
    var expired =
        signRs256(
            signingKey,
            validVerifiedClaims(issuer, "test-client-id", "nonce-1", BASE_TIME.minusSeconds(120)));
    assertRejected(verifier, expired, jwksUri);
    var missingExp =
        signRs256(
            signingKey,
            new JWTClaimsSet.Builder()
                .issuer(issuer)
                .audience("test-client-id")
                .subject("sub-alice")
                .claim("nonce", "nonce-1")
                .claim("email", "alice@example.com")
                .claim("email_verified", true)
                .build());
    assertRejected(verifier, missingExp, jwksUri);
    assertRejected(
        verifier,
        signHs256(validVerifiedClaims(issuer, "test-client-id", "nonce-1", validExp)),
        jwksUri);
    assertRejected(verifier, "not-a-jwt", jwksUri);
  }

  @Test
  void idTokenVerifier_wrongIssuerAudienceOrUnverifiedEmail_failsClosed() throws Exception {
    var verifier = newVerifier();
    var jwksUri = URI.create(baseUri + "/jwks");
    var issuer = baseUri.toString();
    var validExp = BASE_TIME.plusSeconds(300);

    assertRejected(
        verifier,
        signRs256(
            signingKey,
            validVerifiedClaims("https://evil.example", "test-client-id", "nonce-1", validExp)),
        jwksUri);
    assertRejected(
        verifier,
        signRs256(signingKey, validVerifiedClaims(issuer, "other-client", "nonce-1", validExp)),
        jwksUri);
    assertRejected(
        verifier,
        signRs256(
            signingKey,
            baseClaims(issuer, List.of("test-client-id"), "nonce-1", validExp)
                .claim("email", "alice@example.com")
                .claim("email_verified", false)
                .build()),
        jwksUri);
  }

  @Test
  void idTokenVerifier_jwksOutageOrEmptyBody_returnsUnavailableAndRecovers() throws Exception {
    var verifier = newVerifier();
    var token =
        signRs256(
            signingKey,
            validVerifiedClaims(
                baseUri.toString(), "test-client-id", "nonce-1", BASE_TIME.plusSeconds(300)));

    jwksBody.set("");
    assertUnavailable(verifier, token, URI.create(baseUri + "/jwks?case=empty"));

    jwksStatus.set(500);
    jwksBody.set("server error");
    assertUnavailable(verifier, token, URI.create(baseUri + "/jwks?case=err"));

    assertUnavailable(verifier, token, URI.create("http://127.0.0.1:1/jwks"));

    jwksStatus.set(200);
    jwksContentType.set("");
    jwksBody.set(new JWKSet(signingKey.toPublicJWK()).toString());
    assertThat(decodeAndExtract(verifier, token, URI.create(baseUri + "/jwks?case=no-ct")))
        .isInstanceOf(IdTokenVerificationResult.Verified.class);
  }

  private OidcIdTokenVerifier newVerifier() {
    return OidcIdTokenVerifier.create(settingsFor(baseUri), Clock.fixed(BASE_TIME, ZoneOffset.UTC));
  }

  private static OidcTokenExchangeResult exchange(GoogleOidcClient client, URI tokenEndpoint) {
    return client.exchangeAuthorizationCode(
        tokenEndpoint, "code", "verifier", "http://localhost/cb");
  }

  private static IdTokenVerificationResult decodeAndExtract(
      OidcIdTokenVerifier verifier, String token, URI jwksUri) {
    var jwt = verifier.decoderFor(jwksUri).decode(token);
    return OidcClaimsValidator.extractVerifiedIdentity(jwt);
  }

  private static void assertRejected(OidcIdTokenVerifier verifier, String token, URI jwksUri) {
    try {
      var result = decodeAndExtract(verifier, token, jwksUri);
      assertThat(result).isInstanceOf(IdTokenVerificationResult.Rejected.class);
    } catch (OidcJwksUnavailableException ex) {
      throw new AssertionError("Expected rejection, got JWKS unavailable", ex);
    } catch (JwtException expected) {
      assertThat(expected).isNotNull();
    }
  }

  private static void assertUnavailable(OidcIdTokenVerifier verifier, String token, URI jwksUri) {
    assertThatThrownBy(() -> verifier.decoderFor(jwksUri).decode(token))
        .isInstanceOf(OidcJwksUnavailableException.class);
  }

  private static GoogleOidcSettings settingsFor(URI issuerUri) {
    return new GoogleOidcSettings(
        "test-client-id",
        "test-client-secret",
        issuerUri,
        Duration.ofMinutes(10),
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

  private static JWTClaimsSet.Builder baseClaims(
      String issuer, List<String> audiences, String nonce, Instant expiresAt) {
    return new JWTClaimsSet.Builder()
        .issuer(issuer)
        .audience(audiences)
        .subject("sub-alice")
        .issueTime(Date.from(BASE_TIME))
        .expirationTime(Date.from(expiresAt))
        .claim("nonce", nonce);
  }

  private static JWTClaimsSet validVerifiedClaims(
      String issuer, String audience, String nonce, Instant expiresAt) {
    return baseClaims(issuer, List.of(audience), nonce, expiresAt)
        .claim("email", "alice@example.com")
        .claim("email_verified", true)
        .claim("name", "Alice Example")
        .build();
  }
}
