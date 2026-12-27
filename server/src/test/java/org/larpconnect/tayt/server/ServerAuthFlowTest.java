package org.larpconnect.tayt.server;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

import com.google.common.base.Splitter;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.EntityId;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.auth.OauthAuthorizationRequestRecord;
import org.larpconnect.tayt.database.auth.OauthProviderRecord;
import org.larpconnect.tayt.database.auth.OauthProviderResolution;
import org.larpconnect.tayt.database.auth.OidcProvisionOutcome;
import org.larpconnect.tayt.database.auth.OidcProvisionRequest;
import org.larpconnect.tayt.database.auth.UserSessionRecord;
import org.larpconnect.tayt.database.user.UserAccountRepository;
import org.larpconnect.tayt.database.user.UserAccountSnapshot;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ApplicationListener;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.web.util.UriComponentsBuilder;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "management.server.port=0",
      "tayt.auth.google.client-id=slice-client-id",
      "tayt.auth.google.client-secret=slice-client-secret",
      "tayt.auth.public-base-url=http://localhost:8080"
    })
@ContextConfiguration(initializers = ServerAuthFlowTest.OidcStubInitializer.class)
final class ServerAuthFlowTest {
  @MockitoBean private AdminAuthRepository adminAuthRepository;
  @MockitoBean private UserAccountRepository userAccountRepository;

  private final StubOidcServer oidcStub;
  private final RestTestClient publicClient;
  private final OpenApiContractValidator contractValidator =
      OpenApiContractValidator.fromDefaultClasspath();

  @Autowired
  ServerAuthFlowTest(@LocalServerPort int serverPort, StubOidcServer oidcStub) {
    this.oidcStub = oidcStub;
    this.publicClient =
        RestTestClient.bindToServer().baseUrl("http://localhost:" + serverPort).build();
  }

  @Test
  void googleOidcEndToEndSlice_loginCallbackSessionAndLogout_conformsToOpenApi() {
    var uuidGenerator = UuidGenerator.system();
    var userId = uuidGenerator.nextUserId();
    var publicId = uuidGenerator.nextPublicUserId();
    stubRepositories(
        uuidGenerator.nextEntityId(),
        userId,
        publicId,
        new ConcurrentHashMap<>(),
        new ConcurrentHashMap<>());

    var handshake = initiateLoginAndCaptureHandshake();
    var sessionCookiePair = completeCallbackAndExtractSessionCookie(handshake);
    assertAuthenticatedSession(sessionCookiePair, publicId, userId);
    logoutAndAssertSignedOut(sessionCookiePair);
  }

  @Test
  void googleCallback_missingOauthStateCookie_returns401WithoutClearingBindingCookie() {
    var callbackResult =
        publicClient
            .get()
            .uri("/api/auth/callback/google?code=valid-code&state=any-state")
            .exchange()
            .expectBody()
            .returnResult();
    var body = new String(callbackResult.getResponseBodyContent(), StandardCharsets.UTF_8);

    assertThat(callbackResult.getStatus().value()).isEqualTo(401);
    assertThat(callbackResult.getResponseHeaders().get(HttpHeaders.SET_COOKIE)).isNullOrEmpty();
    contractValidator.assertValidResponse(
        "GET",
        "/api/auth/callback/google",
        401,
        formatContentType(callbackResult.getResponseHeaders().getContentType()),
        body,
        OpenApiContractValidator.headerMap(callbackResult.getResponseHeaders().headerSet()));
  }

  private HandshakeCookies initiateLoginAndCaptureHandshake() {
    var loginResult =
        publicClient.get().uri("/api/auth/login/google").exchange().expectBody().returnResult();
    assertThat(loginResult.getStatus().value()).isEqualTo(302);
    var location = requireNonNull(loginResult.getResponseHeaders().getLocation());
    var params = UriComponentsBuilder.fromUri(location).build().getQueryParams();
    oidcStub.expectHandshake(
        requireNonNull(params.getFirst("nonce")),
        requireNonNull(params.getFirst("code_challenge")));
    assertThat(params.getFirst("code_challenge_method")).isEqualTo("S256");
    var setCookie =
        requireNonNull(loginResult.getResponseHeaders().getFirst(HttpHeaders.SET_COOKIE));
    assertThat(setCookie)
        .contains("tayt_oauth_state=")
        .contains("Path=/api/auth/callback/google")
        .contains("HttpOnly")
        .contains("SameSite=Lax");
    contractValidator.assertValidResponse(
        "GET",
        "/api/auth/login/google",
        302,
        formatContentType(loginResult.getResponseHeaders().getContentType()),
        new String(loginResult.getResponseBodyContent(), StandardCharsets.UTF_8),
        OpenApiContractValidator.headerMap(loginResult.getResponseHeaders().headerSet()));
    return new HandshakeCookies(
        requireNonNull(params.getFirst("state")), setCookie.split(";", 2)[0]);
  }

