package org.larpconnect.tayt.server;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.google.common.collect.ImmutableList;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.api.profile.PronounPresetPageRequest;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.EntityId;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.auth.UserSessionRecord;
import org.larpconnect.tayt.database.user.OnboardingCompletionRecord;
import org.larpconnect.tayt.database.user.OptionalTextMutation;
import org.larpconnect.tayt.database.user.ProfileUpdateCommand;
import org.larpconnect.tayt.database.user.PronounPresetRecord;
import org.larpconnect.tayt.database.user.PronounPresetRepository;
import org.larpconnect.tayt.database.user.UserAccountRepository;
import org.larpconnect.tayt.database.user.UserProfileRecord;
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
    properties = {"management.server.port=0", "tayt.auth.public-base-url=http://localhost:8080"})
final class ServerProfileFlowTest {
  private static final String SESSION_TOKEN = "server-profile-flow-session";
  private static final String SESSION_COOKIE = "tayt_session=" + SESSION_TOKEN;
  private static final Instant COMPLETE_TIME = Instant.parse("2026-12-26T10:00:00Z");
  private static final Instant UPDATE_TIME = Instant.parse("2026-12-26T12:00:00Z");

  @MockitoBean private AdminAuthRepository adminAuthRepository;
  @MockitoBean private UserAccountRepository userAccountRepository;
  @MockitoBean private PronounPresetRepository pronounPresetRepository;

  private final UuidGenerator uuidGenerator = UuidGenerator.system();
  private final String baseUrl;
  private final RestTestClient publicClient;
  private final OpenApiContractValidator contractValidator =
      OpenApiContractValidator.fromDefaultClasspath();

  @Autowired
  ServerProfileFlowTest(@LocalServerPort int serverPort) {
    this.baseUrl = "http://localhost:" + serverPort;
    this.publicClient = RestTestClient.bindToServer().baseUrl(this.baseUrl).build();
  }

  @BeforeEach
  void resetMocks() {
    reset(adminAuthRepository, userAccountRepository, pronounPresetRepository);
  }

  @Test
  void profileAndPresetEndpoints_unauthenticatedAndStaleCookie_returnOpenApiValid401() {
    var missingCookie =
        publicClient.get().uri("/api/v1/users/me/profile").exchange().expectBody().returnResult();
    assertOpenApi("GET", "/api/v1/users/me/profile", 401, missingCookie);
    var missingSetCookies = missingCookie.getResponseHeaders().get(HttpHeaders.SET_COOKIE);
    if (missingSetCookies != null) {
      assertThat(missingSetCookies).noneMatch(cookie -> cookie.startsWith("tayt_session="));
    }

    when(adminAuthRepository.findActiveSession(eq(TokenDigests.sha256("stale")), any()))
        .thenReturn(Optional.empty());
    var staleCookie =
        publicClient
            .get()
            .uri("/api/v1/pronounPresets")
            .header(HttpHeaders.COOKIE, "tayt_session=stale")
            .exchange()
            .expectBody()
            .returnResult();
    assertOpenApi("GET", "/api/v1/pronounPresets", 401, staleCookie);
    assertThat(staleCookie.getResponseHeaders().get(HttpHeaders.SET_COOKIE))
        .anySatisfy(cookie -> assertThat(cookie).contains("tayt_session=", "Max-Age=0"));
  }

