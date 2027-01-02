package org.larpconnect.tayt.server;

import static java.util.Arrays.deepToString;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.larpconnect.tayt.server.studio.StudioRequestTestFixtures.LANTERN_ALIAS;
import static org.larpconnect.tayt.server.studio.StudioRequestTestFixtures.LANTERN_DISPLAY_NAME;
import static org.larpconnect.tayt.server.studio.StudioRequestTestFixtures.adminRecord;
import static org.larpconnect.tayt.server.studio.StudioRequestTestFixtures.approvedRecord;
import static org.larpconnect.tayt.server.studio.StudioRequestTestFixtures.cancelledRecord;
import static org.larpconnect.tayt.server.studio.StudioRequestTestFixtures.pendingRecord;
import static org.larpconnect.tayt.server.studio.StudioRequestTestFixtures.rejectedRecord;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.google.common.collect.ImmutableList;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.crypto.OpaqueTokenGenerator;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.auth.UserSessionRecord;
import org.larpconnect.tayt.database.studio.ApproveStudioRequestOutcome;
import org.larpconnect.tayt.database.studio.CancelStudioRequestOutcome;
import org.larpconnect.tayt.database.studio.CreateStudioOutcome;
import org.larpconnect.tayt.database.studio.CreateStudioRequestOutcome;
import org.larpconnect.tayt.database.studio.InstanceAdminRepository;
import org.larpconnect.tayt.database.studio.RejectStudioRequestOutcome;
import org.larpconnect.tayt.database.studio.StudioRecord;
import org.larpconnect.tayt.database.studio.StudioRepository;
import org.larpconnect.tayt.database.studio.StudioRequestAdminPageResult;
import org.larpconnect.tayt.database.studio.StudioRequestOwnPageResult;
import org.larpconnect.tayt.database.studio.StudioRequestRepository;
import org.larpconnect.tayt.database.studio.StudioRequestStatus;
import org.larpconnect.tayt.database.user.UserAccountRepository;
import org.larpconnect.tayt.database.user.UserAccountSnapshot;
import org.larpconnect.tayt.server.studio.DefaultStudioRequestService;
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
      "tayt.studios.registration.mode=ADMIN_APPROVAL",
      "tayt.studios.registration.max-owned-studios-per-user=2",
      "tayt.studios.registration.max-open-requests-per-user=1"
    })
final class ServerStudioRequestFlowTest {
  private static final String SESSION_TOKEN = "server-studio-request-flow-session";
  private static final String SESSION_COOKIE = "tayt_session=" + SESSION_TOKEN;
  private static final Instant CREATED_AT = Instant.parse("2026-12-30T01:00:00Z");
  private static final OpenApiContractValidator contractValidator =
      OpenApiContractValidator.fromDefaultClasspath();

  @MockitoBean private AdminAuthRepository adminAuthRepository;
  @MockitoBean private UserAccountRepository userAccountRepository;
  @MockitoBean private StudioRepository studioRepository;
  @MockitoBean private StudioRequestRepository studioRequestRepository;
  @MockitoBean private InstanceAdminRepository instanceAdminRepository;

  private final UuidGenerator uuidGenerator = UuidGenerator.system();
  private final RestTestClient publicClient;
  private ListAppender<ILoggingEvent> requestLogAppender = new ListAppender<>();

  @Autowired
  ServerStudioRequestFlowTest(@LocalServerPort int serverPort) {
    this.publicClient =
        RestTestClient.bindToServer().baseUrl("http://localhost:" + serverPort).build();
  }

  @BeforeEach
  void setUp() {
    reset(
        adminAuthRepository,
        userAccountRepository,
        studioRepository,
        studioRequestRepository,
        instanceAdminRepository);
    requestLogAppender = new ListAppender<>();
    requestLogAppender.start();
    ((Logger) LoggerFactory.getLogger(DefaultStudioRequestService.class))
        .addAppender(requestLogAppender);
  }

