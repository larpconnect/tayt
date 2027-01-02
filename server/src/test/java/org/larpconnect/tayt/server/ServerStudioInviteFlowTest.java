package org.larpconnect.tayt.server;

import static java.util.Arrays.deepToString;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.google.common.collect.ImmutableList;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.crypto.OpaqueTokenGenerator;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioInviteId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.auth.UserSessionRecord;
import org.larpconnect.tayt.database.studio.CreateStudioInviteOutcome;
import org.larpconnect.tayt.database.studio.CreateStudioOutcome;
import org.larpconnect.tayt.database.studio.InspectStudioInviteOutcome;
import org.larpconnect.tayt.database.studio.InstanceAdminRepository;
import org.larpconnect.tayt.database.studio.RevokeStudioInviteOutcome;
import org.larpconnect.tayt.database.studio.StudioInvitePageResult;
import org.larpconnect.tayt.database.studio.StudioInviteRecord;
import org.larpconnect.tayt.database.studio.StudioInviteRepository;
import org.larpconnect.tayt.database.studio.StudioInviteState;
import org.larpconnect.tayt.database.studio.StudioRecord;
import org.larpconnect.tayt.database.studio.StudioRepository;
import org.larpconnect.tayt.database.user.UserAccountRepository;
import org.larpconnect.tayt.database.user.UserAccountSnapshot;
import org.larpconnect.tayt.server.studio.DefaultStudioInviteService;
import org.larpconnect.tayt.server.studio.DefaultStudioService;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {
      "management.server.port=0",
      "tayt.public-base-url=http://localhost:8080",
      "tayt.studios.registration.mode=INVITE_ONLY",
      "tayt.studios.registration.invite-ttl=7d",
      "tayt.studios.registration.max-owned-studios-per-user=2"
    })
final class ServerStudioInviteFlowTest {
  private static final String SESSION_TOKEN = "server-studio-invite-flow-session";
  private static final String SESSION_COOKIE = "tayt_session=" + SESSION_TOKEN;
  private static final Instant CREATED_AT = Instant.parse("2026-12-29T01:00:00Z");
  private static final Instant EXPIRES_AT = Instant.parse("2027-01-05T01:00:00Z");
  private static final Pattern INVITE_TOKEN_JSON =
      Pattern.compile("\"inviteToken\":\"([A-Za-z0-9_-]{43})\"");
  private static final OpenApiContractValidator contractValidator =
      OpenApiContractValidator.fromDefaultClasspath();

  @MockitoBean private AdminAuthRepository adminAuthRepository;
  @MockitoBean private UserAccountRepository userAccountRepository;
  @MockitoBean private StudioRepository studioRepository;
  @MockitoBean private StudioInviteRepository studioInviteRepository;
  @MockitoBean private InstanceAdminRepository instanceAdminRepository;

  private final UuidGenerator uuidGenerator = UuidGenerator.system();
  private final RestTestClient publicClient;
  private ListAppender<ILoggingEvent> inviteLogAppender = new ListAppender<>();
  private ListAppender<ILoggingEvent> studioLogAppender = new ListAppender<>();

  @Autowired
  ServerStudioInviteFlowTest(@LocalServerPort int serverPort) {
    this.publicClient =
        RestTestClient.bindToServer().baseUrl("http://localhost:" + serverPort).build();
  }

  @BeforeEach
  void setUp() {
    reset(
        adminAuthRepository,
        userAccountRepository,
        studioRepository,
        studioInviteRepository,
        instanceAdminRepository);
    inviteLogAppender = attachAppender(DefaultStudioInviteService.class);
    studioLogAppender = attachAppender(DefaultStudioService.class);
  }

  @AfterEach
  void tearDown() {
    detachAppender(DefaultStudioInviteService.class, inviteLogAppender);
    detachAppender(DefaultStudioService.class, studioLogAppender);
  }

