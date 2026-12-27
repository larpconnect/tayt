package org.larpconnect.tayt.api.profile;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableList;
import java.nio.charset.StandardCharsets;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.api.ApiModuleConfiguration;
import org.larpconnect.tayt.api.auth.AuthService;
import org.larpconnect.tayt.common.id.EntityId;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.availability.ApplicationAvailabilityBean;
import org.springframework.boot.health.registry.DefaultHealthContributorRegistry;
import org.springframework.boot.resttestclient.autoconfigure.AutoConfigureRestTestClient;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.resilience.InvocationRejectedException;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.client.EntityExchangeResult;
import org.springframework.test.web.servlet.client.RestTestClient;

@WebMvcTest
@AutoConfigureRestTestClient
@ContextConfiguration(classes = PronounPresetWebMvcTest.SliceConfiguration.class)
final class PronounPresetWebMvcTest {
  private static final String MDC_TRACE_ID_KEY = "traceId";
  private static final String X_TRACE_ID = "X-Trace-Id";
  private static final PublicUserId UUID_V4_ID =
      PublicUserId.parse("f47ac10b-58cc-4372-a567-0e02b2c3d479");
  private static final EntityId PRESET_ID = EntityId.parse("01a2afa5-ac00-7000-8000-000000000001");
  private static final String VALID_TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";

  private final RestTestClient restTestClient;
  private final ConfigurablePronounPresetService presetService;
  private final OpenApiContractValidator contractValidator =
      OpenApiContractValidator.fromDefaultClasspath();

