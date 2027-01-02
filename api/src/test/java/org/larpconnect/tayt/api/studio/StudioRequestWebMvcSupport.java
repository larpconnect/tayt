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
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.api.ApiModuleConfiguration;
import org.larpconnect.tayt.api.TestApiSecurityConfiguration;
import org.larpconnect.tayt.api.TestOpenApiValidators;
import org.larpconnect.tayt.api.auth.AuthSessionService;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.api.profile.ProfileService;
import org.larpconnect.tayt.api.profile.PronounPresetService;
import org.larpconnect.tayt.api.profile.TestProfileStubs;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioRequestId;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import org.springframework.boot.availability.ApplicationAvailabilityBean;
import org.springframework.boot.health.registry.DefaultHealthContributorRegistry;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.web.servlet.MockMvc;

/** Shared slice configuration, stub service, fixtures, and helpers for Studio request MVC tests. */
final class StudioRequestWebMvcSupport {
  static final StudioRequestId REQUEST_ID =
      StudioRequestId.parse("01960b6a-7e20-7c10-8000-000000000010");
  static final PublicStudioId STUDIO_ID =
      PublicStudioId.parse("f47ac10b-58cc-4372-a567-0e02b2c3d479");
  static final PublicUserId REQUESTER_ID =
      PublicUserId.parse("a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d");
  static final PublicUserId ADMIN_ID = PublicUserId.parse("11111111-2222-4333-8444-555555555555");
  static final StudioAlias ALIAS = StudioAlias.parse("lantern-guild");
  static final Instant CREATE_TIME = Instant.parse("2026-12-30T10:00:00Z");
  static final Instant DECISION_TIME = Instant.parse("2026-12-30T12:00:00Z");
  static final String REQUESTS_PATH = "/api/v1/studioRequests";

  private static final OpenApiContractValidator contractValidator =
      TestOpenApiValidators.defaultValidator();

  private StudioRequestWebMvcSupport() {}

  static MockHttpServletResponse performPostJson(MockMvc mockMvc, String path, String jsonBody)
      throws Exception {
    return mockMvc
        .perform(
            post(path)
                .contentType(MediaType.APPLICATION_JSON)
                .content(jsonBody)
                .with(authentication(TestApiSecurityConfiguration.sampleAuthentication())))
        .andReturn()
        .getResponse();
  }

  static MockHttpServletResponse performPostEmptyBody(MockMvc mockMvc, String path)
      throws Exception {
    return mockMvc
        .perform(
            post(path)
                .contentType(MediaType.APPLICATION_JSON)
                .with(authentication(TestApiSecurityConfiguration.sampleAuthentication())))
        .andReturn()
        .getResponse();
  }

  static MockHttpServletResponse performGet(MockMvc mockMvc, String path) throws Exception {
    return mockMvc
        .perform(
            get(path).with(authentication(TestApiSecurityConfiguration.sampleAuthentication())))
        .andReturn()
        .getResponse();
  }