  private String completeCallbackAndExtractSessionCookie(HandshakeCookies handshake) {
    var callbackResult =
        publicClient
            .get()
            .uri("/api/auth/callback/google?code=valid-code&state=" + handshake.state())
            .header(HttpHeaders.COOKIE, handshake.oauthStateCookiePair())
            .exchange()
            .expectBody()
            .returnResult();
    assertThat(callbackResult.getStatus().value()).isEqualTo(302);
    assertThat(callbackResult.getResponseHeaders().getLocation()).isEqualTo(URI.create("/"));
    var setCookies =
        requireNonNull(callbackResult.getResponseHeaders().get(HttpHeaders.SET_COOKIE));
    assertThat(setCookies)
        .anySatisfy(cookie ->
            assertThat(cookie)
                .contains("tayt_oauth_state=")
                .contains("Max-Age=0")
                .contains("Path=/api/auth/callback/google"));
    contractValidator.assertValidResponse(
        "GET",
        "/api/auth/callback/google",
        302,
        formatContentType(callbackResult.getResponseHeaders().getContentType()),
        new String(callbackResult.getResponseBodyContent(), StandardCharsets.UTF_8),
        OpenApiContractValidator.headerMap(callbackResult.getResponseHeaders().headerSet()));
    var sessionCookie =
        setCookies.stream()
            .filter(cookie -> cookie.startsWith("tayt_session="))
            .findFirst()
            .orElseThrow();
    assertThat(sessionCookie).contains("HttpOnly");
    return sessionCookie.split(";", 2)[0];
  }

  private void assertAuthenticatedSession(String cookiePair, PublicUserId publicId, UserId userId) {
    var sessionResult =
        publicClient
            .get()
            .uri("/api/auth/session")
            .header(HttpHeaders.COOKIE, cookiePair)
            .exchange()
            .expectBody()
            .returnResult();
    var sessionBody = new String(sessionResult.getResponseBodyContent(), StandardCharsets.UTF_8);
    assertThat(sessionResult.getStatus().value()).isEqualTo(200);
    assertThat(sessionBody)
        .contains("\"authenticated\":true")
        .contains("\"googleLoginEnabled\":true")
        .contains("\"onboardingCompleted\":false")
        .contains(publicId.value().toString())
        .doesNotContain(userId.value().toString());
    contractValidator.assertValidResponse(
        "GET",
        "/api/auth/session",
        200,
        formatContentType(sessionResult.getResponseHeaders().getContentType()),
        sessionBody,
        OpenApiContractValidator.headerMap(sessionResult.getResponseHeaders().headerSet()));
  }

  private void logoutAndAssertSignedOut(String cookiePair) {
    var logoutResult =
        publicClient
            .post()
            .uri("/api/auth/logout")
            .header(HttpHeaders.COOKIE, cookiePair)
            .header(HttpHeaders.ORIGIN, "http://localhost:8080")
            .exchange()
            .expectBody()
            .returnResult();
    assertThat(logoutResult.getStatus().value()).isEqualTo(204);
    contractValidator.assertValidResponse(
        "POST",
        "/api/auth/logout",
        204,
        formatContentType(logoutResult.getResponseHeaders().getContentType()),
        new String(logoutResult.getResponseBodyContent(), StandardCharsets.UTF_8),
        OpenApiContractValidator.headerMap(logoutResult.getResponseHeaders().headerSet()));

    var afterLogout =
        publicClient
            .get()
            .uri("/api/auth/session")
            .header(HttpHeaders.COOKIE, cookiePair)
            .exchange()
            .expectBody()
            .returnResult();
    var afterLogoutBody = new String(afterLogout.getResponseBodyContent(), StandardCharsets.UTF_8);
    assertThat(afterLogout.getStatus().value()).isEqualTo(200);
    assertThat(afterLogoutBody).isEqualTo("{\"authenticated\":false,\"googleLoginEnabled\":true}");
  }

