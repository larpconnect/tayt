package org.larpconnect.tayt.server;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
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
import org.larpconnect.tayt.database.auth.SessionFactorGrant;
import org.larpconnect.tayt.database.auth.UserSessionRecord;
import org.larpconnect.tayt.database.user.UserAccountRepository;
import org.larpconnect.tayt.database.user.UserAccountSnapshot;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;
import org.springframework.web.util.UriComponentsBuilder;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "management.server.port=0",
      "tayt.auth.google.client-id=slice-client-id",
      "tayt.auth.google.client-secret=slice-client-secret",
      "tayt.public-base-url=http://localhost:8080"
    })
@ContextConfiguration(initializers = ServerAuthOidcStub.Initializer.class)
final class ServerAuthFlowTest {
  @MockitoBean private AdminAuthRepository adminAuthRepository;
  @MockitoBean private UserAccountRepository userAccountRepository;

  private final ServerAuthOidcStub oidcStub;
  private final String baseUrl;
  private final RestTestClient publicClient;
  private final OpenApiContractValidator contractValidator =
      OpenApiContractValidator.fromDefaultClasspath();
  private final UuidGenerator uuidGenerator = UuidGenerator.system();

  @Autowired
  ServerAuthFlowTest(@LocalServerPort int serverPort, ServerAuthOidcStub oidcStub) {
    this.oidcStub = oidcStub;
    this.baseUrl = "http://localhost:" + serverPort;
    this.publicClient = RestTestClient.bindToServer().baseUrl(this.baseUrl).build();
  }

  @BeforeEach
  void resetState() {
    oidcStub.reset();
    reset(adminAuthRepository, userAccountRepository);
  }

  @Test
  void googleOidcSlice_loginCallbackReauthAndLogout_rotatesDeletesAndClearsCookies() {
    var state = new FlowState(uuidGenerator.nextUserId(), uuidGenerator.nextPublicUserId());
    stubFlow(state, false);
    var firstSession = completeLoginFlow("pre-login-xsrf");
    assertSingleAuthCodeFactor(state.sessions());
    assertAuthenticatedSessionAndExtractCsrf(firstSession, state.publicId(), state.userId());

    var reauthSession = completeCallback(initiateLogin(), firstSession + "; XSRF-TOKEN=old-xsrf");
    assertThat(reauthSession).isNotEqualTo(firstSession);
    assertThat(state.sessions()).hasSize(1);
    assertThat(getSession(firstSession).getResponseBodyContent())
        .asString(StandardCharsets.UTF_8)
        .isEqualTo("{\"authenticated\":false,\"googleLoginEnabled\":true}");

    var reauthXsrf =
        assertAuthenticatedSessionAndExtractCsrf(reauthSession, state.publicId(), state.userId());
    logoutAndAssertCleared(reauthSession, reauthXsrf);
  }

  @Test
  void googleCallback_missingMismatchedOrReplayedState_returns401() {
    var state = new FlowState(uuidGenerator.nextUserId(), uuidGenerator.nextPublicUserId());
    stubFlow(state, false);
    var missingCookie = getCallback("/api/auth/callback/google?code=c&state=any-state", null);
    assertThat(missingCookie.getStatus().value()).isEqualTo(401);
    assertThat(missingCookie.getResponseHeaders().get(HttpHeaders.SET_COOKIE)).isNullOrEmpty();
    assertOpenApi("GET", "/api/auth/callback/google", 401, missingCookie);

    var handshake = initiateLogin();
    var mismatched =
        getCallback(
            "/api/auth/callback/google?code=valid-code&state=wrong-state",
            handshake.oauthStateCookiePair());
    assertThat(mismatched.getStatus().value()).isEqualTo(401);
    assertOpenApi("GET", "/api/auth/callback/google", 401, mismatched);

    assertThat(completeCallbackResult(handshake, null).getStatus().value()).isEqualTo(302);
    var replayed =
        getCallback(
            "/api/auth/callback/google?code=valid-code&state=" + handshake.state(),
            handshake.oauthStateCookiePair());
    assertThat(replayed.getStatus().value()).isEqualTo(401);
    assertOpenApi("GET", "/api/auth/callback/google", 401, replayed);
  }

  @Test
  void googleCallback_duplicateParamsOrUpstreamError_returns400() {
    var state = new FlowState(uuidGenerator.nextUserId(), uuidGenerator.nextPublicUserId());
    stubFlow(state, false);
    var handshake = initiateLogin();
    var duplicate =
        getCallback(
            "/api/auth/callback/google?code=a&code=b&state=" + handshake.state(),
            handshake.oauthStateCookiePair());
    assertThat(duplicate.getStatus().value()).isEqualTo(400);
    assertOpenApi("GET", "/api/auth/callback/google", 400, duplicate);

    var upstreamError =
        getCallback(
            "/api/auth/callback/google?error=access_denied&state=" + handshake.state(),
            handshake.oauthStateCookiePair());
    assertThat(upstreamError.getStatus().value()).isEqualTo(400);
    assertClearedOauthState(upstreamError);
    assertOpenApi("GET", "/api/auth/callback/google", 400, upstreamError);
  }

