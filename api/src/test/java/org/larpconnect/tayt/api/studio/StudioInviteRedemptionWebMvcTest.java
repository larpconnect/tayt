package org.larpconnect.tayt.api.studio;

import static com.google.common.collect.ImmutableMap.toImmutableMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import jakarta.servlet.ServletContext;
import jakarta.servlet.ServletInputStream;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.larpconnect.tayt.api.ApiModuleConfiguration;
import org.larpconnect.tayt.api.TestApiSecurityConfiguration;
import org.larpconnect.tayt.api.TestOpenApiValidators;
import org.larpconnect.tayt.api.auth.AuthSessionService;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.api.profile.ProfileService;
import org.larpconnect.tayt.api.profile.PronounPresetService;
import org.larpconnect.tayt.api.profile.TestProfileStubs;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioInviteId;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.availability.ApplicationAvailabilityBean;
import org.springframework.boot.health.registry.DefaultHealthContributorRegistry;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.DelegatingServletInputStream;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.resilience.InvocationRejectedException;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest
@ContextConfiguration(classes = StudioInviteRedemptionWebMvcTest.SliceConfiguration.class)
final class StudioInviteRedemptionWebMvcTest {
  private static final String MDC_TRACE_ID_KEY = "traceId";
  private static final String X_TRACE_ID = "X-Trace-Id";
  private static final String VALID_TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
  private static final PublicStudioId PUBLIC_STUDIO_ID =
      PublicStudioId.parse("f47ac10b-58cc-4372-a567-0e02b2c3d479");
  private static final StudioInviteId INVITE_ID =
      StudioInviteId.parse("01960b6a-7e20-7c10-8000-000000000010");
  private static final String REVOKE_PATH =
      "/api/v1/studioInvites/" + INVITE_ID.value() + ":revoke";
  private static final StudioAlias STUDIO_ALIAS = StudioAlias.parse("emerald-troupe");
  private static final String SAMPLE_TOKEN = "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789_-AbCdE";
  private static final Instant CREATE_TIME = Instant.parse("2026-12-28T10:00:00Z");
  private static final Instant EXPIRE_TIME = Instant.parse("2027-01-04T10:00:00Z");
  private static final Instant REVOKE_TIME = Instant.parse("2026-12-29T12:00:00Z");

  private static final OpenApiContractValidator contractValidator =
      TestOpenApiValidators.defaultValidator();

  private final MockMvc mockMvc;
  private final RecordingStudioService studioService;
  private final RecordingStudioInviteService inviteService;

  @Autowired
  StudioInviteRedemptionWebMvcTest(
      MockMvc mockMvc,
      RecordingStudioService studioService,
      RecordingStudioInviteService inviteService) {
    this.mockMvc = mockMvc;
    this.studioService = studioService;
    this.inviteService = inviteService;
  }

  @BeforeEach
  void reset() {
    MDC.clear();
    studioService.reset();
    inviteService.reset();
  }

  @AfterEach
  void tearDown() {
    MDC.clear();
  }

  @Test
  void createStudio_withValidInviteToken_passesCommandAndReturnsOpenApiValid201() throws Exception {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    studioService.createResult =
        new CreateStudioResult.Created(
            new StudioResponse(
                StudioResponse.canonicalName(PUBLIC_STUDIO_ID),
                STUDIO_ALIAS,
                "Emerald Troupe",
                null,
                true,
                CREATE_TIME,
                CREATE_TIME));

    var response =
        performPostJson(
            "/api/v1/studios",
            "{\"displayName\":\"Emerald Troupe\",\"alias\":\"emerald-troupe\","
                + "\"inviteToken\":\""
                + SAMPLE_TOKEN
                + "\"}");

    assertOpenApi("POST", "/api/v1/studios", 201, response);
    assertThat(response.getHeader(HttpHeaders.LOCATION))
        .isEqualTo("/api/v1/studios/" + PUBLIC_STUDIO_ID.value());
    assertThat(response.getHeader(X_TRACE_ID)).isEqualTo(VALID_TRACE_ID);
    assertThat(studioService.lastCreateCommand)
        .isEqualTo(
            new CreateStudioCommand(
                "Emerald Troupe",
                STUDIO_ALIAS,
                Optional.empty(),
                Optional.empty(),
                Optional.of(SAMPLE_TOKEN)));
  }