  @Test
  void authSession_inviteOnlyMode_exposesModeAdminCapabilityAndNaturalOwnedStudioCount() {
    var userId = uuidGenerator.nextUserId();
    var publicId = uuidGenerator.nextPublicUserId();
    stubActiveSession(userId, publicId);
    when(userAccountRepository.findAccountById(userId))
        .thenReturn(
            Optional.of(
                new UserAccountSnapshot(
                    userId, publicId, "Rowan Vale", "rowan@example.org", true, false, 0, 0)))
        .thenReturn(
            Optional.of(
                new UserAccountSnapshot(
                    userId, publicId, "Rowan Vale", "rowan@example.org", true, false, 1, 0)))
        .thenReturn(
            Optional.of(
                new UserAccountSnapshot(
                    userId, publicId, "Ops Admin", "ops@example.org", false, true, 5, 0)));

    assertThat(assertGet("/api/auth/session", "/api/auth/session", 200))
        .contains(
            "\"mode\":\"INVITE_ONLY\"",
            "\"ownedStudioCount\":0",
            "\"canCreateStudio\":false",
            "\"canRequestStudio\":false");
    assertThat(assertGet("/api/auth/session", "/api/auth/session", 200))
        .contains(
            "\"mode\":\"INVITE_ONLY\"", "\"ownedStudioCount\":1", "\"canCreateStudio\":false");
    assertThat(assertGet("/api/auth/session", "/api/auth/session", 200))
        .contains("\"mode\":\"INVITE_ONLY\"", "\"instanceAdmin\":true", "\"canCreateStudio\":true");
  }

  @Test
  void studioInviteEndpoints_unauthenticatedCsrfOrNonJson_returnOpenApiValidErrors() {
    var userId = uuidGenerator.nextUserId();
    final var revokePath =
        "/api/v1/studioInvites/" + uuidGenerator.nextStudioInviteId().value() + ":revoke";
    stubActiveSession(userId, uuidGenerator.nextPublicUserId());

    assertOpenApi(
        "GET",
        "/api/v1/studioInvites",
        401,
        publicClient.get().uri("/api/v1/studioInvites").exchange().expectBody().returnResult());
    assertOpenApi(
        "POST", "/api/v1/studioInvites", 403, postWithoutCsrf("/api/v1/studioInvites", "{}"));
    assertOpenApi(
        "POST",
        "/api/v1/studioInvites:inspect",
        403,
        postWithoutCsrf("/api/v1/studioInvites:inspect", "{\"inviteToken\":\"abc\"}"));
    assertOpenApi("POST", revokePath, 403, postWithoutCsrf(revokePath, "{}"));

    var xsrf = fetchXsrfToken();
    assertOpenApi("POST", "/api/v1/studioInvites", 415, postPlain("/api/v1/studioInvites", xsrf));
    assertOpenApi(
        "POST",
        "/api/v1/studioInvites:inspect",
        415,
        postPlain("/api/v1/studioInvites:inspect", xsrf));
    assertOpenApi("POST", revokePath, 415, postPlain(revokePath, xsrf));
    verifyNoInteractions(studioInviteRepository);
  }

  @Test
  void studioInviteMintAndList_adminAndErrors_conformToOpenApiAndNeverLeakSecrets() {
    var userId = uuidGenerator.nextUserId();
    var inviteId = uuidGenerator.nextStudioInviteId();
    var studioPublicId = uuidGenerator.nextPublicStudioId();
    var active = sampleInvite(inviteId, StudioInviteState.ACTIVE, null, null);
    var redeemed =
        sampleInvite(
            uuidGenerator.nextStudioInviteId(),
            StudioInviteState.REDEEMED,
            studioPublicId,
            StudioAlias.parse("emerald-troupe"));
    stubActiveSession(userId, uuidGenerator.nextPublicUserId());

    when(studioInviteRepository.createInvite(any()))
        .thenReturn(new CreateStudioInviteOutcome.Created(active))
        .thenReturn(new CreateStudioInviteOutcome.Forbidden());
    when(studioInviteRepository.listInvites(eq(userId), eq(10), eq(Optional.empty()), any()))
        .thenReturn(
            new StudioInvitePageResult.Page(ImmutableList.of(redeemed), Optional.of("cursor-2")))
        .thenReturn(new StudioInvitePageResult.Forbidden());
    when(studioInviteRepository.listInvites(eq(userId), eq(20), eq(Optional.of("bad")), any()))
        .thenReturn(new StudioInvitePageResult.InvalidPageToken());

    var createdRes =
        postSameOrigin(
            "/api/v1/studioInvites",
            "{\"restrictedEmail\":\"gm@example.org\",\"label\":\"Spring cohort\"}");
    var createdBody = assertOpenApi("POST", "/api/v1/studioInvites", 201, createdRes);
    assertThat(createdRes.getResponseHeaders().getLocation())
        .hasToString("/api/v1/studioInvites/" + inviteId.value());
    assertThat(createdRes.getResponseHeaders().getCacheControl()).contains("no-store");
    var matcher = INVITE_TOKEN_JSON.matcher(createdBody);
    assertThat(matcher.find()).isTrue();
    var mintedRawToken = matcher.group(1);
    var mintedHash = TokenDigests.sha256Base64Url(mintedRawToken);
    assertNoSecretsLogged(
        inviteLogAppender, mintedRawToken, mintedHash, "gm@example.org", "Spring cohort");

    assertPost("/api/v1/studioInvites", "{}", 403);
    assertThat(assertGet("/api/v1/studioInvites", "/api/v1/studioInvites?pageSize=10", 200))
        .contains("\"state\":\"REDEEMED\"")
        .contains("\"redeemedStudio\":\"studios/" + studioPublicId.value() + "\"")
        .contains("\"redeemedStudioAlias\":\"emerald-troupe\"")
        .doesNotContain(mintedRawToken, mintedHash);
    assertGet("/api/v1/studioInvites", "/api/v1/studioInvites?pageSize=10", 403);
    assertGet("/api/v1/studioInvites", "/api/v1/studioInvites?pageToken=bad", 400);
  }

