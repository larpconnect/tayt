package org.larpconnect.tayt.api.profile;

import static com.google.common.collect.ImmutableMap.toImmutableMap;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import java.nio.charset.StandardCharsets;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.api.ApiModuleConfiguration;
import org.larpconnect.tayt.api.TestApiSecurityConfiguration;
import org.larpconnect.tayt.api.TestOpenApiValidators;
import org.larpconnect.tayt.api.auth.AuthSessionService;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.api.studio.StudioInviteService;
import org.larpconnect.tayt.api.studio.StudioRequestService;
import org.larpconnect.tayt.api.studio.StudioService;
import org.larpconnect.tayt.common.id.EntityId;
import org.larpconnect.tayt.common.id.PublicUserId;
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
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.resilience.InvocationRejectedException;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest
@ContextConfiguration(classes = PronounPresetWebMvcTest.SliceConfiguration.class)
final class PronounPresetWebMvcTest {
  private static final String MDC_TRACE_ID_KEY = "traceId";
  private static final String X_TRACE_ID = "X-Trace-Id";
  private static final PublicUserId UUID_V4_ID = TestApiSecurityConfiguration.SAMPLE_PUBLIC_USER_ID;
  private static final EntityId PRESET_ID = EntityId.parse("01a2afa5-ac00-7000-8000-000000000001");
  private static final String VALID_TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

  private final MockMvc mockMvc;
  private final ConfigurablePronounPresetService presetService;
  private static final OpenApiContractValidator contractValidator =
      TestOpenApiValidators.defaultValidator();

  @Autowired
  PronounPresetWebMvcTest(MockMvc mockMvc, ConfigurablePronounPresetService presetService) {
    this.mockMvc = mockMvc;
    this.presetService = presetService;
  }

  @BeforeEach
  void reset() {
    MDC.clear();
    presetService.reset();
  }

  @AfterEach
  void clearMdc() {
    MDC.clear();
  }

  @Test
  void listPronounPresets_paginatedPage_returnsOpenApiValid200WithTraceHeader() throws Exception {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    var preset =
        new PronounPresetResponse(PronounPresetResponse.canonicalName(PRESET_ID), "he/him");
    var nextToken = PronounPresetPageRequest.encodePageToken(3);
    presetService.listResult =
        new ListPronounPresetsResult.Success(
            new ListPronounPresetsResponse(ImmutableList.of(preset), nextToken));

    var response = performGet("/api/v1/pronounPresets?pageSize=3");

    assertOpenApi("GET", "/api/v1/pronounPresets", 200, response);
    assertThat(presetService.lastPrincipal)
        .isEqualTo(TestApiSecurityConfiguration.SAMPLE_PRINCIPAL);
    assertThat(presetService.lastPageRequest).isEqualTo(new PronounPresetPageRequest(3, 0));
    assertThat(response.getHeader(X_TRACE_ID)).isEqualTo(VALID_TRACE_ID);
  }

  @Test
  void listPronounPresets_validationAndServiceBadRequest_returnsOpenApiValid400() throws Exception {
    assertOpenApi(
        "GET", "/api/v1/pronounPresets", 400, performGet("/api/v1/pronounPresets?pageSize=-1"));
    assertOpenApi(
        "GET", "/api/v1/pronounPresets", 400, performGet("/api/v1/pronounPresets?pageSize=abc"));

    presetService.listResult = new ListPronounPresetsResult.BadRequest("Offset out of range.");
    assertOpenApi("GET", "/api/v1/pronounPresets", 400, performGet("/api/v1/pronounPresets"));
  }

