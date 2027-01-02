package org.larpconnect.tayt.api.studio;

import static com.google.common.collect.ImmutableMap.toImmutableMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.api.ApiModuleConfiguration;
import org.larpconnect.tayt.api.TestApiSecurityConfiguration;
import org.larpconnect.tayt.api.TestOpenApiValidators;
import org.larpconnect.tayt.api.auth.AuthSessionService;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.api.profile.ProfileService;
import org.larpconnect.tayt.api.profile.PronounPresetService;
import org.larpconnect.tayt.api.profile.TestProfileStubs;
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
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.resilience.InvocationRejectedException;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest
@ContextConfiguration(classes = StudioInviteWebMvcTest.SliceConfiguration.class)
final class StudioInviteWebMvcTest {
  private static final String MDC_TRACE_ID_KEY = "traceId";
  private static final String X_TRACE_ID = "X-Trace-Id";
  private static final String VALID_TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
  private static final StudioInviteId INVITE_ID =
      StudioInviteId.parse("01960b6a-7e20-7c10-8000-000000000010");
  private static final String SAMPLE_TOKEN = "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789_-AbCdE";
  private static final Instant CREATE_TIME = Instant.parse("2026-12-28T10:00:00Z");
  private static final Instant EXPIRE_TIME = Instant.parse("2027-01-04T10:00:00Z");
  private static final Instant REVOKE_TIME = Instant.parse("2026-12-29T12:00:00Z");
  private static final String INVITES_PATH = "/api/v1/studioInvites";
  private static final String INSPECT_PATH = "/api/v1/studioInvites:inspect";
  private static final String REVOKE_PATH = INVITES_PATH + "/" + INVITE_ID.value() + ":revoke";
  private static final OpenApiContractValidator contractValidator =
      TestOpenApiValidators.defaultValidator();

  private final MockMvc mockMvc;
  private final ConfigurableStudioInviteService inviteService;

  @Autowired
  StudioInviteWebMvcTest(MockMvc mockMvc, ConfigurableStudioInviteService inviteService) {
    this.mockMvc = mockMvc;
    this.inviteService = inviteService;
  }

  @BeforeEach
  void reset() {
    MDC.clear();
    inviteService.reset();
  }

  @AfterEach
  void tearDown() {
    MDC.clear();
  }

  @Test
  void createStudioInvite_validPayloadAndEmptyObject_returnsOpenApiValid201WithLocation()
      throws Exception {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    inviteService.createResult =
        new CreateStudioInviteResult.Created(
            new CreateStudioInviteResponse(
                sampleInvite(StudioInviteState.ACTIVE, "director@example.org", "Emerald founder"),
                SAMPLE_TOKEN));

    var response =
        performPostJson(
            INVITES_PATH,
            "{\"restrictedEmail\":\" Director@Example.ORG \",\"label\":\" Emerald founder \"}");

    assertOpenApi("POST", INVITES_PATH, 201, response);
    assertThat(response.getHeader(HttpHeaders.LOCATION))
        .isEqualTo("/api/v1/studioInvites/" + INVITE_ID.value());
    assertThat(response.getHeader(X_TRACE_ID)).isEqualTo(VALID_TRACE_ID);
    assertThat(inviteService.lastCreateCommand)
        .isEqualTo(
            new CreateStudioInviteCommand(
                Optional.of("director@example.org"), Optional.of("Emerald founder")));

    inviteService.reset();
    inviteService.createResult =
        new CreateStudioInviteResult.Created(
            new CreateStudioInviteResponse(
                sampleInvite(StudioInviteState.ACTIVE, null, null), SAMPLE_TOKEN));
    assertOpenApi("POST", INVITES_PATH, 201, performPostJson(INVITES_PATH, "{}"));
    assertThat(inviteService.lastCreateCommand)
        .isEqualTo(new CreateStudioInviteCommand(Optional.empty(), Optional.empty()));
  }

  @Test
  void createStudioInvite_validationAndAuthErrors_returnOpenApiValidProblems() throws Exception {
    assertOpenApi(
        "POST",
        INVITES_PATH,
        400,
        performPostJson(INVITES_PATH, "{\"label\":\"" + "a".repeat(256) + "\"}"));
    assertThat(inviteService.lastCreateCommand).isNull();
    assertOpenApi("POST", INVITES_PATH, 400, performPostJson(INVITES_PATH, "{\"extra\":\"nope\"}"));

    inviteService.createResult = new CreateStudioInviteResult.BadRequest("Invalid invite.");
    assertOpenApi("POST", INVITES_PATH, 400, performPostJson(INVITES_PATH, "{}"));

    inviteService.createResult = new CreateStudioInviteResult.Unauthorized("Expired.", true);
    var unauthCleared = performPostJson(INVITES_PATH, "{}");
    assertOpenApi("POST", INVITES_PATH, 401, unauthCleared);
    assertThat(unauthCleared.getHeader(HttpHeaders.SET_COOKIE))
        .contains("tayt_session=")
        .contains("Max-Age=0");

    inviteService.createResult = new CreateStudioInviteResult.Unauthorized("Required.", false);
    var unauthNoCookie = performPostJson(INVITES_PATH, "{}");
    assertOpenApi("POST", INVITES_PATH, 401, unauthNoCookie);
    assertThat(unauthNoCookie.getHeader(HttpHeaders.SET_COOKIE)).isNull();

    inviteService.createResult = new CreateStudioInviteResult.Forbidden("Instance Admin required.");
    assertOpenApi("POST", INVITES_PATH, 403, performPostJson(INVITES_PATH, "{}"));
  }