  @Test
  void studioInviteRevoke_allStatuses_conformToOpenApi() {
    var userId = uuidGenerator.nextUserId();
    var inviteId = uuidGenerator.nextStudioInviteId();
    var revoked = sampleInvite(inviteId, StudioInviteState.REVOKED, null, null);
    stubActiveSession(userId, uuidGenerator.nextPublicUserId());
    when(studioInviteRepository.revokeInvite(eq(userId), eq(inviteId), any()))
        .thenReturn(new RevokeStudioInviteOutcome.Revoked(revoked))
        .thenReturn(new RevokeStudioInviteOutcome.Forbidden())
        .thenReturn(new RevokeStudioInviteOutcome.NotFound())
        .thenReturn(new RevokeStudioInviteOutcome.AlreadyRedeemed());

    var revokePath = "/api/v1/studioInvites/" + inviteId.value() + ":revoke";
    assertThat(assertPost(revokePath, "{}", 200)).contains("\"state\":\"REVOKED\"");
    assertPost(revokePath, "{}", 403);
    assertPost(revokePath, "{}", 404);
    assertPost(revokePath, "{}", 409);
    var badPath = "/api/v1/studioInvites/" + uuidGenerator.nextPublicUserId().value() + ":revoke";
    assertPost(badPath, "{}", 400);
  }

  @Test
  void inspectStudioInvite_malformedAndCanonicalTokens_conformToOpenApiAndNeverLeakPii() {
    var userId = uuidGenerator.nextUserId();
    final var rawToken = OpaqueTokenGenerator.system().nextToken();
    final var tokenHash = TokenDigests.sha256Base64Url(rawToken);
    stubActiveSession(userId, uuidGenerator.nextPublicUserId());

    var malformed =
        assertPost("/api/v1/studioInvites:inspect", "{\"inviteToken\":\"not-a-valid-token\"}", 200);
    assertThat(malformed).isEqualTo("{\"status\":\"INVALID_TOKEN\"}");
    verifyNoInteractions(studioInviteRepository);

    when(studioInviteRepository.inspectInvite(eq(userId), eq(tokenHash), any()))
        .thenReturn(new InspectStudioInviteOutcome.Usable(EXPIRES_AT))
        .thenReturn(new InspectStudioInviteOutcome.EmailMismatch())
        .thenReturn(new InspectStudioInviteOutcome.Expired())
        .thenReturn(new InspectStudioInviteOutcome.AlreadyRedeemed())
        .thenReturn(new InspectStudioInviteOutcome.Revoked())
        .thenReturn(new InspectStudioInviteOutcome.InvalidToken());

    var payload = "{\"inviteToken\":\"" + rawToken + "\"}";
    assertThat(assertPost("/api/v1/studioInvites:inspect", payload, 200))
        .contains("\"status\":\"USABLE\"", "\"expireTime\":\"2027-01-05T01:00:00Z\"")
        .doesNotContain("restrictedEmail", "label");
    for (var status :
        ImmutableList.of(
            "EMAIL_MISMATCH", "EXPIRED", "ALREADY_REDEEMED", "REVOKED", "INVALID_TOKEN")) {
      assertThat(assertPost("/api/v1/studioInvites:inspect", payload, 200))
          .isEqualTo("{\"status\":\"" + status + "\"}");
    }
    assertNoSecretsLogged(inviteLogAppender, rawToken, tokenHash);
  }