  @Test
  void completeOnboarding_firstTimeSameOriginRequest_fallsBackToAdminRepositoryOnce() {
    var userId = uuidGenerator.nextUserId();
    var publicId = uuidGenerator.nextPublicUserId();
    stubActiveSessionAndProfile(userId, publicId);
    var onboarded =
        new UserProfileRecord(
            userId,
            publicId,
            "Rowan Vale",
            Optional.of("she/they"),
            Optional.of("Parlor & Nordic larp.\nHappy to NPC."),
            COMPLETE_TIME);
    var expectedCmd =
        new ProfileUpdateCommand(
            Optional.of("Rowan Vale"),
            new OptionalTextMutation.Set("she/they"),
            new OptionalTextMutation.Set("Parlor & Nordic larp.\nHappy to NPC."));
    when(userAccountRepository.updateProfileForCompletedOnboarding(
            eq(userId), eq(expectedCmd), any()))
        .thenReturn(Optional.empty());
    when(adminAuthRepository.completeOnboarding(eq(userId), eq(expectedCmd), any()))
        .thenReturn(Optional.of(new OnboardingCompletionRecord(onboarded, COMPLETE_TIME)));

    var res =
        postSameOrigin(
            "/api/v1/users/me:completeOnboarding",
            "{\"profile\":{\"displayName\":\"Rowan Vale\",\"pronouns\":\"she/they\","
                + "\"background\":\"Parlor & Nordic larp.\\r\\nHappy to NPC.\"}}");
    var body = assertOpenApi("POST", "/api/v1/users/me:completeOnboarding", 200, res);

    assertThat(body)
        .contains("\"name\":\"users/" + publicId.value() + "/profile\"")
        .doesNotContain(userId.value().toString());
    verify(userAccountRepository)
        .updateProfileForCompletedOnboarding(eq(userId), eq(expectedCmd), any());
    verify(adminAuthRepository).completeOnboarding(eq(userId), eq(expectedCmd), any());
    verify(userAccountRepository, never()).findAccountById(any());
    verify(userAccountRepository, never()).updateProfile(any(), any(), any());
  }

  @Test
  void
      completeOnboarding_postOnboardingReplay_routesOnlyToPrimaryUserRlsAndPreservesCompleteTime() {
    var userId = uuidGenerator.nextUserId();
    var publicId = uuidGenerator.nextPublicUserId();
    stubActiveSessionAndProfile(userId, publicId);
    var replayed =
        new UserProfileRecord(
            userId,
            publicId,
            "Rowan Vale",
            Optional.of("they/them"),
            Optional.empty(),
            UPDATE_TIME);
    var expectedCmd =
        new ProfileUpdateCommand(
            Optional.of("Rowan Vale"),
            new OptionalTextMutation.Set("they/them"),
            new OptionalTextMutation.Clear());
    when(userAccountRepository.updateProfileForCompletedOnboarding(
            eq(userId), eq(expectedCmd), any()))
        .thenReturn(Optional.of(new OnboardingCompletionRecord(replayed, COMPLETE_TIME)));

    var res =
        postSameOrigin(
            "/api/v1/users/me:completeOnboarding",
            "{\"profile\":{\"displayName\":\"Rowan Vale\",\"pronouns\":\"they/them\","
                + "\"background\":\"\"},\"updateMask\":\"displayName,pronouns,background\"}");
    var body = assertOpenApi("POST", "/api/v1/users/me:completeOnboarding", 200, res);

    assertThat(body)
        .contains("\"name\":\"users/" + publicId.value() + "/profile\"")
        .contains("\"updateTime\":\"2026-12-26T12:00:00Z\"")
        .contains("\"completeTime\":\"2026-12-26T10:00:00Z\"")
        .doesNotContain(userId.value().toString());
    verify(userAccountRepository)
        .updateProfileForCompletedOnboarding(eq(userId), eq(expectedCmd), any());
    verify(adminAuthRepository, never()).completeOnboarding(any(), any(), any());
    verify(userAccountRepository, never()).findAccountById(any());
    verify(userAccountRepository, never()).updateProfile(any(), any(), any());
  }

  @Test
  void getAndPatchProfile_sameOriginRequests_routeOnlyToPrimaryUserRepository() {
    var userId = uuidGenerator.nextUserId();
    var publicId = uuidGenerator.nextPublicUserId();
    stubActiveSessionAndProfile(userId, publicId);
    var current =
        new UserProfileRecord(
            userId,
            publicId,
            "Rowan Vale",
            Optional.of("she/they"),
            Optional.of("Bio"),
            COMPLETE_TIME);
    when(userAccountRepository.findProfileById(userId)).thenReturn(Optional.of(current));

    var getMe = getAuthenticated("/api/v1/users/me/profile");
    assertOpenApi("GET", "/api/v1/users/me/profile", 200, getMe);

    var patched =
        new UserProfileRecord(
            userId,
            publicId,
            "Rowan Vale",
            Optional.of("they/them"),
            Optional.empty(),
            UPDATE_TIME);
    var expectedCmd =
        new ProfileUpdateCommand(
            Optional.empty(),
            new OptionalTextMutation.Set("they/them"),
            new OptionalTextMutation.Clear());
    when(userAccountRepository.updateProfile(eq(userId), eq(expectedCmd), any()))
        .thenReturn(Optional.of(patched));

    var patchPath = "/api/v1/users/" + publicId.value() + "/profile";
    var patchRes =
        patchSameOrigin(
            patchPath + "?updateMask=pronouns,background",
            "{\"pronouns\":\"they/them\",\"background\":\"\"}");
    var patchBody = assertOpenApi("PATCH", patchPath, 200, patchRes);

    assertThat(patchBody).contains("\"pronouns\":\"they/them\"").doesNotContain("\"background\"");
    verify(userAccountRepository, never()).findAccountById(any());
    verify(adminAuthRepository, never()).completeOnboarding(any(), any(), any());
  }

