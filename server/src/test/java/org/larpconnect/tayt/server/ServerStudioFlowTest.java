package org.larpconnect.tayt.server;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.google.common.collect.ImmutableList;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.auth.UserSessionRecord;
import org.larpconnect.tayt.database.studio.CreateStudioOutcome;
import org.larpconnect.tayt.database.studio.InstanceAdminRepository;
import org.larpconnect.tayt.database.studio.StudioPageResult;
import org.larpconnect.tayt.database.studio.StudioRecord;
import org.larpconnect.tayt.database.studio.StudioRepository;
import org.larpconnect.tayt.database.user.UserAccountRepository;
import org.larpconnect.tayt.database.user.UserAccountSnapshot;
import org.larpconnect.tayt.server.studio.StudioRequestBulkhead;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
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
      "tayt.studios.registration.mode=SELF_SERVE",
      "tayt.studios.registration.max-owned-studios-per-user=2"
    })
final class ServerStudioFlowTest {
  private static final String SESSION_TOKEN = "server-studio-flow-session";
  private static final String SESSION_COOKIE = "tayt_session=" + SESSION_TOKEN;
  private static final Instant CREATED_AT = Instant.parse("2026-12-29T01:00:00Z");
  private static final OpenApiContractValidator contractValidator =
      OpenApiContractValidator.fromDefaultClasspath();

  @MockitoBean private AdminAuthRepository adminAuthRepository;
  @MockitoBean private UserAccountRepository userAccountRepository;
  @MockitoBean private StudioRepository studioRepository;
  @MockitoBean private StudioRequestBulkhead studioRequestBulkhead;
  @MockitoBean private InstanceAdminRepository instanceAdminRepository;

  private final UuidGenerator uuidGenerator = UuidGenerator.system();
  private final RestTestClient publicClient;

  @Autowired
  ServerStudioFlowTest(@LocalServerPort int serverPort) {
    this.publicClient =
        RestTestClient.bindToServer().baseUrl("http://localhost:" + serverPort).build();
  }

  @BeforeEach
  void resetMocks() {
    reset(
        adminAuthRepository,
        userAccountRepository,
        studioRepository,
        studioRequestBulkhead,
        instanceAdminRepository);
  }

  @Test
  void studioEndpoints_unauthenticatedRequests_returnOpenApiValid401() {
    assertOpenApi(
        "GET",
        "/api/v1/studios",
        401,
        publicClient.get().uri("/api/v1/studios").exchange().expectBody().returnResult());
    assertOpenApi(
        "GET",
        "/api/v1/studios/emerald-troupe",
        401,
        publicClient
            .get()
            .uri("/api/v1/studios/emerald-troupe")
            .exchange()
            .expectBody()
            .returnResult());
  }

  @Test
  void createStudio_missingCsrfCrossOriginOrNonJson_returnsOpenApiValid403And415() {
    var userId = uuidGenerator.nextUserId();
    var publicId = uuidGenerator.nextPublicUserId();
    stubActiveSession(userId, publicId);
    var payload = "{\"displayName\":\"Emerald Troupe\",\"alias\":\"emerald-troupe\"}";

    var missingCsrf =
        publicClient
            .post()
            .uri("/api/v1/studios")
            .header(HttpHeaders.COOKIE, SESSION_COOKIE)
            .header(HttpHeaders.ORIGIN, "http://localhost:8080")
            .header("Sec-Fetch-Site", "same-origin")
            .contentType(MediaType.APPLICATION_JSON)
            .body(payload)
            .exchange()
            .expectBody()
            .returnResult();
    assertOpenApi("POST", "/api/v1/studios", 403, missingCsrf);

    var xsrfToken = fetchXsrfToken();
    var crossOrigin =
        publicClient
            .post()
            .uri("/api/v1/studios")
            .header(HttpHeaders.COOKIE, SESSION_COOKIE + "; XSRF-TOKEN=" + xsrfToken)
            .header("X-XSRF-TOKEN", xsrfToken)
            .header(HttpHeaders.ORIGIN, "https://evil.example")
            .contentType(MediaType.APPLICATION_JSON)
            .body(payload)
            .exchange()
            .expectBody()
            .returnResult();
    assertOpenApi("POST", "/api/v1/studios", 403, crossOrigin);

    var nonJson =
        publicClient
            .post()
            .uri("/api/v1/studios")
            .header(HttpHeaders.COOKIE, SESSION_COOKIE + "; XSRF-TOKEN=" + xsrfToken)
            .header("X-XSRF-TOKEN", xsrfToken)
            .header(HttpHeaders.ORIGIN, "http://localhost:8080")
            .header("Sec-Fetch-Site", "same-origin")
            .contentType(MediaType.TEXT_PLAIN)
            .body("plain text")
            .exchange()
            .expectBody()
            .returnResult();
    assertOpenApi("POST", "/api/v1/studios", 415, nonJson);
    verify(studioRepository, never()).createStudio(any());
  }