  @AfterEach
  void tearDown() {
    ((Logger) LoggerFactory.getLogger(DefaultStudioRequestService.class))
        .detachAppender(requestLogAppender);
    requestLogAppender.stop();
  }

  @Test
  void authSession_adminApprovalMode_exposesOpenRequestLimitsAndCanRequestStudioMatrix() {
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
                    userId, publicId, "Rowan Vale", "rowan@example.org", true, false, 0, 1)))
        .thenReturn(
            Optional.of(
                new UserAccountSnapshot(
                    userId, publicId, "Ops Admin", "ops@example.org", true, true, 0, 0)));

    assertThat(assertGet("/api/auth/session", "/api/auth/session", 200))
        .contains(
            "\"mode\":\"ADMIN_APPROVAL\"",
            "\"maxOwnedStudiosPerUser\":2",
            "\"maxOpenRequestsPerUser\":1",
            "\"openRequestCount\":0",
            "\"canCreateStudio\":false",
            "\"canRequestStudio\":true");
    assertThat(assertGet("/api/auth/session", "/api/auth/session", 200))
        .contains("\"openRequestCount\":1", "\"canRequestStudio\":false");
    assertThat(assertGet("/api/auth/session", "/api/auth/session", 200))
        .contains(
            "\"instanceAdmin\":true", "\"canCreateStudio\":true", "\"canRequestStudio\":false");
  }

  @Test
  void studioRequestEndpoints_unauthenticatedCsrfOrNonJson_failClosedConformingToOpenApi() {
    var userId = uuidGenerator.nextUserId();
    final var reqId = uuidGenerator.nextStudioRequestId().value();
    stubActiveSession(userId, uuidGenerator.nextPublicUserId());

    assertOpenApi(
        "GET",
        "/api/v1/studioRequests",
        401,
        publicClient.get().uri("/api/v1/studioRequests").exchange().expectBody().returnResult());
    assertOpenApi(
        "POST", "/api/v1/studioRequests", 403, postWithoutCsrf("/api/v1/studioRequests", "{}"));
    assertOpenApi(
        "POST",
        "/api/v1/studioRequests/" + reqId + ":cancel",
        403,
        postWithoutCsrf("/api/v1/studioRequests/" + reqId + ":cancel", "{}"));
    assertOpenApi(
        "POST",
        "/api/v1/studioRequests/" + reqId + ":approve",
        403,
        postWithoutCsrf("/api/v1/studioRequests/" + reqId + ":approve", "{}"));
    assertOpenApi(
        "POST",
        "/api/v1/studioRequests/" + reqId + ":reject",
        403,
        postWithoutCsrf("/api/v1/studioRequests/" + reqId + ":reject", "{}"));

    var xsrf = fetchXsrfToken();
    assertOpenApi("POST", "/api/v1/studioRequests", 415, postPlain("/api/v1/studioRequests", xsrf));
    verifyNoInteractions(studioRequestRepository);
  }

  @Test
  void createStudio_inAdminApprovalMode_rejectsUninvitedDirectCreateWith403AndAllowsInvite() {
    var userId = uuidGenerator.nextUserId();
    var inviteId = uuidGenerator.nextStudioInviteId();
    final var rawToken = OpaqueTokenGenerator.system().nextToken();
    var studio =
        new StudioRecord(
            uuidGenerator.nextStudioId(),
            uuidGenerator.nextPublicStudioId(),
            LANTERN_ALIAS,
            LANTERN_DISPLAY_NAME,
            Optional.empty(),
            true,
            CREATED_AT,
            CREATED_AT);
    stubActiveSession(userId, uuidGenerator.nextPublicUserId());
    when(studioRepository.createStudio(any()))
        .thenReturn(new CreateStudioOutcome.ApprovalRequired())
        .thenReturn(new CreateStudioOutcome.Created(studio, Optional.of(inviteId)));

    var uninvitedBody =
        assertPost(
            "/api/v1/studios",
            "{\"displayName\":\"Lantern Guild\",\"alias\":\"lantern-guild\"}",
            403);
    assertThat(uninvitedBody)
        .contains("Direct Studio creation is disabled; submit a Studio approval request instead.");

    var invitedPayload =
        "{\"displayName\":\"Lantern Guild\",\"alias\":\"lantern-guild\",\"inviteToken\":\""
            + rawToken
            + "\"}";
    assertPost("/api/v1/studios", invitedPayload, 201);
  }

  @Test
  void studioRequestSubmission_createdConflictForbiddenAndUnauthorized_conformToOpenApi() {
    var userId = uuidGenerator.nextUserId();
    var requestId = uuidGenerator.nextStudioRequestId();
    stubActiveSession(userId, uuidGenerator.nextPublicUserId());
    var pending =
        pendingRecord(
            requestId,
            CREATED_AT,
            Optional.of("Chamber larps"),
            Optional.of("Seattle monthly runs"));
    when(studioRequestRepository.createRequest(any()))
        .thenReturn(new CreateStudioRequestOutcome.Created(pending))
        .thenReturn(new CreateStudioRequestOutcome.OpenRequestLimitReached(1, 1))
        .thenReturn(new CreateStudioRequestOutcome.RegistrationModeForbidden())
        .thenReturn(new CreateStudioRequestOutcome.ActorNotFound());

    var createPayload =
        "{\"displayName\":\"Lantern Guild\",\"alias\":\"lantern-guild\","
            + "\"description\":\"Chamber larps\",\"requestNote\":\"Seattle monthly runs\"}";
    var createdRes = postSameOrigin("/api/v1/studioRequests", createPayload);
    var createdBody = assertOpenApi("POST", "/api/v1/studioRequests", 201, createdRes);
    assertThat(createdRes.getResponseHeaders().getLocation())
        .hasToString("/api/v1/studioRequests/" + requestId.value());
    assertThat(createdBody)
        .contains("\"name\":\"studioRequests/" + requestId.value() + "\"", "\"state\":\"PENDING\"")
        .doesNotContain("privateRejectionReason", "requesterEmail", "decidedBy");

    assertPost("/api/v1/studioRequests", createPayload, 409);
    assertPost("/api/v1/studioRequests", createPayload, 403);
    assertPost("/api/v1/studioRequests", createPayload, 401);
  }

  @Test
  void listStudioRequests_mineTrueVsAdminQueue_hidesPrivateFieldsOnRequesterReads() {
    var userId = uuidGenerator.nextUserId();
    var requesterPublicId = uuidGenerator.nextPublicUserId();
    var adminPublicId = uuidGenerator.nextPublicUserId();
    var requestId = uuidGenerator.nextStudioRequestId();
    stubActiveSession(userId, requesterPublicId);
    var rejectedOwn =
        rejectedRecord(requestId, CREATED_AT, Optional.of("Please use your full troupe name."));
    var rejectedAdmin =
        adminRecord(
            rejectedOwn, requesterPublicId, adminPublicId, Optional.of("Private moderator note"));

    when(studioRequestRepository.listOwnRequests(
            userId, Optional.of(StudioRequestStatus.REJECTED), 20, Optional.empty()))
        .thenReturn(
            new StudioRequestOwnPageResult.Page(ImmutableList.of(rejectedOwn), Optional.empty()));
    when(studioRequestRepository.listAdminRequests(
            userId, Optional.of(StudioRequestStatus.PENDING), 20, Optional.empty()))
        .thenReturn(
            new StudioRequestAdminPageResult.Page(
                ImmutableList.of(rejectedAdmin), Optional.of("cursor-2")))
        .thenReturn(new StudioRequestAdminPageResult.NotInstanceAdmin());

    var ownListBody =
        assertGet("/api/v1/studioRequests", "/api/v1/studioRequests?mine=true&state=REJECTED", 200);
    assertThat(ownListBody)
        .contains("\"sharedRejectionReason\":\"Please use your full troupe name.\"")
        .doesNotContain(
            "privateRejectionReason",
            "Private moderator note",
            "requesterEmail",
            "decidedBy",
            "ops@example.org");

    var adminListBody =
        assertGet("/api/v1/studioRequests", "/api/v1/studioRequests?state=PENDING", 200);
    assertThat(adminListBody)
        .contains(
            "\"privateRejectionReason\":\"Private moderator note\"",
            "\"requesterEmail\":\"rowan@example.org\"",
            "\"decidedByEmail\":\"ops@example.org\"");
    assertGet("/api/v1/studioRequests", "/api/v1/studioRequests?state=PENDING", 403);
  }

  @Test
  void studioRequestCustomVerbs_cancelApproveAndReject_conformToOpenApiAndRedactPrivateLogs() {
    var userId = uuidGenerator.nextUserId();
    var requesterPublicId = uuidGenerator.nextPublicUserId();
    var adminPublicId = uuidGenerator.nextPublicUserId();
    var requestId = uuidGenerator.nextStudioRequestId();
    var studioPublicId = uuidGenerator.nextPublicStudioId();
    stubActiveSession(userId, requesterPublicId);

    var cancelled = cancelledRecord(requestId, CREATED_AT);
    var approvedAdmin =
        adminRecord(
            approvedRecord(requestId, studioPublicId, CREATED_AT),
            requesterPublicId,
            adminPublicId,
            Optional.empty());
    var rejectedAdmin =
        adminRecord(
            rejectedRecord(requestId, CREATED_AT, Optional.of("Please use your full troupe name.")),
            requesterPublicId,
            adminPublicId,
            Optional.of("Private moderator note"));

    when(studioRequestRepository.cancelRequest(eq(userId), eq(requestId), any()))
        .thenReturn(new CancelStudioRequestOutcome.Cancelled(cancelled))
        .thenReturn(new CancelStudioRequestOutcome.AlreadyTerminal());
    when(studioRequestRepository.approveRequest(any()))
        .thenReturn(new ApproveStudioRequestOutcome.Approved(approvedAdmin))
        .thenReturn(new ApproveStudioRequestOutcome.NotFound());
    when(studioRequestRepository.rejectRequest(any()))
        .thenReturn(new RejectStudioRequestOutcome.Rejected(rejectedAdmin));

    var cancelPath = "/api/v1/studioRequests/" + requestId.value() + ":cancel";
    assertThat(assertPost(cancelPath, "{}", 200)).contains("\"state\":\"CANCELLED\"");
    assertPost(cancelPath, "{}", 409);

    var approvePath = "/api/v1/studioRequests/" + requestId.value() + ":approve";
    assertThat(assertPost(approvePath, "{}", 200))
        .contains(
            "\"state\":\"APPROVED\"",
            "\"approvedStudio\":\"studios/" + studioPublicId.value() + "\"",
            "\"approvedStudioAlias\":\"lantern-guild\"");
    assertPost(approvePath, "{}", 404);

    var rejectPath = "/api/v1/studioRequests/" + requestId.value() + ":reject";
    var rejectBody =
        assertPost(
            rejectPath,
            "{\"sharedReason\":\"Please use your full troupe name.\","
                + "\"privateReason\":\"Private moderator note\"}",
            200);
    assertThat(rejectBody)
        .contains(
            "\"state\":\"REJECTED\"", "\"privateRejectionReason\":\"Private moderator note\"");
    assertNoSecretsLogged("Private moderator note", "Please use your full troupe name.");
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

  private void assertNoSecretsLogged(String... secrets) {
    assertThat(requestLogAppender.list)
        .allSatisfy(event -> {
          var msg = event.getFormattedMessage();
          var kv = String.valueOf(event.getKeyValuePairs());
          var args = deepToString(event.getArgumentArray());
          for (var secret : secrets) {
            assertThat(msg).doesNotContain(secret);
            assertThat(kv).doesNotContain(secret);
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