  @Test
  void createStudio_inviteOnlyPolicyAndInviteRedemption_conformToOpenApiAndNeverLeakToken() {
    var userId = uuidGenerator.nextUserId();
    var inviteId = uuidGenerator.nextStudioInviteId();
    final var rawToken = OpaqueTokenGenerator.system().nextToken();
    final var tokenHash = TokenDigests.sha256Base64Url(rawToken);
    var studio = sampleStudio();
    stubActiveSession(userId, uuidGenerator.nextPublicUserId());

    when(studioRepository.createStudio(any()))
        .thenReturn(new CreateStudioOutcome.RegistrationRestricted())
        .thenReturn(new CreateStudioOutcome.Created(studio, Optional.of(inviteId)))
        .thenReturn(new CreateStudioOutcome.InviteNotFound())
        .thenReturn(new CreateStudioOutcome.InviteEmailMismatch())
        .thenReturn(new CreateStudioOutcome.InviteAlreadyRedeemed())
        .thenReturn(new CreateStudioOutcome.InviteRevoked())
        .thenReturn(new CreateStudioOutcome.InviteExpired());

    var basePayload = "{\"displayName\":\"Emerald Troupe\",\"alias\":\"emerald-troupe\"}";
    assertThat(assertPost("/api/v1/studios", basePayload, 403))
        .contains("Studio creation currently requires an invitation.");
    assertPost(
        "/api/v1/studios",
        "{\"displayName\":\"Emerald Troupe\",\"alias\":\"emerald-troupe\","
            + "\"ownerEmail\":\"director@example.org\",\"inviteToken\":\""
            + rawToken
            + "\"}",
        400);

    var invitePayload =
        "{\"displayName\":\"Emerald Troupe\",\"alias\":\"emerald-troupe\",\"inviteToken\":\""
            + rawToken
            + "\"}";
    assertPost("/api/v1/studios", invitePayload, 201);
    verify(studioRepository)
        .createStudio(
            argThat(cmd -> cmd.inviteTokenHashBase64Url().equals(Optional.of(tokenHash))));
    assertThat(studioLogAppender.list)
        .anySatisfy(e ->
            assertThat(e.getFormattedMessage()).contains("redeemed_invite_id=" + inviteId.value()));

    assertPost("/api/v1/studios", invitePayload, 404);
    assertPost("/api/v1/studios", invitePayload, 403);
    assertPost("/api/v1/studios", invitePayload, 409);
    assertPost("/api/v1/studios", invitePayload, 409);
    assertPost("/api/v1/studios", invitePayload, 409);
    assertNoSecretsLogged(studioLogAppender, rawToken, tokenHash);
  }

  private StudioRecord sampleStudio() {
    return new StudioRecord(
        uuidGenerator.nextStudioId(),
        uuidGenerator.nextPublicStudioId(),
        StudioAlias.parse("emerald-troupe"),
        "Emerald Troupe",
        Optional.empty(),
        true,
        CREATED_AT,
        CREATED_AT);
  }

  private StudioInviteRecord sampleInvite(
      StudioInviteId inviteId,
      StudioInviteState state,
      @Nullable PublicStudioId studioPublicId,
      @Nullable StudioAlias studioAlias) {
    var redeemTime =
        state == StudioInviteState.REDEEMED
            ? Optional.of(CREATED_AT.plusSeconds(60))
            : Optional.<Instant>empty();
    var revokeTime =
        state == StudioInviteState.REVOKED
            ? Optional.of(CREATED_AT.plusSeconds(120))
            : Optional.<Instant>empty();
    return new StudioInviteRecord(
        inviteId,
        state,
        CREATED_AT,
        EXPIRES_AT,
        Optional.of("gm@example.org"),
        Optional.of("Spring cohort"),
        redeemTime,
        revokeTime,
        Optional.ofNullable(studioPublicId),
        Optional.ofNullable(studioAlias));
  }

  private String assertGet(String openApiPath, String uri, int expectedStatus) {
    var res =
        publicClient
            .get()
            .uri(uri)
            .header(HttpHeaders.COOKIE, SESSION_COOKIE)
            .exchange()
            .expectBody()
            .returnResult();
    return assertOpenApi("GET", openApiPath, expectedStatus, res);
  }