  @Test
  void googleCallback_invalidIdTokenClaimsOrSignature_returns401() {
    var state = new FlowState(uuidGenerator.nextUserId(), uuidGenerator.nextPublicUserId());
    stubFlow(state, false);
    oidcStub.setEmailVerified(false);
    assertCallbackStatus(401);
    oidcStub.reset();

    oidcStub.setUseWrongSigningKey(true);
    assertCallbackStatus(401);
    oidcStub.reset();

    oidcStub.setTamperNonce(true);
    assertCallbackStatus(401);
    oidcStub.reset();

    oidcStub.setAudiences(List.of("slice-client-id", "other-client"), "other-client");
    assertCallbackStatus(401);
  }

  @Test
  void googleCallback_emailCollision_returns409() {
    var state = new FlowState(uuidGenerator.nextUserId(), uuidGenerator.nextPublicUserId());
    stubFlow(state, true);
    var res = completeCallbackResult(initiateLogin(), null);
    assertThat(res.getStatus().value()).isEqualTo(409);
    assertClearedOauthState(res);
    assertOpenApi("GET", "/api/auth/callback/google", 409, res);
  }

  @Test
  void googleCallback_tokenOrJwksUnavailable_returns503AndExpiresOauthState() {
    var state = new FlowState(uuidGenerator.nextUserId(), uuidGenerator.nextPublicUserId());
    stubFlow(state, false);
    oidcStub.setTokenStatus(503);
    var tokenDown = completeCallbackResult(initiateLogin(), null);
    assertThat(tokenDown.getStatus().value()).isEqualTo(503);
    assertClearedOauthState(tokenDown);
    assertOpenApi("GET", "/api/auth/callback/google", 503, tokenDown);

    oidcStub.reset();
    oidcStub.setForceUnseenKeyId(true);
    oidcStub.setJwksStatus(503);
    var jwksDown = completeCallbackResult(initiateLogin(), null);
    assertThat(jwksDown.getStatus().value()).isEqualTo(503);
    assertClearedOauthState(jwksDown);
    assertOpenApi("GET", "/api/auth/callback/google", 503, jwksDown);
  }

  @Test
  void encodedCeremonyPaths_logoutAndCallback_enforceCsrfAndAuth() {
    var encodedLogout =
        publicClient
            .post()
            .uri(URI.create(baseUrl + "/api/auth/%6cogout"))
            .header(HttpHeaders.ORIGIN, "http://localhost:8080")
            .exchange()
            .expectBody()
            .returnResult();
    assertThat(encodedLogout.getStatus().value()).isEqualTo(403);

    var encodedCallback =
        getCallback(URI.create(baseUrl + "/api/auth/callback/%67oogle?code=c&state=s"), null);
    assertThat(encodedCallback.getStatus().value()).isEqualTo(401);
  }

  private void assertCallbackStatus(int expectedStatus) {
    var res = completeCallbackResult(initiateLogin(), null);
    assertThat(res.getStatus().value()).isEqualTo(expectedStatus);
    assertClearedOauthState(res);
    assertOpenApi("GET", "/api/auth/callback/google", expectedStatus, res);
  }

  private String completeLoginFlow(String preLoginXsrf) {
    return completeCallback(initiateLogin(), "XSRF-TOKEN=" + preLoginXsrf);
  }

  private HandshakeCookies initiateLogin() {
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
    assertOpenApi("GET", "/api/auth/login/google", 302, loginResult);
    return new HandshakeCookies(
        requireNonNull(params.getFirst("state")), setCookie.split(";", 2)[0]);
  }

  private String completeCallback(HandshakeCookies handshake, @Nullable String extraCookies) {
    var callbackResult = completeCallbackResult(handshake, extraCookies);
    assertThat(callbackResult.getStatus().value()).isEqualTo(302);
    assertThat(callbackResult.getResponseHeaders().getLocation()).isEqualTo(URI.create("/"));
    assertClearedOauthState(callbackResult);
    var setCookies =
        requireNonNull(callbackResult.getResponseHeaders().get(HttpHeaders.SET_COOKIE));
    assertClearedXsrfCookie(setCookies, extraCookies);
    assertOpenApi("GET", "/api/auth/callback/google", 302, callbackResult);
    var sessionCookie =
        setCookies.stream()
            .filter(cookie -> cookie.startsWith("tayt_session="))
            .findFirst()
            .orElseThrow();
    assertThat(sessionCookie).contains("HttpOnly");
    return sessionCookie.split(";", 2)[0];
  }

