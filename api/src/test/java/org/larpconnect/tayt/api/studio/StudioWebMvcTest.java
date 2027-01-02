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
@ContextConfiguration(classes = StudioWebMvcTest.SliceConfiguration.class)
final class StudioWebMvcTest {
  private static final String MDC_TRACE_ID_KEY = "traceId";
  private static final String X_TRACE_ID = "X-Trace-Id";
  private static final String VALID_TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
  private static final PublicStudioId PUBLIC_STUDIO_ID =
      PublicStudioId.parse("f47ac10b-58cc-4372-a567-0e02b2c3d479");
  private static final StudioAlias STUDIO_ALIAS = StudioAlias.parse("emerald-troupe");
  private static final Instant SAMPLE_TIME = Instant.parse("2026-12-28T12:00:00Z");

  private final MockMvc mockMvc;
  private final ConfigurableStudioService studioService;
  private static final OpenApiContractValidator contractValidator =
      TestOpenApiValidators.defaultValidator();

  @Autowired
  StudioWebMvcTest(MockMvc mockMvc, ConfigurableStudioService studioService) {
    this.mockMvc = mockMvc;
    this.studioService = studioService;
  }

  @BeforeEach
  void reset() {
    MDC.clear();
    studioService.reset();
  }

  @AfterEach
  void clearMdc() {
    MDC.clear();
  }

  @Test
  void createStudio_validRequest_returnsOpenApiValid201WithLocationAndTraceHeader()
      throws Exception {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    studioService.createResult =
        new CreateStudioResult.Created(sampleStudio("Parlour larps", true));

    var response =
        performPostJson(
            "{\"displayName\":\" Emerald Troupe \",\"alias\":\"emerald-troupe\","
                + "\"description\":\" Parlour larps\\r\\n\","
                + "\"ownerEmail\":\"Director@Example.ORG\"}");

    assertOpenApi("POST", "/api/v1/studios", 201, response);
    assertThat(response.getHeader(HttpHeaders.LOCATION))
        .isEqualTo("/api/v1/studios/" + PUBLIC_STUDIO_ID.value());
    assertThat(response.getHeader(X_TRACE_ID)).isEqualTo(VALID_TRACE_ID);
    assertThat(studioService.lastPrincipal)
        .isEqualTo(TestApiSecurityConfiguration.SAMPLE_PRINCIPAL);
    assertThat(studioService.lastCreateCommand)
        .isEqualTo(
            new CreateStudioCommand(
                "Emerald Troupe",
                STUDIO_ALIAS,
                Optional.of("Parlour larps"),
                Optional.of("director@example.org"),
                Optional.empty()));
  }

