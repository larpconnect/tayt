package org.larpconnect.tayt.server.auth;

import com.github.benmanes.caffeine.cache.Ticker;
import com.google.common.base.Splitter;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpExchange;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.web.client.RestClient;

final class OidcTestServerSupport {
  private OidcTestServerSupport() {}

  static RestClient createLoopbackRestClient(Duration connectTimeout, Duration readTimeout) {
    return OidcHttpClientFactory.createRestClient(
        connectTimeout, readTimeout, false, OidcHttpClientFactory.DEFAULT_MAX_RESPONSE_BYTES);
  }

  static RSAKey generateRsaKey(String keyId) throws NoSuchAlgorithmException {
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

  static String signRs256(RSAKey key, JWTClaimsSet claims) throws JOSEException {
    var header = new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build();
    var jwt = new SignedJWT(header, claims);
    jwt.sign(new RSASSASigner(key));
    return jwt.serialize();
  }

  static String signHs256(JWTClaimsSet claims) throws JOSEException {
    var secret = "0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8);
    var jwt = new SignedJWT(new JWSHeader(JWSAlgorithm.HS256), claims);
    jwt.sign(new MACSigner(secret));
    return jwt.serialize();
  }

  static void sendJson(HttpExchange exchange, int status, String body, String contentType)
      throws IOException {
    var bytes = body.getBytes(StandardCharsets.UTF_8);
    if (!contentType.isEmpty()) {
      exchange.getResponseHeaders().set("Content-Type", contentType);
    }
    exchange.sendResponseHeaders(status, bytes.length);
    try (var output = exchange.getResponseBody()) {
      output.write(bytes);
    }
  }

  static Map<String, String> parseForm(String rawBody) {
    var result = new LinkedHashMap<String, String>();
    if (rawBody.isBlank()) {
      return result;
    }
    for (var pair : Splitter.on('&').split(rawBody)) {
      var parts = pair.split("=", 2);
      var key = URLDecoder.decode(parts[0], StandardCharsets.UTF_8);
      var value = parts.length > 1 ? URLDecoder.decode(parts[1], StandardCharsets.UTF_8) : "";
      result.put(key, value);
    }
    return result;
  }

  static final class MutableClock extends Clock implements Ticker {
    private final AtomicReference<Instant> current;
    private final AtomicLong elapsedNanos = new AtomicLong();

    MutableClock(Instant initial) {
      this.current = new AtomicReference<>(initial);
    }

    void advance(Duration delta) {
      if (delta.isNegative()) {
        throw new IllegalArgumentException("delta must not be negative: " + delta);
      }
      current.updateAndGet(instant -> instant.plus(delta));
      elapsedNanos.addAndGet(delta.toNanos());
    }

    @Override
    public long read() {
      return elapsedNanos.get();
    }

    @Override
    public ZoneOffset getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return current.get();
    }
  }
}