  private EntityExchangeResult<byte[]> completeCallbackResult(
      HandshakeCookies handshake, @Nullable String extraCookies) {
    var cookies =
        extraCookies == null
            ? handshake.oauthStateCookiePair()
            : handshake.oauthStateCookiePair() + "; " + extraCookies;
    return getCallback(
        "/api/auth/callback/google?code=valid-code&state=" + handshake.state(), cookies);
  }

  private EntityExchangeResult<byte[]> getCallback(String uri, @Nullable String cookieHeader) {
    var spec = publicClient.get().uri(uri);
    if (cookieHeader != null) {
      spec.header(HttpHeaders.COOKIE, cookieHeader);
    }
    return spec.exchange().expectBody().returnResult();
  }

  private EntityExchangeResult<byte[]> getCallback(URI uri, @Nullable String cookieHeader) {
    var spec = publicClient.get().uri(uri);
    if (cookieHeader != null) {
      spec.header(HttpHeaders.COOKIE, cookieHeader);
    }
    return spec.exchange().expectBody().returnResult();
  }

  private EntityExchangeResult<byte[]> getSession(String cookiePair) {
    return publicClient
        .get()
        .uri("/api/auth/session")
        .header(HttpHeaders.COOKIE, cookiePair)
        .exchange()
        .expectBody()
        .returnResult();
  }

  private String assertAuthenticatedSessionAndExtractCsrf(
      String cookiePair, PublicUserId publicId, UserId userId) {
    var sessionResult = getSession(cookiePair);
    var sessionBody = new String(sessionResult.getResponseBodyContent(), StandardCharsets.UTF_8);
    assertThat(sessionResult.getStatus().value()).isEqualTo(200);
    assertThat(sessionBody)
        .contains("\"authenticated\":true", "\"googleLoginEnabled\":true")
        .contains("\"onboardingCompleted\":false", publicId.value().toString())
        .doesNotContain(userId.value().toString());
    assertOpenApi("GET", "/api/auth/session", 200, sessionResult);
    var xsrfCookie =
        requireNonNull(sessionResult.getResponseHeaders().get(HttpHeaders.SET_COOKIE)).stream()
            .filter(cookie -> cookie.startsWith("XSRF-TOKEN="))
            .findFirst()
            .orElseThrow();
    return xsrfCookie.split(";", 2)[0].substring("XSRF-TOKEN=".length());
  }

  private void logoutAndAssertCleared(String cookiePair, String xsrfToken) {
    var logoutResult =
        publicClient
            .post()
            .uri("/api/auth/logout")
            .header(HttpHeaders.COOKIE, cookiePair + "; XSRF-TOKEN=" + xsrfToken)
            .header("X-XSRF-TOKEN", xsrfToken)
            .header(HttpHeaders.ORIGIN, "http://localhost:8080")
            .exchange()
            .expectBody()
            .returnResult();
    assertThat(logoutResult.getStatus().value()).isEqualTo(204);
    var setCookies = requireNonNull(logoutResult.getResponseHeaders().get(HttpHeaders.SET_COOKIE));
    assertThat(setCookies)
        .anySatisfy(cookie -> assertThat(cookie).contains("tayt_session=", "Max-Age=0"))
        .anySatisfy(
            cookie -> assertThat(cookie).contains("XSRF-TOKEN=;", "Expires=Thu, 01 Jan 1970"));
    assertOpenApi("POST", "/api/auth/logout", 204, logoutResult);

    var afterLogout = getSession(cookiePair);
    assertThat(new String(afterLogout.getResponseBodyContent(), StandardCharsets.UTF_8))
        .isEqualTo("{\"authenticated\":false,\"googleLoginEnabled\":true}");
  }

  private static void assertClearedXsrfCookie(
      List<String> setCookies, @Nullable String extraCookies) {
    if (extraCookies == null || !extraCookies.contains("XSRF-TOKEN=")) {
      return;
    }
    assertThat(setCookies)
        .anySatisfy(
            cookie -> assertThat(cookie).contains("XSRF-TOKEN=;", "Expires=Thu, 01 Jan 1970"));
    var preLoginXsrf = extractCookieValue(extraCookies, "XSRF-TOKEN");
    if (preLoginXsrf != null) {
      assertThat(setCookies).noneMatch(cookie -> cookie.contains("XSRF-TOKEN=" + preLoginXsrf));
    }
  }

