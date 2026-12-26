package org.larpconnect.tayt.server;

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
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Date;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ApplicationListener;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.http.MediaType;

final class OidcTraceStub implements AutoCloseable {
  private final HttpServer server;
  private final URI issuerUri;
  private final RSAKey signingKey;
  private final Map<String, String> capturedTraceparents = new ConcurrentHashMap<>();
  private final Map<String, String> capturedTracestates = new ConcurrentHashMap<>();

  private OidcTraceStub(HttpServer server, URI issuerUri, RSAKey signingKey) {
    this.server = server;
    this.issuerUri = issuerUri;
    this.signingKey = signingKey;
  }

  static OidcTraceStub start() {
    try {
      var key = generateRsaKey();
      var server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
      var issuerUri = URI.create("http://127.0.0.1:" + server.getAddress().getPort());
      var stub = new OidcTraceStub(server, issuerUri, key);
      stub.registerRoutes();
      server.start();
      return stub;
    } catch (IOException ex) {
      throw new UncheckedIOException("Failed to start OIDC trace stub", ex);
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("RSA key generation failed", ex);
    }
  }

  URI issuerUri() {
    return issuerUri;
  }

  void clearCapturedHeaders() {
    capturedTraceparents.clear();
    capturedTracestates.clear();
  }

  @Nullable String capturedTraceparent(String path) {
    return capturedTraceparents.get(path);
  }

  @Nullable String capturedTracestate(String path) {
    return capturedTracestates.get(path);
  }

  String signValidIdToken(String nonce) throws Exception {
    var now = Instant.now();
    var claims =
        new JWTClaimsSet.Builder()
            .issuer(issuerUri.toString())
            .audience("obs-client-id")
            .subject("obs-sub-1")
            .issueTime(Date.from(now))
            .expirationTime(Date.from(now.plusSeconds(300)))
            .claim("nonce", nonce)
            .claim("email", "obs@skein.dev")
            .claim("email_verified", true)
            .claim("name", "Observability Tester")
            .build();
    var jwt =
        new SignedJWT(
            new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(signingKey.getKeyID()).build(), claims);
    jwt.sign(new RSASSASigner(signingKey));
    return jwt.serialize();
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
        "/.well-known/openid-configuration", exchange -> recordAndSend(exchange, discoveryJson));
    server.createContext(
        "/token", exchange -> recordAndSend(exchange, "{\"id_token\":\"stub.jwt.token\"}"));
    server.createContext("/jwks", exchange -> recordAndSend(exchange, jwksJson));
  }

  private void recordAndSend(HttpExchange exchange, String body) throws IOException {
    var path = exchange.getRequestURI().getPath();
    var traceparent = exchange.getRequestHeaders().getFirst("traceparent");
    if (traceparent != null) {
      capturedTraceparents.put(path, traceparent);
    }
    var tracestate = exchange.getRequestHeaders().getFirst("tracestate");
    if (tracestate != null) {
      capturedTracestates.put(path, tracestate);
    }
    var bytes = body.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", MediaType.APPLICATION_JSON_VALUE);
    exchange.sendResponseHeaders(200, bytes.length);
    try (var output = exchange.getResponseBody()) {
      output.write(bytes);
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
        .keyID("obs-key")
        .build();
  }

  static final class Initializer
      implements ApplicationContextInitializer<ConfigurableApplicationContext> {
    @Override
    public void initialize(ConfigurableApplicationContext context) {
      var stub = OidcTraceStub.start();
      context.getBeanFactory().registerSingleton("oidcTraceStub", stub);
      context.addApplicationListener(
          (ApplicationListener<ContextClosedEvent>) ignored -> stub.close());
      TestPropertyValues.of("tayt.auth.google.issuer-uri=" + stub.issuerUri()).applyTo(context);
    }
  }
}