  @Test
  void authSession_instanceAdminAndRegularUser_projectsStudioRegistrationPolicy() {
    var userId = uuidGenerator.nextUserId();
    var publicId = uuidGenerator.nextPublicUserId();
    stubActiveSession(userId, publicId);

    when(userAccountRepository.findAccountById(userId))
        .thenReturn(
            Optional.of(
                new UserAccountSnapshot(
                    userId, publicId, "Rowan Vale", "rowan@example.org", true, false, 1, 0)))
        .thenReturn(
            Optional.of(
                new UserAccountSnapshot(
                    userId, publicId, "Rowan Vale", "rowan@example.org", true, false, 2, 0)))
        .thenReturn(
            Optional.of(
                new UserAccountSnapshot(
                    userId, publicId, "Ops Admin", "ops@example.org", false, true, 5, 0)));

    var withinQuota =
        assertOpenApi("GET", "/api/auth/session", 200, getAuthenticated("/api/auth/session"));
    assertThat(withinQuota)
        .contains("\"instanceAdmin\":false")
        .contains("\"mode\":\"SELF_SERVE\"")
        .contains("\"maxOwnedStudiosPerUser\":2")
        .contains("\"ownedStudioCount\":1")
        .contains("\"canCreateStudio\":true")
        .contains("\"maxOpenRequestsPerUser\":1")
        .contains("\"openRequestCount\":0")
        .contains("\"canRequestStudio\":false");

    var atQuota =
        assertOpenApi("GET", "/api/auth/session", 200, getAuthenticated("/api/auth/session"));
    assertThat(atQuota).contains("\"ownedStudioCount\":2").contains("\"canCreateStudio\":false");

    var adminSession =
        assertOpenApi("GET", "/api/auth/session", 200, getAuthenticated("/api/auth/session"));
    assertThat(adminSession)
        .contains("\"instanceAdmin\":true")
        .contains("\"ownedStudioCount\":5")
        .contains("\"canCreateStudio\":true")
        .contains("\"canRequestStudio\":false");
  }

  @Test
  void createStudio_successDelegationAndPolicyRejections_returnOpenApiValidResponses() {
    var userId = uuidGenerator.nextUserId();
    var publicId = uuidGenerator.nextPublicUserId();
    stubActiveSession(userId, publicId);
    var studio = sampleStudio(true, Optional.of("Pacific Northwest larps"));
    var delegated = sampleStudio(false, Optional.empty());

    when(studioRepository.createStudio(any()))
        .thenReturn(new CreateStudioOutcome.Created(studio, Optional.empty()))
        .thenReturn(new CreateStudioOutcome.Created(delegated, Optional.empty()))
        .thenReturn(new CreateStudioOutcome.RegistrationRestricted())
        .thenReturn(new CreateStudioOutcome.OnboardingRequired())
        .thenReturn(new CreateStudioOutcome.OwnerEmailForbidden())
        .thenReturn(new CreateStudioOutcome.OwnerEmailNotFound())
        .thenReturn(new CreateStudioOutcome.QuotaExceeded(2, 2))
        .thenReturn(new CreateStudioOutcome.AliasAlreadyExists())
        .thenReturn(new CreateStudioOutcome.ActorNotFound());

    var createdRes =
        postSameOrigin(
            "/api/v1/studios",
            "{\"displayName\":\"Emerald Troupe\",\"alias\":\"emerald-troupe\","
                + "\"description\":\"Pacific Northwest larps\"}");
    var createdBody = assertOpenApi("POST", "/api/v1/studios", 201, createdRes);
    assertThat(createdRes.getResponseHeaders().getLocation())
        .hasToString("/api/v1/studios/" + studio.publicId().value());
    assertThat(createdBody)
        .contains("\"name\":\"studios/" + studio.publicId().value() + "\"")
        .contains("\"alias\":\"emerald-troupe\"")
        .contains("\"viewerIsStudioAdmin\":true")
        .doesNotContain(studio.id().value().toString());

    var delegatedRes =
        postSameOrigin(
            "/api/v1/studios",
            "{\"displayName\":\"Emerald Troupe\",\"alias\":\"emerald-troupe\","
                + "\"ownerEmail\":\"director@example.org\"}");
    var delegatedBody = assertOpenApi("POST", "/api/v1/studios", 201, delegatedRes);
    assertThat(delegatedBody).contains("\"viewerIsStudioAdmin\":false");

    var payload = "{\"displayName\":\"Emerald Troupe\",\"alias\":\"emerald-troupe\"}";
    assertOpenApi("POST", "/api/v1/studios", 403, postSameOrigin("/api/v1/studios", payload));
    assertOpenApi("POST", "/api/v1/studios", 403, postSameOrigin("/api/v1/studios", payload));
    assertOpenApi("POST", "/api/v1/studios", 403, postSameOrigin("/api/v1/studios", payload));
    assertOpenApi("POST", "/api/v1/studios", 404, postSameOrigin("/api/v1/studios", payload));
    assertOpenApi("POST", "/api/v1/studios", 409, postSameOrigin("/api/v1/studios", payload));
    assertOpenApi("POST", "/api/v1/studios", 409, postSameOrigin("/api/v1/studios", payload));

    var actorMissing = postSameOrigin("/api/v1/studios", payload);
    assertOpenApi("POST", "/api/v1/studios", 401, actorMissing);
    assertThat(actorMissing.getResponseHeaders().get(HttpHeaders.SET_COOKIE))
        .anySatisfy(cookie -> assertThat(cookie).contains("tayt_session=", "Max-Age=0"));
  }