  private static @Nullable String extractCookieValue(String cookieHeader, String name) {
    var prefix = name + "=";
    for (var part : cookieHeader.split(";")) {
      var trimmed = part.trim();
      if (trimmed.startsWith(prefix)) {
        return trimmed.substring(prefix.length());
      }
    }
    return null;
  }

  private void stubFlow(FlowState state, boolean emailCollision) {
    var issuer = oidcStub.issuerUri().toString();
    var providerId = uuidGenerator.nextEntityId();
    when(adminAuthRepository.resolveEnabledProviderForIssuer("google", issuer))
        .thenReturn(
            new OauthProviderResolution.Resolved(
                new OauthProviderRecord(providerId, "google", issuer, "Google", true)));
    stubHandshakeStore(state.handshakes());
    stubSessionStore(state, emailCollision);
  }

  private void stubHandshakeStore(Map<String, OauthAuthorizationRequestRecord> handshakes) {
    doAnswer(
            invocation -> {
              var key =
                  compositeKey(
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
              compositeKey(
                  invocation.getArgument(0, byte[].class), invocation.getArgument(1, byte[].class));
          return Optional.ofNullable(handshakes.remove(key));
        });
  }

  private void stubSessionStore(FlowState state, boolean emailCollision) {
    when(adminAuthRepository.provisionOrResolveOidcUserAndCreateSession(any()))
        .thenAnswer(invocation -> {
          if (emailCollision) {
            return new OidcProvisionOutcome.EmailAlreadyRegistered();
          }
          var req = invocation.getArgument(0, OidcProvisionRequest.class);
          state
              .sessions()
              .put(
                  req.sessionTokenHashBase64Url(),
                  new UserSessionRecord(
                      state.userId(),
                      state.publicId(),
                      req.createdAt(),
                      req.sessionExpiresAt(),
                      req.factors()));
          return new OidcProvisionOutcome.Provisioned(state.userId(), state.publicId(), false);
        });
    when(adminAuthRepository.findActiveSession(any(), any()))
        .thenAnswer(invocation -> {
          var hashKey = TokenDigests.encodeBase64Url(invocation.getArgument(0, byte[].class));
          return Optional.ofNullable(state.sessions().get(hashKey));
        });
    when(adminAuthRepository.deleteSession(any()))
        .thenAnswer(invocation -> {
          var hashKey = TokenDigests.encodeBase64Url(invocation.getArgument(0, byte[].class));
          return state.sessions().remove(hashKey) != null;
        });
    when(userAccountRepository.findAccountById(state.userId()))
        .thenReturn(
            Optional.of(
                new UserAccountSnapshot(
                    state.userId(),
                    state.publicId(),
                    "Ada Lovelace",
                    "ada@skein.dev",
                    false,
                    false,
                    0,
                    0)));
  }

  private static void assertSingleAuthCodeFactor(Map<String, UserSessionRecord> sessions) {
    assertThat(sessions.values())
        .singleElement()
        .satisfies(session ->
            assertThat(session.factors())
                .extracting(SessionFactorGrant::factor)
                .containsExactly(FactorGrantedAuthority.AUTHORIZATION_CODE_AUTHORITY));
  }

  private static void assertClearedOauthState(EntityExchangeResult<byte[]> result) {
    assertThat(requireNonNull(result.getResponseHeaders().get(HttpHeaders.SET_COOKIE)))
        .anySatisfy(cookie ->
            assertThat(cookie)
                .contains("tayt_oauth_state=", "Max-Age=0", "Path=/api/auth/callback/google"));
  }

  private void assertOpenApi(
      String method, String path, int status, EntityExchangeResult<byte[]> result) {
    contractValidator.assertValidResponse(
        method,
        path,
        status,
        formatContentType(result.getResponseHeaders().getContentType()),
        new String(result.getResponseBodyContent(), StandardCharsets.UTF_8),
        OpenApiContractValidator.headerMap(result.getResponseHeaders().headerSet()));
  }

  private static String compositeKey(byte[] stateHash, byte[] bindingHash) {
    return TokenDigests.encodeBase64Url(stateHash)
        + ":"
        + TokenDigests.encodeBase64Url(bindingHash);
  }

  private static @Nullable String formatContentType(@Nullable MediaType mediaType) {
    return mediaType == null ? null : mediaType.toString();
  }

  private record HandshakeCookies(String state, String oauthStateCookiePair) {}

  private record FlowState(
      UserId userId,
      PublicUserId publicId,
      Map<String, OauthAuthorizationRequestRecord> handshakes,
      Map<String, UserSessionRecord> sessions) {
    FlowState(UserId userId, PublicUserId publicId) {
      this(userId, publicId, new ConcurrentHashMap<>(), new ConcurrentHashMap<>());
    }
  }
}