  private void stubRepositories(
      EntityId providerId,
      UserId userId,
      PublicUserId publicId,
      Map<String, OauthAuthorizationRequestRecord> handshakes,
      Map<String, UserSessionRecord> sessions) {
    stubHandshakeRepositories(providerId, handshakes);
    stubSessionRepositories(userId, publicId, sessions);
  }

  private void stubHandshakeRepositories(
      EntityId providerId, Map<String, OauthAuthorizationRequestRecord> handshakes) {
    var issuer = oidcStub.issuerUri().toString();
    when(adminAuthRepository.resolveEnabledProviderForIssuer("google", issuer))
        .thenReturn(
            new OauthProviderResolution.Resolved(
                new OauthProviderRecord(providerId, "google", issuer, "Google", true)));
    doAnswer(
            invocation -> {
              var key =
                  compositeHandshakeKey(
                      invocation.getArgument(0, byte[].class),
                      invocation.getArgument(1, byte[].class));
              handshakes.put(
                  key,
                  new OauthAuthorizationRequestRecord(
                      invocation.getArgument(2, EntityId.class),
                      invocation.getArgument(3, String.class),
                      invocation.getArgument(4, String.class),
                      invocation.getArgument(5, String.class),
                      invocation.getArgument(7, Instant.class)));
              return null;
            })
        .when(adminAuthRepository)
        .saveAuthorizationRequest(any(), any(), any(), any(), any(), any(), any(), any());
    when(adminAuthRepository.consumeAuthorizationRequest(any(), any(), any()))
        .thenAnswer(invocation -> {
          var key =
              compositeHandshakeKey(
                  invocation.getArgument(0, byte[].class), invocation.getArgument(1, byte[].class));
          return Optional.ofNullable(handshakes.remove(key));
        });
  }

  private void stubSessionRepositories(
      UserId userId, PublicUserId publicId, Map<String, UserSessionRecord> sessions) {
    when(adminAuthRepository.provisionOrResolveOidcUserAndCreateSession(any()))
        .thenAnswer(invocation -> {
          var req = invocation.getArgument(0, OidcProvisionRequest.class);
          sessions.put(
              req.sessionTokenHashBase64Url(),
              new UserSessionRecord(userId, req.createdAt(), req.sessionExpiresAt()));
          return new OidcProvisionOutcome.Provisioned(userId);
        });
    when(adminAuthRepository.findActiveSession(any(), any()))
        .thenAnswer(invocation -> {
          var hashKey = TokenDigests.encodeBase64Url(invocation.getArgument(0, byte[].class));
          return Optional.ofNullable(sessions.get(hashKey));
        });
    when(adminAuthRepository.deleteSession(any()))
        .thenAnswer(invocation -> {
          var hashKey = TokenDigests.encodeBase64Url(invocation.getArgument(0, byte[].class));
          return sessions.remove(hashKey) != null;
        });
    when(userAccountRepository.findAccountById(userId))
        .thenReturn(
            Optional.of(
                new UserAccountSnapshot(userId, publicId, "Ada Lovelace", "ada@skein.dev", false)));
  }

  private static String compositeHandshakeKey(byte[] stateHash, byte[] bindingHash) {
    return TokenDigests.encodeBase64Url(stateHash)
        + ":"
        + TokenDigests.encodeBase64Url(bindingHash);
  }

  private static @Nullable String formatContentType(@Nullable MediaType mediaType) {
    return mediaType == null ? null : mediaType.toString();
  }

  private record HandshakeCookies(String state, String oauthStateCookiePair) {}