  @Test
  void createStudio_omittedDescription_returnsOpenApiValid201WithoutDescriptionField()
      throws Exception {
    studioService.createResult = new CreateStudioResult.Created(sampleStudio(null, false));

    var response =
        performPostJson("{\"displayName\":\"Emerald Troupe\",\"alias\":\"emerald-troupe\"}");

    assertOpenApi("POST", "/api/v1/studios", 201, response);
    assertThat(response.getContentAsString(StandardCharsets.UTF_8))
        .doesNotContain("description")
        .contains("\"viewerIsStudioAdmin\":false");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "{\"displayName\":\"Emerald\",\"alias\":\"1st-guild\"}",
        "{\"displayName\":\"Emerald\",\"alias\":\"admin\"}",
        "{\"displayName\":\"Emerald\",\"alias\":\"studios\"}",
        "{\"displayName\":\"Emerald\",\"alias\":\"a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d\"}",
        "{\"displayName\":\"Emerald\",\"alias\":\"abcdef0123456789abcdef0123456789\"}",
        "{\"displayName\":\"Emerald\",\"alias\":\"Bad_Slug\"}",
        "{\"displayName\":\"Emerald\",\"alias\":\"emerald-troupe\",\"extra\":\"nope\"}",
        "{\"displayName\":\"Emerald\",\"alias\":\"emerald-troupe\",\"extra\":123}",
        "{\"displayName\":\"Emerald\",\"alias\":\"emerald-troupe\",\"extra\":null}",
        "{\"displayName\":\"Emerald\",\"alias\":\"emerald-troupe\",\"ownerEmail\":\"\"}",
        "{\"displayName\":\"Emerald\",\"alias\":\"emerald-troupe\",\"ownerEmail\":\"   \"}",
        "{\"displayName\":\"Emerald\",\"alias\":\"emerald-troupe\",\"ownerEmail\":\"not-email\"}",
        "{\"displayName\":\"Emerald\",\"alias\":\"emerald-troupe\","
            + "\"ownerEmail\":\"ops\\u00A0@example.org\"}",
        "{\"displayName\":\"Bad\\u0085Name\",\"alias\":\"emerald-troupe\"}",
        "{\"displayName\":\"Bad\\u202EName\",\"alias\":\"emerald-troupe\"}",
        "{\"displayName\":\"Emerald\",\"alias\":\"emerald-troupe\","
            + "\"description\":\"Bad\\u0085Desc\"}",
        "{\"displayName\":\"Emerald\",\"alias\":\"emerald-troupe\","
            + "\"description\":\"Bad\\u202EDesc\"}",
        "{\"displayName\":\"Emerald\",\"alias\":\"emerald-troupe\","
            + "\"ownerEmail\":\"ops\\u202E@example.org\"}"
      })
  void createStudio_invalidPayloadOrAlias_returnsOpenApiValid400WithoutInvokingService(String body)
      throws Exception {
    var response = performPostJson(body);

    assertOpenApi("POST", "/api/v1/studios", 400, response);
    assertThat(studioService.lastCreateCommand).isNull();
  }

  @Test
  void createStudio_rawPreTrimOversizedFields_returnOpenApiValid400WithoutInvokingService()
      throws Exception {
    var oversizedDisplayName =
        "{\"displayName\":\"  " + "a".repeat(120) + "  \",\"alias\":\"emerald-troupe\"}";
    var oversizedDescription =
        "{\"displayName\":\"Emerald\",\"alias\":\"emerald-troupe\",\"description\":\"  "
            + "a".repeat(2000)
            + "  \"}";
    var oversizedOwnerEmail =
        "{\"displayName\":\"Emerald\",\"alias\":\"emerald-troupe\",\"ownerEmail\":\"  "
            + "a".repeat(242)
            + "@example.org  \"}";

    assertOpenApi("POST", "/api/v1/studios", 400, performPostJson(oversizedDisplayName));
    assertOpenApi("POST", "/api/v1/studios", 400, performPostJson(oversizedDescription));
    assertOpenApi("POST", "/api/v1/studios", 400, performPostJson(oversizedOwnerEmail));
    assertThat(studioService.lastCreateCommand).isNull();
  }

  @Test
  void createStudio_serviceErrorOutcomes_mapToOpenApiValidProblemDetails() throws Exception {
    var validBody = "{\"displayName\":\"Emerald Troupe\",\"alias\":\"emerald-troupe\"}";

    studioService.createResult = new CreateStudioResult.BadRequest("Invalid field.");
    assertOpenApi("POST", "/api/v1/studios", 400, performPostJson(validBody));

    studioService.createResult = new CreateStudioResult.Unauthorized("Session expired.", true);
    var r401 = performPostJson(validBody);
    assertOpenApi("POST", "/api/v1/studios", 401, r401);
    assertThat(r401.getHeader(HttpHeaders.SET_COOKIE)).contains("Max-Age=0");

    studioService.createResult = new CreateStudioResult.Unauthorized("No auth.", false);
    var r401NoCookie = performPostJson(validBody);
    assertOpenApi("POST", "/api/v1/studios", 401, r401NoCookie);
    assertThat(r401NoCookie.getHeader(HttpHeaders.SET_COOKIE)).isNull();

    studioService.createResult = new CreateStudioResult.Forbidden("Registration is ADMIN_ONLY.");
    assertOpenApi("POST", "/api/v1/studios", 403, performPostJson(validBody));

    studioService.createResult = new CreateStudioResult.NotFound("Owner email not found.");
    assertOpenApi("POST", "/api/v1/studios", 404, performPostJson(validBody));

    studioService.createResult = new CreateStudioResult.Conflict("Studio alias already exists.");
    assertOpenApi("POST", "/api/v1/studios", 409, performPostJson(validBody));
  }

  @Test
  void createStudio_nonJsonAndOversizedBody_returnOpenApiValid415And413() throws Exception {
    var r415 =
        mockMvc
            .perform(
                post("/api/v1/studios")
                    .contentType(MediaType.TEXT_PLAIN)
                    .content("displayName=Emerald")
                    .with(authentication(TestApiSecurityConfiguration.sampleAuthentication())))
            .andReturn()
            .getResponse();
    assertOpenApi("POST", "/api/v1/studios", 415, r415);

    var oversized =
        "{\"displayName\":\"Emerald\",\"alias\":\"emerald-troupe\",\"description\":\""
            + "a".repeat(33_000)
            + "\"}";
    var r413 = performPostJson(oversized);
    assertOpenApi("POST", "/api/v1/studios", 413, r413);
    assertThat(studioService.lastCreateCommand).isNull();
  }

  @Test
  void createStudio_unexpectedFailureAndConcurrencyRejection_returnOpenApiValid500And503()
      throws Exception {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    var validBody = "{\"displayName\":\"Emerald Troupe\",\"alias\":\"emerald-troupe\"}";

    studioService.throwOnCreate = new IllegalStateException("secret-sql-constraint");
    var r500 = performPostJson(validBody);
    assertOpenApi("POST", "/api/v1/studios", 500, r500);
    assertThat(r500.getContentAsString(StandardCharsets.UTF_8))
        .doesNotContain("secret-sql-constraint");

    studioService.throwOnCreate = new InvocationRejectedException("busy", studioService);
    var r503 = performPostJson(validBody);
    assertOpenApi("POST", "/api/v1/studios", 503, r503);
    assertThat(r503.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
    assertThat(r503.getHeader(X_TRACE_ID)).isEqualTo(VALID_TRACE_ID);
  }

  @Test
  void listStudios_defaultAndFilteredQueries_returnOpenApiValid200() throws Exception {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    studioService.listResult =
        new ListStudiosResult.Success(
            new ListStudiosResponse(
                ImmutableList.of(sampleStudio("Parlour larps", true)), "next-cursor-1"));

    var defaultResp = performGet("/api/v1/studios");
    assertOpenApi("GET", "/api/v1/studios", 200, defaultResp);
    assertThat(studioService.lastPageRequest)
        .isEqualTo(new StudioPageRequest(false, 20, Optional.empty()));
    assertThat(defaultResp.getHeader(X_TRACE_ID)).isEqualTo(VALID_TRACE_ID);

    var filteredResp = performGet("/api/v1/studios?mine=true&pageSize=2&pageToken=cursor-0");
    assertOpenApi("GET", "/api/v1/studios", 200, filteredResp);
    assertThat(studioService.lastPageRequest)
        .isEqualTo(new StudioPageRequest(true, 2, Optional.of("cursor-0")));
  }

  @Test
  void listStudios_invalidParamsAndServiceOutcomes_returnOpenApiValidErrors() throws Exception {
    assertOpenApi("GET", "/api/v1/studios", 400, performGet("/api/v1/studios?pageSize=0"));
    assertOpenApi("GET", "/api/v1/studios", 400, performGet("/api/v1/studios?pageSize=101"));
    assertOpenApi("GET", "/api/v1/studios", 400, performGet("/api/v1/studios?pageSize=abc"));
    assertOpenApi("GET", "/api/v1/studios", 400, performGet("/api/v1/studios?mine=invalid"));

    studioService.listResult = new ListStudiosResult.BadRequest("Invalid pageToken.");
    assertOpenApi("GET", "/api/v1/studios", 400, performGet("/api/v1/studios?pageToken=bad"));

    studioService.listResult = new ListStudiosResult.Unauthorized("Auth required.", true);
    var r401 = performGet("/api/v1/studios");
    assertOpenApi("GET", "/api/v1/studios", 401, r401);
    assertThat(r401.getHeader(HttpHeaders.SET_COOKIE)).contains("Max-Age=0");

    studioService.throwOnList = new InvocationRejectedException("busy", studioService);
    assertOpenApi("GET", "/api/v1/studios", 503, performGet("/api/v1/studios"));
  }

  @Test
  void getStudio_byUuidV4AndByAlias_returnsOpenApiValid200WithCanonicalName() throws Exception {
    studioService.fetchResult = new GetStudioResult.Found(sampleStudio("Parlour larps", true));

    var uuidPath = "/api/v1/studios/" + PUBLIC_STUDIO_ID.value();
    var uuidResp = performGet(uuidPath);
    assertOpenApi("GET", uuidPath, 200, uuidResp);
    assertThat(studioService.lastTarget)
        .isEqualTo(new StudioResourceTarget.ByPublicId(PUBLIC_STUDIO_ID));

    var aliasPath = "/api/v1/studios/emerald-troupe";
    var aliasResp = performGet(aliasPath);
    assertOpenApi("GET", aliasPath, 200, aliasResp);
    assertThat(studioService.lastTarget).isEqualTo(new StudioResourceTarget.ByAlias(STUDIO_ALIAS));
    assertThat(aliasResp.getContentAsString(StandardCharsets.UTF_8))
        .contains("\"name\":\"studios/" + PUBLIC_STUDIO_ID.value() + "\"");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "01960b6a-7e20-7c10-8000-000000000010",
        "1st-guild",
        "admin",
        "studios",
        "Bad_Slug",
        "abcdef0123456789abcdef0123456789"
      })
  void getStudio_invalidTargetIdentifier_returnsOpenApiValid400(String rawStudio) throws Exception {
    var path = "/api/v1/studios/" + rawStudio;

    assertOpenApi("GET", path, 400, performGet(path));
    assertThat(studioService.lastTarget).isNull();
  }

  @Test
  void getStudio_notFoundUnauthorizedAndServerErrors_returnOpenApiValidProblems() throws Exception {
    var aliasPath = "/api/v1/studios/missing-troupe";

    studioService.fetchResult = new GetStudioResult.NotFound("Studio not found.");
    var r404 = performGet(aliasPath);
    assertOpenApi("GET", aliasPath, 404, r404);
    assertThat(r404.getContentAsString(StandardCharsets.UTF_8))
        .contains("\"instance\":\"/api/v1/studios/missing-troupe\"");

    studioService.fetchResult = new GetStudioResult.Unauthorized("Auth required.", false);
    assertOpenApi("GET", aliasPath, 401, performGet(aliasPath));

    studioService.throwOnFetch = new IllegalStateException("secret-db-err");
    var r500 = performGet(aliasPath);
    assertOpenApi("GET", aliasPath, 500, r500);
    assertThat(r500.getContentAsString(StandardCharsets.UTF_8)).doesNotContain("secret-db-err");

    studioService.throwOnFetch = new InvocationRejectedException("busy", studioService);
    assertOpenApi("GET", aliasPath, 503, performGet(aliasPath));
  }

  private static StudioResponse sampleStudio(
      @Nullable String description, boolean viewerIsStudioAdmin) {
    return new StudioResponse(
        StudioResponse.canonicalName(PUBLIC_STUDIO_ID),
        STUDIO_ALIAS,
        "Emerald Troupe",
        description,
        viewerIsStudioAdmin,
        SAMPLE_TIME,
        SAMPLE_TIME);
  }

  private MockHttpServletResponse performGet(String uri) throws Exception {
    return mockMvc
        .perform(get(uri).with(authentication(TestApiSecurityConfiguration.sampleAuthentication())))
        .andReturn()
        .getResponse();
  }

  private MockHttpServletResponse performPostJson(String body) throws Exception {
    return mockMvc
        .perform(
            post("/api/v1/studios")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body)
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
    ConfigurableStudioService studioService() {
      return new ConfigurableStudioService();
    }

    @Bean
    StudioInviteService studioInviteService() {
      return TestProfileStubs.emptyStudioInviteService();
    }

    @Bean
    StudioRequestService studioRequestService() {
      return TestProfileStubs.emptyStudioRequestService();
    }
  }

  static final class ConfigurableStudioService implements StudioService {
    private @Nullable TaytAuthenticatedPrincipal lastPrincipal;
    private @Nullable CreateStudioCommand lastCreateCommand;
    private @Nullable StudioPageRequest lastPageRequest;
    private @Nullable StudioResourceTarget lastTarget;
    private CreateStudioResult createResult = new CreateStudioResult.Forbidden("Forbidden.");
    private ListStudiosResult listResult =
        new ListStudiosResult.Success(new ListStudiosResponse(ImmutableList.of(), ""));
    private GetStudioResult fetchResult = new GetStudioResult.NotFound("Not found.");
    private @Nullable RuntimeException throwOnCreate;
    private @Nullable RuntimeException throwOnList;
    private @Nullable RuntimeException throwOnFetch;

    void reset() {
      lastPrincipal = null;
      lastCreateCommand = null;
      lastPageRequest = null;
      lastTarget = null;
      createResult = new CreateStudioResult.Forbidden("Forbidden.");
      listResult = new ListStudiosResult.Success(new ListStudiosResponse(ImmutableList.of(), ""));
      fetchResult = new GetStudioResult.NotFound("Not found.");
      throwOnCreate = null;
      throwOnList = null;
      throwOnFetch = null;
    }

    @Override
    public CreateStudioResult createStudio(
        TaytAuthenticatedPrincipal principal, CreateStudioCommand command) {
      lastPrincipal = principal;
      lastCreateCommand = command;
      if (throwOnCreate != null) {
        throw throwOnCreate;
      }
      return createResult;
    }

    @Override
    public ListStudiosResult listStudios(
        TaytAuthenticatedPrincipal principal, StudioPageRequest pageRequest) {
      lastPrincipal = principal;
      lastPageRequest = pageRequest;
      if (throwOnList != null) {
        throw throwOnList;
      }
      return listResult;
    }

    @Override
    public GetStudioResult fetchStudio(
        TaytAuthenticatedPrincipal principal, StudioResourceTarget target) {
      lastPrincipal = principal;
      lastTarget = target;
      if (throwOnFetch != null) {
        throw throwOnFetch;
      }
      return fetchResult;
    }
  }
}
