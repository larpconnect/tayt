import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.time.Instant;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Self-contained hermetic OIDC Provider stub for :integration Compose testing.
 * Generates an ephemeral per-run 2048-bit RSA keypair and enforces OIDC PKCE S256 + nonce.
 */
public final class OidcStubServer {

  private static final String EXPECTED_REDIRECT_URI =
      "http://haproxy:8080/api/auth/callback/google";
  private static final Base64.Encoder BASE64_URL = Base64.getUrlEncoder().withoutPadding();
  private static final SecureRandom SECURE_RANDOM = new SecureRandom();
  private static final Persona DEFAULT_PERSONA =
      new Persona("google-sub-alice-001", "Alice.Vane@Example.org", "Alice Vane", true, false, 200);

  private final String issuer;
  private final String clientId;
  private final String clientSecret;
  private final String keyId;
  private final RSAPublicKey publicKey;
  private final RSAPrivateKey privateKey;
  private final ConcurrentHashMap<String, IssuedAuthorization> issuedCodes =
      new ConcurrentHashMap<>();
  private final AtomicReference<Persona> activePersona = new AtomicReference<>(DEFAULT_PERSONA);

  private OidcStubServer(
      String issuer, String clientId, String clientSecret, String keyId, KeyPair keyPair) {
    this.issuer = stripTrailingSlashes(issuer);
    this.clientId = clientId;
    this.clientSecret = clientSecret;
    this.keyId = keyId;
    this.publicKey = (RSAPublicKey) keyPair.getPublic();
    this.privateKey = (RSAPrivateKey) keyPair.getPrivate();
  }

  public static void main(String[] args) throws Exception {
    int port = Integer.parseInt(envOrDefault("OIDC_STUB_PORT", "9000"));
    String issuer = envOrDefault("OIDC_STUB_ISSUER", "http://oidc-stub:" + port);
    String clientId = envOrDefault("OIDC_STUB_CLIENT_ID", "tayt-integration-client");
    String clientSecret = envOrDefault("OIDC_STUB_CLIENT_SECRET", "tayt-integration-secret");

    KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
    generator.initialize(2048, SECURE_RANDOM);
    KeyPair keyPair = generator.generateKeyPair();
    String keyId = "stub-rsa-" + randomToken(8);

    OidcStubServer stub = new OidcStubServer(issuer, clientId, clientSecret, keyId, keyPair);
    HttpServer server = HttpServer.create(new InetSocketAddress("0.0.0.0", port), 0);
    server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
    server.createContext("/.well-known/openid-configuration", stub::handleDiscovery);
    server.createContext("/jwks", stub::handleJwks);
    server.createContext("/authorize", stub::handleAuthorize);
    server.createContext("/token", stub::handleToken);
    server.createContext("/__test/persona", stub::handlePersona);
    server.createContext("/__test/reset", stub::handleReset);
    server.start();
    System.out.println("Hermetic OIDC stub listening on :" + port + " for issuer " + stub.issuer);
  }