  @Autowired
  PronounPresetWebMvcTest(
      RestTestClient restTestClient, ConfigurablePronounPresetService presetService) {
    this.restTestClient = restTestClient;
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
  void listPronounPresets_paginatedPage_returnsOpenApiValid200WithTraceHeader() {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    var preset =
        new PronounPresetResponse(PronounPresetResponse.canonicalName(PRESET_ID), "he/him");
    var nextToken = PronounPresetPageRequest.encodePageToken(3);
    presetService.listResult =
        new ListPronounPresetsResult.Success(
            new ListPronounPresetsResponse(ImmutableList.of(preset), nextToken));

    var result =
        restTestClient
            .get()
            .uri("/api/v1/pronounPresets?pageSize=3")
            .header(HttpHeaders.COOKIE, "tayt_session=tok-3")
            .exchange()
            .expectBody()
            .returnResult();

    assertOpenApi("GET", "/api/v1/pronounPresets", 200, result);
    assertThat(presetService.lastPageRequest).isEqualTo(new PronounPresetPageRequest(3, 0));
    assertThat(result.getResponseHeaders().getFirst(X_TRACE_ID)).isEqualTo(VALID_TRACE_ID);
  }

  @Test
  void listPronounPresets_negativePageSize_returnsOpenApiValid400() {
    var result = get("/api/v1/pronounPresets?pageSize=-1");

    assertOpenApi("GET", "/api/v1/pronounPresets", 400, result);
  }

  @Test
  void listPronounPresets_nonIntegerPageSize_returnsOpenApiValid400() {
    var result = get("/api/v1/pronounPresets?pageSize=abc");

    assertOpenApi("GET", "/api/v1/pronounPresets", 400, result);
  }

  @Test
  void listPronounPresets_serviceBadRequest_returnsOpenApiValid400() {
    presetService.listResult = new ListPronounPresetsResult.BadRequest("Offset out of range.");

    var result = get("/api/v1/pronounPresets");

    assertOpenApi("GET", "/api/v1/pronounPresets", 400, result);
  }

  @Test
  void listPronounPresets_staleSession_returnsOpenApiValid401AndClearsSessionCookie() {
    presetService.listResult = new ListPronounPresetsResult.Unauthorized("No auth.", true);

    var result = get("/api/v1/pronounPresets");

    assertOpenApi("GET", "/api/v1/pronounPresets", 401, result);
    assertThat(result.getResponseHeaders().getFirst(HttpHeaders.SET_COOKIE))
        .contains("tayt_session=", "Max-Age=0");
  }

  @Test
  void listPronounPresets_invocationRejected_returnsOpenApiValid503WithRetryAfter() {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    presetService.throwOnList = new InvocationRejectedException("busy", presetService);

    var result = get("/api/v1/pronounPresets");

    assertOpenApi("GET", "/api/v1/pronounPresets", 503, result);
    assertThat(result.getResponseHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
    assertThat(result.getResponseHeaders().getFirst(X_TRACE_ID)).isEqualTo(VALID_TRACE_ID);
  }

  @Test
  void getPronounPreset_found_returnsOpenApiValid200() {
    var preset =
        new PronounPresetResponse(PronounPresetResponse.canonicalName(PRESET_ID), "he/him");
    presetService.fetchResult = new GetPronounPresetResult.Found(preset);
    var presetPath = "/api/v1/pronounPresets/" + PRESET_ID.value();

    var result = get(presetPath);

    assertOpenApi("GET", presetPath, 200, result);
    assertThat(presetService.lastPresetId).isEqualTo(PRESET_ID);
  }

  @Test
  void getPronounPreset_uuidV4Identifier_returnsOpenApiValid400() {
    var badPath = "/api/v1/pronounPresets/" + UUID_V4_ID.value();

    var result = get(badPath);

    assertOpenApi("GET", badPath, 400, result);
  }

  @Test
  void getPronounPreset_missingId_returnsOpenApiValid404() {
    presetService.fetchResult = new GetPronounPresetResult.NotFound("Preset not found.");
    var presetPath = "/api/v1/pronounPresets/" + PRESET_ID.value();

    var result = get(presetPath);

    assertOpenApi("GET", presetPath, 404, result);
  }

  @Test
  void getPronounPreset_unauthenticated_returnsOpenApiValid401WithoutSetCookie() {
    presetService.fetchResult = new GetPronounPresetResult.Unauthorized("Auth required.", false);
    var presetPath = "/api/v1/pronounPresets/" + PRESET_ID.value();

    var result = get(presetPath);

    assertOpenApi("GET", presetPath, 401, result);
    assertThat(result.getResponseHeaders().get(HttpHeaders.SET_COOKIE)).isNull();
  }

  @Test
  void getPronounPreset_unexpectedFailure_returnsOpenApiValid500WithoutLeakingDetails() {
    presetService.throwOnFetch = new IllegalStateException("secret-cache-error");
    var presetPath = "/api/v1/pronounPresets/" + PRESET_ID.value();

    var result = get(presetPath);

    assertOpenApi("GET", presetPath, 500, result);
    assertThat(readUtf8(result.getResponseBodyContent())).doesNotContain("secret-cache-error");
  }

  @Test
  void getPronounPreset_invocationRejected_returnsOpenApiValid503WithRetryAfter() {
    presetService.throwOnFetch = new InvocationRejectedException("busy", presetService);
    var presetPath = "/api/v1/pronounPresets/" + PRESET_ID.value();

    var result = get(presetPath);

    assertOpenApi("GET", presetPath, 503, result);
    assertThat(result.getResponseHeaders().getFirst(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
  }

  private EntityExchangeResult<byte[]> get(String uri) {
    return restTestClient.get().uri(uri).exchange().expectBody().returnResult();
  }

  private void assertOpenApi(
      String method, String path, int expectedStatus, EntityExchangeResult<byte[]> result) {
    assertThat(result.getStatus().value()).isEqualTo(expectedStatus);
    var mediaType = result.getResponseHeaders().getContentType();
    contractValidator.assertValidResponse(
        method,
        path,
        expectedStatus,
        mediaType == null ? null : mediaType.toString(),
        readUtf8(result.getResponseBodyContent()),
        OpenApiContractValidator.headerMap(result.getResponseHeaders().headerSet()));
  }

  private static String readUtf8(byte @Nullable [] bytes) {
    return bytes == null ? "" : new String(bytes, StandardCharsets.UTF_8);
  }

  @Configuration(proxyBeanMethods = false)
  @Import(ApiModuleConfiguration.class)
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
    AuthService authService() {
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
  }

  static final class ConfigurablePronounPresetService implements PronounPresetService {
    private @Nullable PronounPresetPageRequest lastPageRequest;
    private @Nullable EntityId lastPresetId;
    private ListPronounPresetsResult listResult =
        new ListPronounPresetsResult.Unauthorized("No auth.", false);
    private GetPronounPresetResult fetchResult =
        new GetPronounPresetResult.Unauthorized("No auth.", false);
    private @Nullable RuntimeException throwOnList;
    private @Nullable RuntimeException throwOnFetch;

    void reset() {
      lastPageRequest = null;
      lastPresetId = null;
      listResult = new ListPronounPresetsResult.Unauthorized("No auth.", false);
      fetchResult = new GetPronounPresetResult.Unauthorized("No auth.", false);
      throwOnList = null;
      throwOnFetch = null;
    }

    @Override
    public ListPronounPresetsResult listPronounPresets(
        @Nullable String rawSessionToken, PronounPresetPageRequest pageRequest) {
      lastPageRequest = pageRequest;
      if (throwOnList != null) {
        throw throwOnList;
      }
      return listResult;
    }

    @Override
    public GetPronounPresetResult fetchPronounPreset(
        @Nullable String rawSessionToken, EntityId pronounPresetId) {
      lastPresetId = pronounPresetId;
      if (throwOnFetch != null) {
        throw throwOnFetch;
      }
      return fetchResult;
    }
  }
}