  private String assertPost(String path, String body, int expectedStatus) {
    return assertOpenApi("POST", path, expectedStatus, postSameOrigin(path, body));
  }

  private EntityExchangeResult<byte[]> postSameOrigin(String uri, String body) {
    return postWithMediaType(uri, fetchXsrfToken(), MediaType.APPLICATION_JSON, body);
  }

  private EntityExchangeResult<byte[]> postPlain(String uri, String xsrfToken) {
    return postWithMediaType(uri, xsrfToken, MediaType.TEXT_PLAIN, "text");
  }

  private EntityExchangeResult<byte[]> postWithoutCsrf(String uri, String body) {
    return publicClient
        .post()
        .uri(uri)
        .header(HttpHeaders.COOKIE, SESSION_COOKIE)
        .header(HttpHeaders.ORIGIN, "http://localhost:8080")
        .header("Sec-Fetch-Site", "same-origin")
        .contentType(MediaType.APPLICATION_JSON)
        .body(body)
        .exchange()
        .expectBody()
        .returnResult();
  }

  private EntityExchangeResult<byte[]> postWithMediaType(
      String uri, String xsrfToken, MediaType mediaType, String body) {
    return publicClient
        .post()
        .uri(uri)
        .header(HttpHeaders.COOKIE, SESSION_COOKIE + "; XSRF-TOKEN=" + xsrfToken)
        .header("X-XSRF-TOKEN", xsrfToken)
        .header(HttpHeaders.ORIGIN, "http://localhost:8080")
        .header("Sec-Fetch-Site", "same-origin")
        .contentType(mediaType)
        .body(body)
        .exchange()
        .expectBody()
        .returnResult();
  }

  private String fetchXsrfToken() {
    var sessionRes =
        publicClient.get().uri("/api/auth/session").exchange().expectBody().returnResult();
    var cookies = requireNonNull(sessionRes.getResponseHeaders().get(HttpHeaders.SET_COOKIE));
    var xsrfCookie =
        cookies.stream().filter(c -> c.startsWith("XSRF-TOKEN=")).findFirst().orElseThrow();
    return xsrfCookie.split(";", 2)[0].substring("XSRF-TOKEN=".length());
  }

  private void stubActiveSession(UserId userId, PublicUserId publicId) {
    when(adminAuthRepository.findActiveSession(eq(TokenDigests.sha256(SESSION_TOKEN)), any()))
        .thenReturn(
            Optional.of(
                new UserSessionRecord(
                    userId,
                    publicId,
                    Instant.now().minusSeconds(60),
                    Instant.now().plusSeconds(3600),
                    ImmutableList.of())));
  }

  private String assertOpenApi(
      String method, String path, int expectedStatus, EntityExchangeResult<byte[]> result) {
    assertThat(result.getStatus().value()).isEqualTo(expectedStatus);
    var body = readUtf8(result.getResponseBodyContent());
    contractValidator.assertValidResponse(
        method,
        path,
        expectedStatus,
        formatContentType(result.getResponseHeaders().getContentType()),
        body,
        OpenApiContractValidator.headerMap(result.getResponseHeaders().headerSet()));
    return body;
  }

  private static ListAppender<ILoggingEvent> attachAppender(Class<?> target) {
    var appender = new ListAppender<ILoggingEvent>();
    appender.start();
    ((Logger) LoggerFactory.getLogger(target)).addAppender(appender);
    return appender;
  }

  private static void detachAppender(Class<?> target, ListAppender<ILoggingEvent> appender) {
    ((Logger) LoggerFactory.getLogger(target)).detachAppender(appender);
    appender.stop();
  }

  private static void assertNoSecretsLogged(
      ListAppender<ILoggingEvent> appender, String... secrets) {
    assertThat(appender.list)
        .allSatisfy(event -> {
          var message = event.getFormattedMessage();
          var keyValues = String.valueOf(event.getKeyValuePairs());
          var args = deepToString(event.getArgumentArray());
          for (var secret : secrets) {
            assertThat(message).doesNotContain(secret);
            assertThat(keyValues).doesNotContain(secret);
            assertThat(args).doesNotContain(secret);
          }
        });
  }

  private static String readUtf8(byte @Nullable [] bytes) {
    return bytes == null ? "" : new String(bytes, StandardCharsets.UTF_8);
  }

  private static @Nullable String formatContentType(@Nullable MediaType mediaType) {
    return mediaType == null ? null : mediaType.toString();
  }
}