  @Test
  void profileEndpoints_crossUserUuidV4_returnOpenApiValid403WithoutMutatingDatabase() {
    var userId = uuidGenerator.nextUserId();
    var ownPublicId = uuidGenerator.nextPublicUserId();
    var otherPublicId = uuidGenerator.nextPublicUserId();
    stubActiveSessionAndProfile(userId, ownPublicId);

    var otherProfilePath = "/api/v1/users/" + otherPublicId.value() + "/profile";
    var otherOnboardingPath = "/api/v1/users/" + otherPublicId.value() + ":completeOnboarding";

    assertOpenApi("GET", otherProfilePath, 403, getAuthenticated(otherProfilePath));
    assertOpenApi(
        "PATCH",
        otherProfilePath,
        403,
        patchSameOrigin(otherProfilePath, "{\"displayName\":\"Tampered\"}"));
    assertOpenApi(
        "POST",
        otherOnboardingPath,
        403,
        postSameOrigin(otherOnboardingPath, "{\"profile\":{\"displayName\":\"Tampered\"}}"));

    verify(userAccountRepository, never()).findAccountById(any());
    verify(userAccountRepository, never()).updateProfile(any(), any(), any());
    verify(userAccountRepository, never()).updateProfileForCompletedOnboarding(any(), any(), any());
    verify(adminAuthRepository, never()).completeOnboarding(any(), any(), any());
  }

  @Test
  void pronounPresetEndpoints_paginatedListAndSingleGet_conformToOpenApi() {
    var userId = uuidGenerator.nextUserId();
    var publicId = uuidGenerator.nextPublicUserId();
    stubActiveSessionAndProfile(userId, publicId);
    var firstId = uuidGenerator.nextEntityId();
    var secondId = uuidGenerator.nextEntityId();
    var thirdId = uuidGenerator.nextEntityId();
    when(pronounPresetRepository.listAll())
        .thenReturn(
            ImmutableList.of(
                new PronounPresetRecord(firstId, "he/him", 1),
                new PronounPresetRecord(secondId, "she/her", 2),
                new PronounPresetRecord(thirdId, "they/them", 3)));

    var nextToken = PronounPresetPageRequest.encodePageToken(2);
    var page1Body =
        assertOpenApi(
            "GET",
            "/api/v1/pronounPresets",
            200,
            getAuthenticated("/api/v1/pronounPresets?pageSize=2"));
    assertThat(page1Body)
        .contains("he/him")
        .contains("she/her")
        .doesNotContain("they/them")
        .contains(nextToken);

    var page2Uri = "/api/v1/pronounPresets?pageSize=2&pageToken=" + nextToken;
    var page2Body = assertOpenApi("GET", "/api/v1/pronounPresets", 200, getAuthenticated(page2Uri));
    assertThat(page2Body).contains("they/them").contains("\"nextPageToken\":\"\"");

    var singlePath = "/api/v1/pronounPresets/" + secondId.value();
    assertOpenApi("GET", singlePath, 200, getAuthenticated(singlePath));

    EntityId missingId = uuidGenerator.nextEntityId();
    var missingPath = "/api/v1/pronounPresets/" + missingId.value();
    assertOpenApi("GET", missingPath, 404, getAuthenticated(missingPath));
  }