  @Test
  void listAndGetStudios_dualPublicIdAndAliasResolution_conformToOpenApi() {
    var userId = uuidGenerator.nextUserId();
    var publicId = uuidGenerator.nextPublicUserId();
    stubActiveSession(userId, publicId);
    var studio = sampleStudio(true, Optional.of("Parlor games"));

    when(studioRepository.listStudios(userId, true, 20, null))
        .thenReturn(new StudioPageResult.Page(ImmutableList.of(studio), Optional.of("cursor-2")));
    when(studioRepository.listStudios(userId, false, 20, "bad-token"))
        .thenReturn(new StudioPageResult.InvalidPageToken());
    when(studioRepository.findStudioByPublicId(userId, studio.publicId()))
        .thenReturn(Optional.of(studio));
    when(studioRepository.findStudioByAlias(userId, studio.alias()))
        .thenReturn(Optional.of(studio));
    when(studioRepository.findStudioByAlias(userId, StudioAlias.parse("missing-troupe")))
        .thenReturn(Optional.empty());

    var listBody =
        assertOpenApi("GET", "/api/v1/studios", 200, getAuthenticated("/api/v1/studios?mine=true"));
    assertThat(listBody)
        .contains("\"name\":\"studios/" + studio.publicId().value() + "\"")
        .contains("\"nextPageToken\":\"cursor-2\"");
    assertOpenApi(
        "GET", "/api/v1/studios", 400, getAuthenticated("/api/v1/studios?pageToken=bad-token"));

    var byUuidPath = "/api/v1/studios/" + studio.publicId().value();
    var byAliasPath = "/api/v1/studios/" + studio.alias().value();
    var byUuidBody = assertOpenApi("GET", byUuidPath, 200, getAuthenticated(byUuidPath));
    var byAliasBody = assertOpenApi("GET", byAliasPath, 200, getAuthenticated(byAliasPath));
    assertThat(byAliasBody).isEqualTo(byUuidBody);

    assertOpenApi(
        "GET",
        "/api/v1/studios/missing-troupe",
        404,
        getAuthenticated("/api/v1/studios/missing-troupe"));
    var internalV7Path = "/api/v1/studios/" + studio.id().value();
    assertOpenApi("GET", internalV7Path, 400, getAuthenticated(internalV7Path));
  }

  @Test
  void createStudioRequest_selfServeMode_shortCircuitsBeforeBulkheadWithOpenApi403() {
    var userId = uuidGenerator.nextUserId();
    stubActiveSession(userId, uuidGenerator.nextPublicUserId());

    var body =
        assertOpenApi(
            "POST",
            "/api/v1/studioRequests",
            403,
            postSameOrigin(
                "/api/v1/studioRequests",
                "{\"displayName\":\"Emerald Troupe\",\"alias\":\"emerald-troupe\"}"));
    assertThat(body)
        .contains("Studio approval requests are not enabled in the current registration mode.");
    verifyNoInteractions(studioRequestBulkhead);
  }

  private StudioRecord sampleStudio(boolean viewerIsAdmin, Optional<String> description) {
    return new StudioRecord(
        uuidGenerator.nextStudioId(),
        uuidGenerator.nextPublicStudioId(),
        StudioAlias.parse("emerald-troupe"),
        "Emerald Troupe",
        description,
        viewerIsAdmin,
        CREATED_AT,
        CREATED_AT);
  }

  private EntityExchangeResult<byte[]> getAuthenticated(String uri) {
    return publicClient
        .get()
        .uri(uri)
        .header(HttpHeaders.COOKIE, SESSION_COOKIE)
        .exchange()
        .expectBody()
        .returnResult();
  }

  private EntityExchangeResult<byte[]> postSameOrigin(String uri, String body) {
    var xsrfToken = fetchXsrfToken();
    return publicClient
        .post()
        .uri(uri)
        .header(HttpHeaders.COOKIE, SESSION_COOKIE + "; XSRF-TOKEN=" + xsrfToken)
        .header("X-XSRF-TOKEN", xsrfToken)
        .header(HttpHeaders.ORIGIN, "http://localhost:8080")
        .header("Sec-Fetch-Site", "same-origin")
        .contentType(MediaType.APPLICATION_JSON)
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
        cookies.stream()
            .filter(cookie -> cookie.startsWith("XSRF-TOKEN="))
            .findFirst()
            .orElseThrow();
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

  private static String readUtf8(byte @Nullable [] bytes) {
    return bytes == null ? "" : new String(bytes, StandardCharsets.UTF_8);
  }

  private static @Nullable String formatContentType(@Nullable MediaType mediaType) {
    return mediaType == null ? null : mediaType.toString();
  }
}