  static void assertOpenApi(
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

  static StudioRequest requesterPending() {
    return new StudioRequest(
        StudioRequest.canonicalName(REQUEST_ID),
        StudioRequestState.PENDING,
        "Lantern Guild",
        ALIAS,
        "Chamber larps\nLine 2",
        "Monthly runs",
        CREATE_TIME,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null);
  }

  static StudioRequest requesterRejected() {
    return new StudioRequest(
        StudioRequest.canonicalName(REQUEST_ID),
        StudioRequestState.REJECTED,
        "Lantern Guild",
        ALIAS,
        null,
        null,
        CREATE_TIME,
        null,
        DECISION_TIME,
        null,
        "Please use full troupe name",
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null);
  }

  static StudioRequest requesterCancelled() {
    return new StudioRequest(
        StudioRequest.canonicalName(REQUEST_ID),
        StudioRequestState.CANCELLED,
        "Lantern Guild",
        ALIAS,
        null,
        null,
        CREATE_TIME,
        null,
        null,
        DECISION_TIME,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null,
        null);
  }

  static StudioRequest adminApproved() {
    return new StudioRequest(
        StudioRequest.canonicalName(REQUEST_ID),
        StudioRequestState.APPROVED,
        "Lantern Guild",
        ALIAS,
        "Chamber larps",
        "Monthly runs",
        CREATE_TIME,
        DECISION_TIME,
        null,
        null,
        null,
        StudioResponse.canonicalName(STUDIO_ID),
        ALIAS,
        StudioRequest.canonicalUserName(REQUESTER_ID),
        "Morgan",
        "morgan@example.org",
        null,
        StudioRequest.canonicalUserName(ADMIN_ID),
        "ops@example.org");
  }

  static StudioRequest adminRejected() {
    return new StudioRequest(
        StudioRequest.canonicalName(REQUEST_ID),
        StudioRequestState.REJECTED,
        "Lantern Guild",
        ALIAS,
        "Chamber larps",
        "Monthly runs",
        CREATE_TIME,
        null,
        DECISION_TIME,
        null,
        "Please use full troupe name",
        null,
        null,
        StudioRequest.canonicalUserName(REQUESTER_ID),
        "Morgan",
        "morgan@example.org",
        "Internal moderation note",
        StudioRequest.canonicalUserName(ADMIN_ID),
        "ops@example.org");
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
    StudioInviteService studioInviteService() {
      return TestProfileStubs.emptyStudioInviteService();
    }

    @Bean
    ConfigurableStudioRequestService studioRequestService() {
      return new ConfigurableStudioRequestService();
    }
  }

  static final class ConfigurableStudioRequestService implements StudioRequestService {
    private static final ListStudioRequestsResult EMPTY_LIST =
        new ListStudioRequestsResult.Success(
            new ListStudioRequestsResponse(ImmutableList.of(), null));
    private static final CreateStudioRequestResult FORBIDDEN_CREATE =
        new CreateStudioRequestResult.Forbidden("Forbidden.");
    private static final CancelStudioRequestResult NOT_FOUND_CANCEL =
        new CancelStudioRequestResult.NotFound("Not found.");
    private static final ApproveStudioRequestResult NOT_FOUND_APPROVE =
        new ApproveStudioRequestResult.NotFound("Not found.");
    private static final RejectStudioRequestResult NOT_FOUND_REJECT =
        new RejectStudioRequestResult.NotFound("Not found.");

    private @Nullable CreateStudioRequestCommand lastCreateCommand;
    private @Nullable StudioRequestPageRequest lastPageRequest;
    private @Nullable StudioRequestId lastCancelId;
    private @Nullable RejectStudioRequestCommand lastRejectCommand;
    private CreateStudioRequestResult createResult = FORBIDDEN_CREATE;
    private ListStudioRequestsResult listResult = EMPTY_LIST;
    private CancelStudioRequestResult cancelResult = NOT_FOUND_CANCEL;
    private ApproveStudioRequestResult approveResult = NOT_FOUND_APPROVE;
    private RejectStudioRequestResult rejectResult = NOT_FOUND_REJECT;
    private @Nullable RuntimeException throwOnCreate;
    private @Nullable RuntimeException throwOnList;
    private @Nullable RuntimeException throwOnReject;

    void reset() {
      lastCreateCommand = null;
      lastPageRequest = null;
      lastCancelId = null;
      lastRejectCommand = null;
      createResult = FORBIDDEN_CREATE;
      listResult = EMPTY_LIST;
      cancelResult = NOT_FOUND_CANCEL;
      approveResult = NOT_FOUND_APPROVE;
      rejectResult = NOT_FOUND_REJECT;
      throwOnCreate = null;
      throwOnList = null;
      throwOnReject = null;
    }

    void setCreateResult(CreateStudioRequestResult result) {
      this.createResult = result;
    }

    void setListResult(ListStudioRequestsResult result) {
      this.listResult = result;
    }

    void setCancelResult(CancelStudioRequestResult result) {
      this.cancelResult = result;
    }

    void setApproveResult(ApproveStudioRequestResult result) {
      this.approveResult = result;
    }

    void setRejectResult(RejectStudioRequestResult result) {
      this.rejectResult = result;
    }

    void setThrowOnCreate(@Nullable RuntimeException ex) {
      this.throwOnCreate = ex;
    }

    void setThrowOnList(@Nullable RuntimeException ex) {
      this.throwOnList = ex;
    }

    void setThrowOnReject(@Nullable RuntimeException ex) {
      this.throwOnReject = ex;
    }

    @Nullable CreateStudioRequestCommand lastCreateCommand() {
      return lastCreateCommand;
    }

    @Nullable StudioRequestPageRequest lastPageRequest() {
      return lastPageRequest;
    }

    @Nullable StudioRequestId lastCancelId() {
      return lastCancelId;
    }

    @Nullable RejectStudioRequestCommand lastRejectCommand() {
      return lastRejectCommand;
    }

    @Override
    public CreateStudioRequestResult createStudioRequest(
        TaytAuthenticatedPrincipal principal, CreateStudioRequestCommand command) {
      lastCreateCommand = command;
      if (throwOnCreate != null) {
        throw throwOnCreate;
      }
      return createResult;
    }

    @Override
    public ListStudioRequestsResult listStudioRequests(
        TaytAuthenticatedPrincipal principal, StudioRequestPageRequest pageRequest) {
      lastPageRequest = pageRequest;
      if (throwOnList != null) {
        throw throwOnList;
      }
      return listResult;
    }

    @Override
    public CancelStudioRequestResult cancelStudioRequest(
        TaytAuthenticatedPrincipal principal, StudioRequestId studioRequestId) {
      lastCancelId = studioRequestId;
      return cancelResult;
    }

    @Override
    public ApproveStudioRequestResult approveStudioRequest(
        TaytAuthenticatedPrincipal principal, StudioRequestId studioRequestId) {
      return approveResult;
    }

    @Override
    public RejectStudioRequestResult rejectStudioRequest(
        TaytAuthenticatedPrincipal principal,
        StudioRequestId studioRequestId,
        RejectStudioRequestCommand command) {
      lastRejectCommand = command;
      if (throwOnReject != null) {
        throw throwOnReject;
      }
      return rejectResult;
    }
  }
}