  @Test
  void mutatingProfileEndpoints_missingCsrfToken_returnOpenApiValid403WithoutMutatingDatabase() {
    var userId = uuidGenerator.nextUserId();
    var publicId = uuidGenerator.nextPublicUserId();
    stubActiveSessionAndProfile(userId, publicId);

    var patchRes =
        publicClient
            .patch()
            .uri("/api/v1/users/me/profile")
            .header(HttpHeaders.COOKIE, SESSION_COOKIE)
            .header(HttpHeaders.ORIGIN, "http://localhost:8080")
            .header("Sec-Fetch-Site", "same-origin")
            .contentType(MediaType.APPLICATION_JSON)
            .body("{\"displayName\":\"Blocked\"}")
            .exchange()
            .expectBody()
            .returnResult();
    assertOpenApi("PATCH", "/api/v1/users/me/profile", 403, patchRes);

    var postRes =
        publicClient
            .post()
            .uri("/api/v1/users/me:completeOnboarding")
            .header(HttpHeaders.COOKIE, SESSION_COOKIE)
            .header(HttpHeaders.ORIGIN, "http://localhost:8080")
            .header("Sec-Fetch-Site", "same-origin")
            .contentType(MediaType.APPLICATION_JSON)
            .body("{\"profile\":{\"displayName\":\"Blocked\"}}")
            .exchange()
            .expectBody()
            .returnResult();
    assertOpenApi("POST", "/api/v1/users/me:completeOnboarding", 403, postRes);
    verify(userAccountRepository, never()).updateProfile(any(), any(), any());
    verify(adminAuthRepository, never()).completeOnboarding(any(), any(), any());
  }

  @Test
  void encodedV1ProfilePatch_crossSiteOrNonJson_returns403And415() {
    var userId = uuidGenerator.nextUserId();
    var publicId = uuidGenerator.nextPublicUserId();
    stubActiveSessionAndProfile(userId, publicId);
    var xsrfToken = fetchXsrfToken();

    var encodedProfileUri = URI.create(baseUrl + "/api/%761/users/me/profile");
    var crossSite =
        publicClient
            .patch()
            .uri(encodedProfileUri)
            .header(HttpHeaders.COOKIE, SESSION_COOKIE + "; XSRF-TOKEN=" + xsrfToken)
            .header("X-XSRF-TOKEN", xsrfToken)
            .header(HttpHeaders.ORIGIN, "https://evil.example")
            .contentType(MediaType.APPLICATION_JSON)
            .body("{\"displayName\":\"Blocked\"}")
            .exchange()
            .expectBody()
            .returnResult();
    assertThat(crossSite.getStatus().value()).isEqualTo(403);

    var nonJson =
        publicClient
            .patch()
            .uri(encodedProfileUri)
            .header(HttpHeaders.COOKIE, SESSION_COOKIE + "; XSRF-TOKEN=" + xsrfToken)
            .header("X-XSRF-TOKEN", xsrfToken)
            .header(HttpHeaders.ORIGIN, "http://localhost:8080")
            .header("Sec-Fetch-Site", "same-origin")
            .contentType(MediaType.TEXT_PLAIN)
            .body("plain text")
            .exchange()
            .expectBody()
            .returnResult();
    assertThat(nonJson.getStatus().value()).isEqualTo(415);
    verify(userAccountRepository, never()).updateProfile(any(), any(), any());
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

  private EntityExchangeResult<byte[]> patchSameOrigin(String uri, String body) {
    var xsrfToken = fetchXsrfToken();
    return publicClient
        .patch()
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

  private void stubActiveSessionAndProfile(UserId userId, PublicUserId publicId) {
    when(adminAuthRepository.findActiveSession(eq(sessionHash()), any()))
        .thenReturn(
            Optional.of(
                new UserSessionRecord(
                    userId,
                    publicId,
                    Instant.now().minusSeconds(60),
                    Instant.now().plusSeconds(3600),
                    ImmutableList.of())));
    when(userAccountRepository.findProfileById(userId))
        .thenReturn(
            Optional.of(
                new UserProfileRecord(
                    userId,
                    publicId,
                    "Alice Vane",
                    Optional.empty(),
                    Optional.empty(),
                    COMPLETE_TIME)));
  }

  private static byte[] sessionHash() {
    return TokenDigests.sha256(SESSION_TOKEN);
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