  @Test
  void createStudio_combinedOwnerAndInviteOrMalformedToken_returns400WithoutServiceCall()
      throws Exception {
    var combined =
        performPostJson(
            "/api/v1/studios",
            "{\"displayName\":\"Emerald Troupe\",\"alias\":\"emerald-troupe\","
                + "\"ownerEmail\":\"director@example.org\",\"inviteToken\":\""
                + SAMPLE_TOKEN
                + "\"}");
    assertOpenApi("POST", "/api/v1/studios", 400, combined);
    assertThat(studioService.lastCreateCommand).isNull();

    var malformed =
        performPostJson(
            "/api/v1/studios",
            "{\"displayName\":\"Emerald Troupe\",\"alias\":\"emerald-troupe\","
                + "\"inviteToken\":\"short\"}");
    assertOpenApi("POST", "/api/v1/studios", 400, malformed);
    assertThat(studioService.lastCreateCommand).isNull();

    var nonCanonicalTrailingBits =
        performPostJson(
            "/api/v1/studios",
            "{\"displayName\":\"Emerald Troupe\",\"alias\":\"emerald-troupe\","
                + "\"inviteToken\":\"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAB\"}");
    assertOpenApi("POST", "/api/v1/studios", 400, nonCanonicalTrailingBits);
    assertThat(studioService.lastCreateCommand).isNull();
  }

  @Test
  void createStudio_inviteRedemptionErrors_returnOpenApiValid403_404_409_503() throws Exception {
    var payload =
        "{\"displayName\":\"Emerald Troupe\",\"alias\":\"emerald-troupe\","
            + "\"inviteToken\":\""
            + SAMPLE_TOKEN
            + "\"}";

    studioService.createResult =
        new CreateStudioResult.Forbidden(
            "This Studio invite is restricted to a different verified email address.");
    assertOpenApi("POST", "/api/v1/studios", 403, performPostJson("/api/v1/studios", payload));

    studioService.createResult = new CreateStudioResult.NotFound("Studio invite was not found.");
    assertOpenApi("POST", "/api/v1/studios", 404, performPostJson("/api/v1/studios", payload));

    studioService.createResult =
        new CreateStudioResult.Conflict("This Studio invite has already been redeemed.");
    assertOpenApi("POST", "/api/v1/studios", 409, performPostJson("/api/v1/studios", payload));

    studioService.throwOnCreate = new InvocationRejectedException("busy", new Object());
    var busy = performPostJson("/api/v1/studios", payload);
    assertOpenApi("POST", "/api/v1/studios", 503, busy);
    assertThat(busy.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
  }

  @Test
  void studioInviteMutationEndpoints_chunkedOversizedBodyAndWrongMediaType_failClosed()
      throws Exception {
    var oversizedBytes =
        ("{\"inviteToken\":\"" + "a".repeat(33_000) + "\"}").getBytes(StandardCharsets.UTF_8);
    var chunked413 = performChunkedPostJson("/api/v1/studioInvites:inspect", oversizedBytes);
    assertOpenApi("POST", "/api/v1/studioInvites:inspect", 413, chunked413);
    assertThat(inviteService.inspectCalls).isZero();

    var wrongMedia =
        mockMvc
            .perform(
                post("/api/v1/studioInvites:inspect")
                    .contentType(MediaType.TEXT_PLAIN)
                    .content("{\"inviteToken\":\"abc\"}")
                    .with(authentication(TestApiSecurityConfiguration.sampleAuthentication())))
            .andReturn()
            .getResponse();
    assertOpenApi("POST", "/api/v1/studioInvites:inspect", 415, wrongMedia);
    assertThat(inviteService.inspectCalls).isZero();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"unexpected\":\"field\"}",
        "{not-valid-json",
        "[]",
        "null",
        "123",
        "\"str\"",
        "true",
        "{} {}",
        "   "
      })
  void revokeStudioInvite_invalidJsonBody_returnsOpenApiValid400WithoutServiceCall(String rawBody)
      throws Exception {
    var response = performPostJson(REVOKE_PATH, rawBody);

    assertOpenApi("POST", REVOKE_PATH, 400, response);
    assertThat(response.getContentType()).startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    assertThat(inviteService.revokeCalls).isZero();
  }