  static final class OidcStubInitializer
      implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    @Override
    public void initialize(ConfigurableApplicationContext context) {
      var stub = StubOidcServer.start();
      context.getBeanFactory().registerSingleton("stubOidcServer", stub);
      context.addApplicationListener(
          (ApplicationListener<ContextClosedEvent>) ignored -> stub.close());
      TestPropertyValues.of("tayt.auth.google.issuer-uri=" + stub.issuerUri()).applyTo(context);
    }
  }

  static final class StubOidcServer implements AutoCloseable {
    private final HttpServer server;
    private final URI issuerUri;
    private final RSAKey signingKey;
    private final AtomicReference<String> expectedNonce = new AtomicReference<>("");
    private final AtomicReference<String> expectedChallenge = new AtomicReference<>("");

    private StubOidcServer(HttpServer server, URI issuerUri, RSAKey signingKey) {
      this.server = server;
      this.issuerUri = issuerUri;
      this.signingKey = signingKey;
    }

    static StubOidcServer start() {
      try {
        var key = generateRsaKey();
        var server =
            HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        var issuerUri = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
        var stub = new StubOidcServer(server, issuerUri, key);
        stub.registerRoutes();
        server.start();
        return stub;
      } catch (IOException ex) {
        throw new UncheckedIOException("Failed to start embedded OIDC stub", ex);
      } catch (NoSuchAlgorithmException ex) {
        throw new IllegalStateException("RSA key generation failed", ex);
      }
    }

    URI issuerUri() {
      return issuerUri;
    }

    void expectHandshake(String nonce, String codeChallenge) {
      expectedNonce.set(nonce);
      expectedChallenge.set(codeChallenge);
    }

    @Override
    public void close() {
      server.stop(0);
    }

    private void registerRoutes() {
      var issuer = issuerUri.toString();
      var jwksJson = new JWKSet(signingKey.toPublicJWK()).toString();
      var discoveryJson =
          "{\"issuer\":\""
              + issuer
              + "\",\"authorization_endpoint\":\""
              + issuer
              + "/authorize\",\"token_endpoint\":\""
              + issuer
              + "/token\",\"jwks_uri\":\""
              + issuer
              + "/jwks\"}";
      server.createContext(
          "/.well-known/openid-configuration", exchange -> sendJson(exchange, 200, discoveryJson));
      server.createContext("/jwks", exchange -> sendJson(exchange, 200, jwksJson));
      server.createContext("/token", this::handleTokenExchange);
    }

    private void handleTokenExchange(HttpExchange exchange) throws IOException {
      var body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
      var form = parseForm(body);
      var challenge = TokenDigests.pkceS256Challenge(form.getOrDefault("code_verifier", ""));
      if (!expectedChallenge.get().equals(challenge)) {
        sendJson(exchange, 400, "{\"error\":\"invalid_grant\"}");
        return;
      }
      try {
        var now = Instant.now();
        var claims =
            new JWTClaimsSet.Builder()
                .issuer(issuerUri.toString())
                .audience("slice-client-id")
                .subject("google-sub-ada")
                .issueTime(Date.from(now))
                .expirationTime(Date.from(now.plusSeconds(300)))
                .claim("nonce", expectedNonce.get())
                .claim("email", "ada@skein.dev")
                .claim("email_verified", true)
                .claim("name", "Ada Lovelace")
                .build();
        var jwt =
            new SignedJWT(
                new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signingKey.getKeyID()).build(),
                claims);
        jwt.sign(new RSASSASigner(signingKey));
        var response =
            "{\"id_token\":\""
                + jwt.serialize()
                + "\",\"access_token\":\"discard-me\",\"refresh_token\":\"discard-me-too\"}";
        sendJson(exchange, 200, response);
      } catch (JOSEException ex) {
        sendJson(exchange, 500, "{\"error\":\"signing_failed\"}");
      }
    }

    private static RSAKey generateRsaKey() throws NoSuchAlgorithmException {
      var generator = KeyPairGenerator.getInstance("RSA");
      generator.initialize(2048);
      var pair = generator.generateKeyPair();
      return new RSAKey.Builder((RSAPublicKey) pair.getPublic())
          .privateKey((RSAPrivateKey) pair.getPrivate())
          .keyUse(KeyUse.SIGNATURE)
          .algorithm(JWSAlgorithm.RS256)
          .keyID("slice-key")
          .build();
    }

    private static void sendJson(HttpExchange exchange, int status, String body)
        throws IOException {
      var bytes = body.getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().set("Content-Type", MediaType.APPLICATION_JSON_VALUE);
      exchange.sendResponseHeaders(status, bytes.length);
      try (var output = exchange.getResponseBody()) {
        output.write(bytes);
      }
    }

    private static Map<String, String> parseForm(String rawBody) {
      var result = new LinkedHashMap<String, String>();
      for (var pair : Splitter.on('&').split(rawBody)) {
        var parts = pair.split("=", 2);
        var key = URLDecoder.decode(parts[0], StandardCharsets.UTF_8);
        var value = parts.length > 1 ? URLDecoder.decode(parts[1], StandardCharsets.UTF_8) : "";
        result.put(key, value);
      }
      return result;
    }
  }
}
