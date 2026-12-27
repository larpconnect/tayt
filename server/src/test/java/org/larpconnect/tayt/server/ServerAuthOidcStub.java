package org.larpconnect.tayt.server;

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
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ApplicationListener;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.http.MediaType;

/** Configurable embedded loopback OIDC provider stub for {@link ServerAuthFlowTest}. */
final class ServerAuthOidcStub implements AutoCloseable {
  private final HttpServer server;
  private final URI issuerUri;
  private final RSAKey primaryKey;
  private final RSAKey alternateKey;
  private final AtomicReference<String> expectedNonce = new AtomicReference<>("");
  private final AtomicReference<String> expectedChallenge = new AtomicReference<>("");
  private final AtomicBoolean emailVerified = new AtomicBoolean(true);
  private final AtomicBoolean useWrongSigningKey = new AtomicBoolean(false);
  private final AtomicBoolean tamperNonce = new AtomicBoolean(false);
  private final AtomicBoolean forceUnseenKeyId = new AtomicBoolean(false);
  private final AtomicReference<List<String>> audiences =
      new AtomicReference<>(List.of("slice-client-id"));
  private final AtomicReference<@Nullable String> authorizedParty = new AtomicReference<>(null);
  private final AtomicInteger tokenStatus = new AtomicInteger(200);
  private final AtomicInteger jwksStatus = new AtomicInteger(200);

  private ServerAuthOidcStub(
      HttpServer server, URI issuerUri, RSAKey primaryKey, RSAKey alternateKey) {
    this.server = server;
    this.issuerUri = issuerUri;
    this.primaryKey = primaryKey;
    this.alternateKey = alternateKey;
  }

  static ServerAuthOidcStub start() {
    try {
      var primaryKey = generateRsaKey("slice-key");
      var alternateKey = generateRsaKey("wrong-key");
      var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      var issuerUri = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
      var stub = new ServerAuthOidcStub(server, issuerUri, primaryKey, alternateKey);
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

  void reset() {
    expectedNonce.set("");
    expectedChallenge.set("");
    emailVerified.set(true);
    useWrongSigningKey.set(false);
    tamperNonce.set(false);
    forceUnseenKeyId.set(false);
    audiences.set(List.of("slice-client-id"));
    authorizedParty.set(null);
    tokenStatus.set(200);
    jwksStatus.set(200);
  }

  void expectHandshake(String nonce, String codeChallenge) {
    expectedNonce.set(nonce);
    expectedChallenge.set(codeChallenge);
  }

  void setEmailVerified(boolean verified) {
    emailVerified.set(verified);
  }

  void setUseWrongSigningKey(boolean wrongKey) {
    useWrongSigningKey.set(wrongKey);
  }

  void setTamperNonce(boolean tamper) {
    tamperNonce.set(tamper);
  }

  void setForceUnseenKeyId(boolean unseen) {
    forceUnseenKeyId.set(unseen);
  }

  void setAudiences(List<String> values, @Nullable String azp) {
    audiences.set(List.copyOf(values));
    authorizedParty.set(azp);
  }

  void setTokenStatus(int status) {
    tokenStatus.set(status);
  }

  void setJwksStatus(int status) {
    jwksStatus.set(status);
  }

  @Override
  public void close() {
    server.stop(0);
  }

  private void registerRoutes() {
    var issuer = issuerUri.toString();
    var jwksJson = new JWKSet(primaryKey.toPublicJWK()).toString();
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
    server.createContext("/jwks", exchange -> handleJwks(exchange, jwksJson));
    server.createContext("/token", this::handleTokenExchange);
  }

  private void handleJwks(HttpExchange exchange, String jwksJson) throws IOException {
    var status = jwksStatus.get();
    if (status != 200) {
      sendJson(exchange, status, "{\"error\":\"jwks_unavailable\"}");
      return;
    }
    sendJson(exchange, 200, jwksJson);
  }

  private void handleTokenExchange(HttpExchange exchange) throws IOException {
    var body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    var status = tokenStatus.get();
    if (status != 200) {
      sendJson(exchange, status, "{\"error\":\"temporarily_unavailable\"}");
      return;
    }
    var form = parseForm(body);
    var challenge = TokenDigests.pkceS256Challenge(form.getOrDefault("code_verifier", ""));
    if (!expectedChallenge.get().equals(challenge)) {
      sendJson(exchange, 400, "{\"error\":\"invalid_grant\"}");
      return;
    }
    try {
      var idToken = signIdToken();
      var response =
          "{\"id_token\":\""
              + idToken
              + "\",\"access_token\":\"discard-me\",\"refresh_token\":\"discard-me-too\"}";
      sendJson(exchange, 200, response);
    } catch (JOSEException ex) {
      sendJson(exchange, 500, "{\"error\":\"signing_failed\"}");
    }
  }

  private String signIdToken() throws JOSEException {
    var now = Instant.now();
    var nonce = tamperNonce.get() ? "tampered-nonce" : expectedNonce.get();
    var claimsBuilder =
        new JWTClaimsSet.Builder()
            .issuer(issuerUri.toString())
            .audience(audiences.get())
            .subject("google-sub-ada")
            .issueTime(Date.from(now))
            .expirationTime(Date.from(now.plusSeconds(300)))
            .claim("nonce", nonce)
            .claim("email", "ada@skein.dev")
            .claim("email_verified", emailVerified.get())
            .claim("name", "Ada Lovelace");
    var azp = authorizedParty.get();
    if (azp != null) {
      claimsBuilder.claim("azp", azp);
    }
    var key = useWrongSigningKey.get() ? alternateKey : primaryKey;
    var keyId = forceUnseenKeyId.get() ? "unseen-key-id" : key.getKeyID();
    var jwt =
        new SignedJWT(
            new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(keyId).build(), claimsBuilder.build());
    jwt.sign(new RSASSASigner(key));
    return jwt.serialize();
  }

  private static RSAKey generateRsaKey(String keyId) throws NoSuchAlgorithmException {
    var generator = KeyPairGenerator.getInstance("RSA");
    generator.initialize(2048);
    var pair = generator.generateKeyPair();
    return new RSAKey.Builder((RSAPublicKey) pair.getPublic())
        .privateKey((RSAPrivateKey) pair.getPrivate())
        .keyUse(KeyUse.SIGNATURE)
        .algorithm(JWSAlgorithm.RS256)
        .keyID(keyId)
        .build();
  }

  private static void sendJson(HttpExchange exchange, int status, String body) throws IOException {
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

  static final class Initializer
      implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    @Override
    public void initialize(ConfigurableApplicationContext context) {
      var stub = start();
      context.getBeanFactory().registerSingleton("serverAuthOidcStub", stub);
      context.addApplicationListener(
          (ApplicationListener<ContextClosedEvent>) ignored -> stub.close());
      TestPropertyValues.of("tayt.auth.google.issuer-uri=" + stub.issuerUri()).applyTo(context);
    }
  }
}