  @Test
  void createStudioInvite_guardAndResilienceErrors_returnOpenApiValid413_415_500_503()
      throws Exception {
    var wrongMedia =
        mockMvc
            .perform(
                post(INVITES_PATH)
                    .contentType(MediaType.TEXT_PLAIN)
                    .content("{}")
                    .with(authentication(TestApiSecurityConfiguration.sampleAuthentication())))
            .andReturn()
            .getResponse();
    assertOpenApi("POST", INVITES_PATH, 415, wrongMedia);

    assertOpenApi(
        "POST",
        INVITES_PATH,
        413,
        performPostJson(INVITES_PATH, "{\"label\":\"" + "a".repeat(33_000) + "\"}"));

    inviteService.throwOnCreate = new IllegalStateException("secret-db-password");
    var error500 = performPostJson(INVITES_PATH, "{}");
    assertOpenApi("POST", INVITES_PATH, 500, error500);
    assertThat(error500.getContentAsString(StandardCharsets.UTF_8))
        .doesNotContain("secret-db-password");

    inviteService.throwOnCreate = new InvocationRejectedException("busy", new Object());
    var busy503 = performPostJson(INVITES_PATH, "{}");
    assertOpenApi("POST", INVITES_PATH, 503, busy503);
    assertThat(busy503.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
  }

  @Test
  void listStudioInvites_successAndErrorOutcomes_validateOpenApiContract() throws Exception {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    inviteService.listResult =
        new ListStudioInvitesResult.Success(
            new ListStudioInvitesResponse(
                ImmutableList.of(sampleInvite(StudioInviteState.ACTIVE, null, "Note")),
                "cursor-2"));

    var ok = performGet(INVITES_PATH + "?pageSize=2&pageToken=cursor-1");
    assertOpenApi("GET", INVITES_PATH, 200, ok);
    assertThat(ok.getHeader(X_TRACE_ID)).isEqualTo(VALID_TRACE_ID);
    assertThat(ok.getContentAsString(StandardCharsets.UTF_8)).doesNotContain("inviteToken");
    assertThat(inviteService.lastPageRequest)
        .isEqualTo(new StudioInvitePageRequest(2, Optional.of("cursor-1")));

    assertOpenApi("GET", INVITES_PATH, 400, performGet(INVITES_PATH + "?pageSize=101"));
    assertOpenApi("GET", INVITES_PATH, 400, performGet(INVITES_PATH + "?pageSize=abc"));

    inviteService.listResult = new ListStudioInvitesResult.BadRequest("Invalid pageToken.");
    assertOpenApi("GET", INVITES_PATH, 400, performGet(INVITES_PATH));

    inviteService.listResult = new ListStudioInvitesResult.Unauthorized("Expired.", true);
    var unauth = performGet(INVITES_PATH);
    assertOpenApi("GET", INVITES_PATH, 401, unauth);
    assertThat(unauth.getHeader(HttpHeaders.SET_COOKIE)).contains("Max-Age=0");

    inviteService.listResult = new ListStudioInvitesResult.Forbidden("Instance Admin required.");
    assertOpenApi("GET", INVITES_PATH, 403, performGet(INVITES_PATH));

    inviteService.throwOnList = new InvocationRejectedException("busy", new Object());
    var busy = performGet(INVITES_PATH);
    assertOpenApi("GET", INVITES_PATH, 503, busy);
    assertThat(busy.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
  }

  @Test
  void inspectStudioInvite_allStatusesAndErrorOutcomes_enforceNonPiiAndOpenApi() throws Exception {
    inviteService.inspectResult =
        new InspectStudioInviteResult.Inspected(
            new InspectStudioInviteResponse(StudioInviteInspectionStatus.USABLE, EXPIRE_TIME));

    var usable = performPostJson(INSPECT_PATH, "{\"inviteToken\":\"" + SAMPLE_TOKEN + "\"}");
    assertOpenApi("POST", INSPECT_PATH, 200, usable);
    assertThat(usable.getContentAsString(StandardCharsets.UTF_8))
        .contains("\"status\":\"USABLE\"")
        .contains("\"expireTime\"")
        .doesNotContain("restrictedEmail")
        .doesNotContain("label");
    assertThat(inviteService.lastInspectCommand)
        .isEqualTo(new InspectStudioInviteCommand(SAMPLE_TOKEN));

    inviteService.inspectResult =
        new InspectStudioInviteResult.Inspected(
            new InspectStudioInviteResponse(StudioInviteInspectionStatus.EMAIL_MISMATCH, null));
    var mismatch = performPostJson(INSPECT_PATH, "{\"inviteToken\":\"short-token\"}");
    assertOpenApi("POST", INSPECT_PATH, 200, mismatch);
    assertThat(mismatch.getContentAsString(StandardCharsets.UTF_8))
        .isEqualTo("{\"status\":\"EMAIL_MISMATCH\"}");

    assertOpenApi(
        "POST", INSPECT_PATH, 400, performPostJson(INSPECT_PATH, "{\"inviteToken\":\"   \"}"));

    inviteService.inspectResult = new InspectStudioInviteResult.Unauthorized("Expired.", false);
    assertOpenApi(
        "POST", INSPECT_PATH, 401, performPostJson(INSPECT_PATH, "{\"inviteToken\":\"a\"}"));

    inviteService.inspectResult = new InspectStudioInviteResult.Forbidden("Forbidden.");
    assertOpenApi(
        "POST", INSPECT_PATH, 403, performPostJson(INSPECT_PATH, "{\"inviteToken\":\"a\"}"));

    inviteService.throwOnInspect = new InvocationRejectedException("busy", new Object());
    var busy = performPostJson(INSPECT_PATH, "{\"inviteToken\":\"a\"}");
    assertOpenApi("POST", INSPECT_PATH, 503, busy);
    assertThat(busy.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
  }

  @Test
  void revokeStudioInvite_emptyBodyAndEmptyObject_returnOpenApiValid200() throws Exception {
    inviteService.revokeResult =
        new RevokeStudioInviteResult.Revoked(
            new StudioInviteResponse(
                StudioInviteResponse.canonicalName(INVITE_ID),
                StudioInviteState.REVOKED,
                null,
                null,
                CREATE_TIME,
                EXPIRE_TIME,
                null,
                REVOKE_TIME,
                null,
                null));
    assertOpenApi("POST", REVOKE_PATH, 200, performPostJson(REVOKE_PATH, "{}"));
    assertThat(inviteService.lastRevokeId).isEqualTo(INVITE_ID);
    inviteService.lastRevokeId = null;
    var emptyReq =
        post(REVOKE_PATH)
            .contentType(MediaType.APPLICATION_JSON)
            .with(authentication(TestApiSecurityConfiguration.sampleAuthentication()));
    assertOpenApi("POST", REVOKE_PATH, 200, mockMvc.perform(emptyReq).andReturn().getResponse());
    assertThat(inviteService.lastRevokeId).isEqualTo(INVITE_ID);
  }

  @Test
  void revokeStudioInvite_errorAndGuardOutcomes_validateOpenApiContract() throws Exception {
    var badIdPath = "/api/v1/studioInvites/f47ac10b-58cc-4372-a567-0e02b2c3d479:revoke";
    assertOpenApi("POST", badIdPath, 400, performPostJson(badIdPath, "{}"));
    assertThat(inviteService.lastRevokeId).isNull();

    inviteService.revokeResult = new RevokeStudioInviteResult.Unauthorized("Expired.", true);
    assertOpenApi("POST", REVOKE_PATH, 401, performPostJson(REVOKE_PATH, "{}"));

    inviteService.revokeResult = new RevokeStudioInviteResult.Forbidden("Instance Admin required.");
    assertOpenApi("POST", REVOKE_PATH, 403, performPostJson(REVOKE_PATH, "{}"));

    inviteService.revokeResult = new RevokeStudioInviteResult.NotFound("Invite not found.");
    var notFound = performPostJson(REVOKE_PATH, "{}");
    assertOpenApi("POST", REVOKE_PATH, 404, notFound);
    assertThat(notFound.getContentAsString(StandardCharsets.UTF_8))
        .contains("\"instance\":\"" + REVOKE_PATH + "\"");

    inviteService.revokeResult = new RevokeStudioInviteResult.Conflict("Already redeemed.");
    var conflict = performPostJson(REVOKE_PATH, "{}");
    assertOpenApi("POST", REVOKE_PATH, 409, conflict);
    assertThat(conflict.getContentAsString(StandardCharsets.UTF_8))
        .contains("\"instance\":\"" + REVOKE_PATH + "\"");

    var missingContentType =
        mockMvc
            .perform(
                post(REVOKE_PATH)
                    .with(authentication(TestApiSecurityConfiguration.sampleAuthentication())))
            .andReturn()
            .getResponse();
    assertOpenApi("POST", REVOKE_PATH, 415, missingContentType);
    assertOpenApi(
        "POST",
        REVOKE_PATH,
        413,
        performPostJson(REVOKE_PATH, "{\"pad\":\"" + "a".repeat(33_000) + "\"}"));

    inviteService.throwOnRevoke = new InvocationRejectedException("busy", new Object());
    var busy = performPostJson(REVOKE_PATH, "{}");
    assertOpenApi("POST", REVOKE_PATH, 503, busy);
    assertThat(busy.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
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

  private MockHttpServletResponse performGet(String path) throws Exception {
    return mockMvc
        .perform(
            get(path).with(authentication(TestApiSecurityConfiguration.sampleAuthentication())))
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

  private static StudioInviteResponse sampleInvite(
      StudioInviteState state, @Nullable String restrictedEmail, @Nullable String label) {
    return new StudioInviteResponse(
        StudioInviteResponse.canonicalName(INVITE_ID),
        state,
        restrictedEmail,
        label,
        CREATE_TIME,
        EXPIRE_TIME,
        null,
        null,
        null,
        null);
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
    StudioService studioService() {
      return TestProfileStubs.emptyStudioService();
    }

    @Bean
    ConfigurableStudioInviteService studioInviteService() {
      return new ConfigurableStudioInviteService();
    }

    @Bean
    StudioRequestService studioRequestService() {
      return TestProfileStubs.emptyStudioRequestService();
    }
  }

  static final class ConfigurableStudioInviteService implements StudioInviteService {
    private static final CreateStudioInviteResult FORBIDDEN_CREATE =
        new CreateStudioInviteResult.Forbidden("Forbidden.");
    private static final ListStudioInvitesResult EMPTY_LIST =
        new ListStudioInvitesResult.Success(new ListStudioInvitesResponse(ImmutableList.of(), ""));
    private static final RevokeStudioInviteResult NOT_FOUND_REVOKE =
        new RevokeStudioInviteResult.NotFound("Not found.");
    private static final InspectStudioInviteResult INVALID_INSPECT =
        new InspectStudioInviteResult.Inspected(
            new InspectStudioInviteResponse(StudioInviteInspectionStatus.INVALID_TOKEN, null));
    private @Nullable CreateStudioInviteCommand lastCreateCommand;
    private @Nullable StudioInvitePageRequest lastPageRequest;
    private @Nullable StudioInviteId lastRevokeId;
    private @Nullable InspectStudioInviteCommand lastInspectCommand;
    private CreateStudioInviteResult createResult = FORBIDDEN_CREATE;
    private ListStudioInvitesResult listResult = EMPTY_LIST;
    private RevokeStudioInviteResult revokeResult = NOT_FOUND_REVOKE;
    private InspectStudioInviteResult inspectResult = INVALID_INSPECT;
    private @Nullable RuntimeException throwOnCreate;
    private @Nullable RuntimeException throwOnList;
    private @Nullable RuntimeException throwOnRevoke;
    private @Nullable RuntimeException throwOnInspect;

    void reset() {
      lastCreateCommand = null;
      lastPageRequest = null;
      lastRevokeId = null;
      lastInspectCommand = null;
      createResult = FORBIDDEN_CREATE;
      listResult = EMPTY_LIST;
      revokeResult = NOT_FOUND_REVOKE;
      inspectResult = INVALID_INSPECT;
      throwOnCreate = null;
      throwOnList = null;
      throwOnRevoke = null;
      throwOnInspect = null;
    }

    @Override
    public CreateStudioInviteResult createStudioInvite(
        TaytAuthenticatedPrincipal principal, CreateStudioInviteCommand command) {
      lastCreateCommand = command;
      if (throwOnCreate != null) {
        throw throwOnCreate;
      }
      return createResult;
    }

    @Override
    public ListStudioInvitesResult listStudioInvites(
        TaytAuthenticatedPrincipal principal, StudioInvitePageRequest pageRequest) {
      lastPageRequest = pageRequest;
      if (throwOnList != null) {
        throw throwOnList;
      }
      return listResult;
    }

    @Override
    public RevokeStudioInviteResult revokeStudioInvite(
        TaytAuthenticatedPrincipal principal, StudioInviteId studioInviteId) {
      lastRevokeId = studioInviteId;
      if (throwOnRevoke != null) {
        throw throwOnRevoke;
      }
      return revokeResult;
    }

    @Override
    public InspectStudioInviteResult inspectStudioInvite(
        TaytAuthenticatedPrincipal principal, InspectStudioInviteCommand command) {
      lastInspectCommand = command;
      if (throwOnInspect != null) {
        throw throwOnInspect;
      }
      return inspectResult;
    }
  }
}