  @Test
  void listPronounPresets_invocationRejected_returnsOpenApiValid503WithRetryAfter()
      throws Exception {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    presetService.throwOnList = new InvocationRejectedException("busy", presetService);

    var response = performGet("/api/v1/pronounPresets");

    assertOpenApi("GET", "/api/v1/pronounPresets", 503, response);
    assertThat(response.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
    assertThat(response.getHeader(X_TRACE_ID)).isEqualTo(VALID_TRACE_ID);
  }

  @Test
  void getPronounPreset_found_returnsOpenApiValid200() throws Exception {
    var preset =
        new PronounPresetResponse(PronounPresetResponse.canonicalName(PRESET_ID), "he/him");
    presetService.fetchResult = new GetPronounPresetResult.Found(preset);
    var presetPath = "/api/v1/pronounPresets/" + PRESET_ID.value();

    var response = performGet(presetPath);

    assertOpenApi("GET", presetPath, 200, response);
    assertThat(presetService.lastPrincipal)
        .isEqualTo(TestApiSecurityConfiguration.SAMPLE_PRINCIPAL);
    assertThat(presetService.lastPresetId).isEqualTo(PRESET_ID);
  }

  @Test
  void getPronounPreset_uuidV4IdentifierAndNotFound_returnsOpenApiValid400And404()
      throws Exception {
    var badPath = "/api/v1/pronounPresets/" + UUID_V4_ID.value();
    assertOpenApi("GET", badPath, 400, performGet(badPath));

    presetService.fetchResult = new GetPronounPresetResult.NotFound("Preset not found.");
    var presetPath = "/api/v1/pronounPresets/" + PRESET_ID.value();
    assertOpenApi("GET", presetPath, 404, performGet(presetPath));
  }

  @Test
  void getPronounPreset_unexpectedFailureAndInvocationRejected_returnsOpenApiValid500And503()
      throws Exception {
    var presetPath = "/api/v1/pronounPresets/" + PRESET_ID.value();
    presetService.throwOnFetch = new IllegalStateException("secret-cache-error");

    var r500 = performGet(presetPath);
    assertOpenApi("GET", presetPath, 500, r500);
    assertThat(r500.getContentAsString(StandardCharsets.UTF_8))
        .doesNotContain("secret-cache-error");

    presetService.throwOnFetch = new InvocationRejectedException("busy", presetService);
    var r503 = performGet(presetPath);
    assertOpenApi("GET", presetPath, 503, r503);
    assertThat(r503.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
  }

  private MockHttpServletResponse performGet(String uri) throws Exception {
    return mockMvc
        .perform(get(uri).with(authentication(TestApiSecurityConfiguration.sampleAuthentication())))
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
    ConfigurablePronounPresetService pronounPresetService() {
      return new ConfigurablePronounPresetService();
    }

    @Bean
    StudioService studioService() {
      return TestProfileStubs.emptyStudioService();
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

  static final class ConfigurablePronounPresetService implements PronounPresetService {
    private @Nullable TaytAuthenticatedPrincipal lastPrincipal;
    private @Nullable PronounPresetPageRequest lastPageRequest;
    private @Nullable EntityId lastPresetId;
    private ListPronounPresetsResult listResult =
        new ListPronounPresetsResult.Success(
            new ListPronounPresetsResponse(ImmutableList.of(), ""));
    private GetPronounPresetResult fetchResult = new GetPronounPresetResult.NotFound("Not found.");
    private @Nullable RuntimeException throwOnList;
    private @Nullable RuntimeException throwOnFetch;

    void reset() {
      lastPrincipal = null;
      lastPageRequest = null;
      lastPresetId = null;
      listResult =
          new ListPronounPresetsResult.Success(
              new ListPronounPresetsResponse(ImmutableList.of(), ""));
      fetchResult = new GetPronounPresetResult.NotFound("Not found.");
      throwOnList = null;
      throwOnFetch = null;
    }

    @Override
    public ListPronounPresetsResult listPronounPresets(
        TaytAuthenticatedPrincipal principal, PronounPresetPageRequest pageRequest) {
      lastPrincipal = principal;
      lastPageRequest = pageRequest;
      if (throwOnList != null) {
        throw throwOnList;
      }
      return listResult;
    }

    @Override
    public GetPronounPresetResult fetchPronounPreset(
        TaytAuthenticatedPrincipal principal, EntityId pronounPresetId) {
      lastPrincipal = principal;
      lastPresetId = pronounPresetId;
      if (throwOnFetch != null) {
        throw throwOnFetch;
      }
      return fetchResult;
    }
  }
}