  @Test
  void revokeStudioInvite_realChunkedBoundary_enforces413AboveLimitAndAcceptsAtLimit()
      throws Exception {
    var exactLimitBytes = ("{" + " ".repeat(32_766) + "}").getBytes(StandardCharsets.UTF_8);
    assertThat(exactLimitBytes).hasSize(32_768);
    var exactLimitResponse = performChunkedPostJson(REVOKE_PATH, exactLimitBytes);
    assertOpenApi("POST", REVOKE_PATH, 200, exactLimitResponse);
    assertThat(inviteService.revokeCalls).isEqualTo(1);

    inviteService.reset();
    var overLimitBytes = ("{" + " ".repeat(32_767) + "}").getBytes(StandardCharsets.UTF_8);
    assertThat(overLimitBytes).hasSize(32_769);
    var overLimitResponse = performChunkedPostJson(REVOKE_PATH, overLimitBytes);
    assertOpenApi("POST", REVOKE_PATH, 413, overLimitResponse);
    assertThat(overLimitResponse.getContentType())
        .startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    assertThat(inviteService.revokeCalls).isZero();
  }

  private MockHttpServletResponse performPostJson(String path, String jsonBody) throws Exception {
    return mockMvc
        .perform(
            post(path)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonBody)
                .with(authentication(TestApiSecurityConfiguration.sampleAuthentication())))
        .andReturn()
        .getResponse();
  }

  private MockHttpServletResponse performChunkedPostJson(String path, byte[] bodyBytes)
      throws Exception {
    return mockMvc
        .perform(
            post(path)
                .with(request -> {
                  var chunked =
                      new ChunkedMockHttpServletRequest(
                          request.getServletContext(), "POST", path, bodyBytes);
                  assertThat(chunked.getContentLength()).isEqualTo(-1);
                  assertThat(chunked.getContentLengthLong()).isEqualTo(-1L);
                  assertThat(chunked.getHeader(HttpHeaders.CONTENT_LENGTH)).isNull();
                  return chunked;
                })
                .with(authentication(TestApiSecurityConfiguration.sampleAuthentication())))
        .andReturn()
        .getResponse();
  }

  private void assertOpenApi(
      String method, String path, int expectedStatus, MockHttpServletResponse response)
      throws Exception {
    assertThat(response.getStatus()).isEqualTo(expectedStatus);
    ImmutableMap<String, ImmutableList<String>> headerMap =
        response.getHeaderNames().stream()
            .collect(
                toImmutableMap(
                    name -> name, name -> ImmutableList.copyOf(response.getHeaders(name))));
    contractValidator.assertValidResponse(
        method,
        path,
        expectedStatus,
        response.getContentType(),
        response.getContentAsString(StandardCharsets.UTF_8),
        headerMap);
  }

  @Configuration(proxyBeanMethods = false)
  @Import({ApiModuleConfiguration.class, TestApiSecurityConfiguration.class})
  static final class SliceConfiguration {
    @Bean
    DefaultHealthContributorRegistry healthContributorRegistry() {
      return new DefaultHealthContributorRegistry();
    }

    @Bean
    ApplicationAvailabilityBean applicationAvailability() {
      return new ApplicationAvailabilityBean();
    }

    @Bean
    AuthSessionService authSessionService() {
      return TestProfileStubs.unauthenticatedAuthService();
    }

    @Bean
    ProfileService profileService() {
      return TestProfileStubs.unauthorizedProfileService();
    }

    @Bean
    PronounPresetService pronounPresetService() {
      return TestProfileStubs.emptyPronounPresetService();
    }

    @Bean
    RecordingStudioService studioService() {
      return new RecordingStudioService();
    }

    @Bean
    RecordingStudioInviteService studioInviteService() {
      return new RecordingStudioInviteService();
    }

    @Bean
    StudioRequestService studioRequestService() {
      return TestProfileStubs.emptyStudioRequestService();
    }
  }

  static final class RecordingStudioService implements StudioService {
    private @Nullable CreateStudioCommand lastCreateCommand;
    private CreateStudioResult createResult = new CreateStudioResult.Forbidden("Forbidden.");
    private @Nullable RuntimeException throwOnCreate;

    void reset() {
      lastCreateCommand = null;
      createResult = new CreateStudioResult.Forbidden("Forbidden.");
      throwOnCreate = null;
    }

    @Override
    public CreateStudioResult createStudio(
        TaytAuthenticatedPrincipal principal, CreateStudioCommand command) {
      lastCreateCommand = command;
      if (throwOnCreate != null) {
        throw throwOnCreate;
      }
      return createResult;
    }

    @Override
    public ListStudiosResult listStudios(
        TaytAuthenticatedPrincipal principal, StudioPageRequest pageRequest) {
      return new ListStudiosResult.Success(new ListStudiosResponse(ImmutableList.of(), ""));
    }

    @Override
    public GetStudioResult fetchStudio(
        TaytAuthenticatedPrincipal principal, StudioResourceTarget target) {
      return new GetStudioResult.NotFound("Not found.");
    }
  }

  static final class RecordingStudioInviteService implements StudioInviteService {
    private int inspectCalls;
    private int revokeCalls;

    void reset() {
      inspectCalls = 0;
      revokeCalls = 0;
    }

    @Override
    public CreateStudioInviteResult createStudioInvite(
        TaytAuthenticatedPrincipal principal, CreateStudioInviteCommand command) {
      return new CreateStudioInviteResult.Forbidden("Forbidden.");
    }

    @Override
    public ListStudioInvitesResult listStudioInvites(
        TaytAuthenticatedPrincipal principal, StudioInvitePageRequest pageRequest) {
      return new ListStudioInvitesResult.Success(
          new ListStudioInvitesResponse(ImmutableList.of(), ""));
    }

    @Override
    public RevokeStudioInviteResult revokeStudioInvite(
        TaytAuthenticatedPrincipal principal, StudioInviteId studioInviteId) {
      revokeCalls++;
      return new RevokeStudioInviteResult.Revoked(
          new StudioInviteResponse(
              StudioInviteResponse.canonicalName(studioInviteId),
              StudioInviteState.REVOKED,
              null,
              null,
              CREATE_TIME,
              EXPIRE_TIME,
              null,
              REVOKE_TIME,
              null,
              null));
    }

    @Override
    public InspectStudioInviteResult inspectStudioInvite(
        TaytAuthenticatedPrincipal principal, InspectStudioInviteCommand command) {
      inspectCalls++;
      return new InspectStudioInviteResult.Inspected(
          new InspectStudioInviteResponse(StudioInviteInspectionStatus.INVALID_TOKEN, null));
    }
  }

  private static final class ChunkedMockHttpServletRequest extends MockHttpServletRequest {
    private final byte[] bodyBytes;

    ChunkedMockHttpServletRequest(
        ServletContext servletContext, String method, String requestUri, byte[] bodyBytes) {
      super(servletContext, method, requestUri);
      this.bodyBytes = bodyBytes.clone();
      setContentType(MediaType.APPLICATION_JSON_VALUE);
      addHeader(HttpHeaders.TRANSFER_ENCODING, "chunked");
    }

    @Override
    public int getContentLength() {
      return -1;
    }

    @Override
    public long getContentLengthLong() {
      return -1L;
    }

    @Override
    public ServletInputStream getInputStream() {
      return new DelegatingServletInputStream(new ByteArrayInputStream(bodyBytes));
    }
  }
}