  private void handleDiscovery(HttpExchange exchange) throws IOException {
    if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
      sendText(exchange, 405, "Method Not Allowed");
      return;
    }
    String json =
        "{"
            + "\"issuer\":\"" + escapeJson(issuer) + "\","
            + "\"authorization_endpoint\":\"" + escapeJson(issuer + "/authorize") + "\","
            + "\"token_endpoint\":\"" + escapeJson(issuer + "/token") + "\","
            + "\"jwks_uri\":\"" + escapeJson(issuer + "/jwks") + "\","
            + "\"response_types_supported\":[\"code\"],"
            + "\"subject_types_supported\":[\"public\"],"
            + "\"id_token_signing_alg_values_supported\":[\"RS256\"]"
            + "}";
    sendJson(exchange, 200, json);
  }

  private void handleJwks(HttpExchange exchange) throws IOException {
    if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
      sendText(exchange, 405, "Method Not Allowed");
      return;
    }
    String modulus = toUnsignedBase64Url(publicKey.getModulus());
    String exponent = toUnsignedBase64Url(publicKey.getPublicExponent());
    String json =
        "{\"keys\":[{"
            + "\"kty\":\"RSA\","
            + "\"alg\":\"RS256\","
            + "\"use\":\"sig\","
            + "\"kid\":\"" + escapeJson(keyId) + "\","
            + "\"n\":\"" + modulus + "\","
            + "\"e\":\"" + exponent + "\""
            + "}]}";
    sendJson(exchange, 200, json);
  }

  private void handleAuthorize(HttpExchange exchange) throws IOException {
    if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
      sendText(exchange, 405, "Method Not Allowed");
      return;
    }
    Map<String, String> params = parseQuery(exchange.getRequestURI().getRawQuery());
    String responseType = params.getOrDefault("response_type", "");
    String reqClientId = params.getOrDefault("client_id", "");
    String redirectUri = params.getOrDefault("redirect_uri", "");
    String scope = params.getOrDefault("scope", "");
    String state = params.getOrDefault("state", "");
    String nonce = params.getOrDefault("nonce", "");
    String codeChallenge = params.getOrDefault("code_challenge", "");
    String codeChallengeMethod = params.getOrDefault("code_challenge_method", "");

    if (!"code".equals(responseType)) {
      sendText(exchange, 400, "response_type must be code");
      return;
    }
    if (!clientId.equals(reqClientId)) {
      sendText(exchange, 400, "invalid client_id");
      return;
    }
    if (!EXPECTED_REDIRECT_URI.equals(redirectUri)) {
      sendText(exchange, 400, "invalid redirect_uri");
      return;
    }
    if (!hasRequiredScopes(scope)) {
      sendText(exchange, 400, "scope must contain openid, email, and profile");
      return;
    }
    if (state.isBlank() || nonce.isBlank() || codeChallenge.isBlank()) {
      sendText(exchange, 400, "state, nonce, and code_challenge are required");
      return;
    }
    if (!"S256".equals(codeChallengeMethod)) {
      sendText(exchange, 400, "code_challenge_method must be S256");
      return;
    }

    String code = randomToken(32);
    issuedCodes.put(
        code,
        new IssuedAuthorization(redirectUri, nonce, codeChallenge, activePersona.get()));
    String separator = redirectUri.contains("?") ? "&" : "?";
    String location =
        redirectUri
            + separator
            + "code="
            + urlEncode(code)
            + "&state="
            + urlEncode(state);
    exchange.getResponseHeaders().set("Location", location);
    exchange.getResponseHeaders().set("Cache-Control", "no-store");
    exchange.sendResponseHeaders(302, -1);
    exchange.close();
  }

  private void handleToken(HttpExchange exchange) throws IOException {
    if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
      sendText(exchange, 405, "Method Not Allowed");
      return;
    }
    String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    int configuredStatus = activePersona.get().tokenHttpStatus();
    if (configuredStatus != 200) {
      sendJson(
          exchange,
          configuredStatus,
          "{\"error\":\"temporarily_unavailable\","
              + "\"error_description\":\"simulated upstream token endpoint outage\"}");
      return;
    }
    Map<String, String> params = parseQuery(body);
    String grantType = params.getOrDefault("grant_type", "");
    String reqClientId = params.getOrDefault("client_id", "");
    String reqClientSecret = params.getOrDefault("client_secret", "");
    String code = params.getOrDefault("code", "");
    String redirectUri = params.getOrDefault("redirect_uri", "");
    String codeVerifier = params.getOrDefault("code_verifier", "");

    if (!"authorization_code".equals(grantType)) {
      sendTokenError(exchange, "unsupported_grant_type", "grant_type must be authorization_code");
      return;
    }
    if (!clientId.equals(reqClientId) || !clientSecret.equals(reqClientSecret)) {
      sendTokenError(exchange, "invalid_client", "invalid client credentials");
      return;
    }
    IssuedAuthorization issued = issuedCodes.remove(code);
    if (issued == null) {
      sendTokenError(exchange, "invalid_grant", "unknown or already-consumed authorization code");
      return;
    }
    if (!issued.redirectUri().equals(redirectUri)) {
      sendTokenError(exchange, "invalid_grant", "redirect_uri mismatch");
      return;
    }
    if (!matchesPkceS256(codeVerifier, issued.codeChallenge())) {
      sendTokenError(exchange, "invalid_grant", "PKCE S256 code_verifier mismatch");
      return;
    }

    try {
      String idToken = signIdToken(issued);
      String responseJson =
          "{"
              + "\"access_token\":\"stub-access-" + randomToken(16) + "\","
              + "\"refresh_token\":\"stub-refresh-" + randomToken(16) + "\","
              + "\"token_type\":\"Bearer\","
              + "\"expires_in\":300,"
              + "\"id_token\":\"" + idToken + "\""
              + "}";
      sendJson(exchange, 200, responseJson);
    } catch (GeneralSecurityException ex) {
      sendTokenError(exchange, "server_error", "failed signing id_token: " + ex.getMessage());
    }
  }

  private void handlePersona(HttpExchange exchange) throws IOException {
    if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
      sendText(exchange, 405, "Method Not Allowed");
      return;
    }
    String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
    Map<String, String> params = parseQuery(body);
    String sub = params.getOrDefault("sub", DEFAULT_PERSONA.sub());
    String email = params.getOrDefault("email", DEFAULT_PERSONA.email());
    String name = params.getOrDefault("name", DEFAULT_PERSONA.name());
    boolean emailVerified = Boolean.parseBoolean(params.getOrDefault("email_verified", "true"));
    boolean tamperNonce = Boolean.parseBoolean(params.getOrDefault("tamper_nonce", "false"));
    int tokenHttpStatus = parseTokenHttpStatus(params.getOrDefault("token_http_status", "200"));
    activePersona.set(new Persona(sub, email, name, emailVerified, tamperNonce, tokenHttpStatus));
    sendJson(exchange, 200, "{\"status\":\"ok\"}");
  }

  private static int parseTokenHttpStatus(String rawStatus) {
    try {
      int status = Integer.parseInt(rawStatus.trim());
      return status >= 200 && status <= 599 ? status : 200;
    } catch (NumberFormatException ex) {
      return 200;
    }
  }

  private void handleReset(HttpExchange exchange) throws IOException {
    if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
      sendText(exchange, 405, "Method Not Allowed");
      return;
    }
    issuedCodes.clear();
    activePersona.set(DEFAULT_PERSONA);
    sendJson(exchange, 200, "{\"status\":\"reset\"}");
  }

  private String signIdToken(IssuedAuthorization issued) throws GeneralSecurityException {
    long now = Instant.now().getEpochSecond();
    long exp = now + 300;
    Persona persona = issued.persona();
    String nonce = persona.tamperNonce() ? "tampered-" + issued.nonce() : issued.nonce();

    String headerJson = "{\"alg\":\"RS256\",\"typ\":\"JWT\",\"kid\":\"" + escapeJson(keyId) + "\"}";
    String payloadJson =
        "{"
            + "\"iss\":\"" + escapeJson(issuer) + "\","
            + "\"aud\":\"" + escapeJson(clientId) + "\","
            + "\"sub\":\"" + escapeJson(persona.sub()) + "\","
            + "\"email\":\"" + escapeJson(persona.email()) + "\","
            + "\"email_verified\":" + persona.emailVerified() + ","
            + "\"name\":\"" + escapeJson(persona.name()) + "\","
            + "\"nonce\":\"" + escapeJson(nonce) + "\","
            + "\"iat\":" + now + ","
            + "\"exp\":" + exp
            + "}";
    String signingInput =
        BASE64_URL.encodeToString(headerJson.getBytes(StandardCharsets.UTF_8))
            + "."
            + BASE64_URL.encodeToString(payloadJson.getBytes(StandardCharsets.UTF_8));
    Signature signature = Signature.getInstance("SHA256withRSA");
    signature.initSign(privateKey);
    signature.update(signingInput.getBytes(StandardCharsets.US_ASCII));
    return signingInput + "." + BASE64_URL.encodeToString(signature.sign());
  }

  private static boolean matchesPkceS256(String codeVerifier, String expectedChallenge) {
    if (codeVerifier.isBlank() || expectedChallenge.isBlank()) {
      return false;
    }
    try {
      MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
      byte[] digest = sha256.digest(codeVerifier.getBytes(StandardCharsets.US_ASCII));
      String computed = BASE64_URL.encodeToString(digest);
      return MessageDigest.isEqual(
          computed.getBytes(StandardCharsets.US_ASCII),
          expectedChallenge.getBytes(StandardCharsets.US_ASCII));
    } catch (GeneralSecurityException ex) {
      return false;
    }
  }

  private static boolean hasRequiredScopes(String rawScope) {
    Set<String> tokens = new HashSet<>(Arrays.asList(rawScope.trim().split("\\s+")));
    return tokens.contains("openid") && tokens.contains("email") && tokens.contains("profile");
  }

  private static String toUnsignedBase64Url(BigInteger value) {
    byte[] bytes = value.toByteArray();
    if (bytes.length > 1 && bytes[0] == 0) {
      bytes = Arrays.copyOfRange(bytes, 1, bytes.length);
    }
    return BASE64_URL.encodeToString(bytes);
  }

  private static Map<String, String> parseQuery(String raw) {
    Map<String, String> map = new LinkedHashMap<>();
    if (raw == null || raw.isBlank()) {
      return map;
    }
    for (String pair : raw.split("&")) {
      if (pair.isEmpty()) {
        continue;
      }
      int eq = pair.indexOf('=');
      String key = eq >= 0 ? urlDecode(pair.substring(0, eq)) : urlDecode(pair);
      String value = eq >= 0 ? urlDecode(pair.substring(eq + 1)) : "";
      map.put(key, value);
    }
    return map;
  }

  private static String urlDecode(String value) {
    return URLDecoder.decode(value, StandardCharsets.UTF_8);
  }

  private static String urlEncode(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8);
  }

  private static String randomToken(int numBytes) {
    byte[] bytes = new byte[numBytes];
    SECURE_RANDOM.nextBytes(bytes);
    return BASE64_URL.encodeToString(bytes);
  }

  private static String envOrDefault(String name, String fallback) {
    String value = System.getenv(name);
    return value == null || value.isBlank() ? fallback : value.trim();
  }

  private static String stripTrailingSlashes(String value) {
    int end = value.length();
    while (end > 0 && value.charAt(end - 1) == '/') {
      end--;
    }
    return value.substring(0, end);
  }

  private static String escapeJson(String value) {
    StringBuilder out = new StringBuilder(value.length());
    for (int i = 0; i < value.length(); i++) {
      char ch = value.charAt(i);
      switch (ch) {
        case '"' -> out.append("\\\"");
        case '\\' -> out.append("\\\\");
        case '\b' -> out.append("\\b");
        case '\f' -> out.append("\\f");
        case '\n' -> out.append("\\n");
        case '\r' -> out.append("\\r");
        case '\t' -> out.append("\\t");
        default -> {
          if (ch < 0x20) {
            out.append(String.format("\\u%04x", (int) ch));
          } else {
            out.append(ch);
          }
        }
      }
    }
    return out.toString();
  }

  private static void sendTokenError(HttpExchange exchange, String error, String description)
      throws IOException {
    String json =
        "{\"error\":\""
            + escapeJson(error)
            + "\",\"error_description\":\""
            + escapeJson(description)
            + "\"}";
    sendJson(exchange, 400, json);
  }

  private static void sendJson(HttpExchange exchange, int status, String json) throws IOException {
    byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
    exchange.getResponseHeaders().set("Cache-Control", "no-store");
    exchange.sendResponseHeaders(status, bytes.length);
    exchange.getResponseBody().write(bytes);
    exchange.close();
  }

  private static void sendText(HttpExchange exchange, int status, String text) throws IOException {
    byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
    exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
    exchange.sendResponseHeaders(status, bytes.length);
    exchange.getResponseBody().write(bytes);
    exchange.close();
  }

  private record Persona(
      String sub,
      String email,
      String name,
      boolean emailVerified,
      boolean tamperNonce,
      int tokenHttpStatus) {}

  private record IssuedAuthorization(
      String redirectUri, String nonce, String codeChallenge, Persona persona) {}
}
