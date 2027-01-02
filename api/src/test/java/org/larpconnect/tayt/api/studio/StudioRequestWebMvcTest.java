package org.larpconnect.tayt.api.studio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.larpconnect.tayt.api.studio.StudioRequestWebMvcSupport.ALIAS;
import static org.larpconnect.tayt.api.studio.StudioRequestWebMvcSupport.REQUESTS_PATH;
import static org.larpconnect.tayt.api.studio.StudioRequestWebMvcSupport.REQUEST_ID;
import static org.larpconnect.tayt.api.studio.StudioRequestWebMvcSupport.adminRejected;
import static org.larpconnect.tayt.api.studio.StudioRequestWebMvcSupport.assertOpenApi;
import static org.larpconnect.tayt.api.studio.StudioRequestWebMvcSupport.performGet;
import static org.larpconnect.tayt.api.studio.StudioRequestWebMvcSupport.performPostJson;
import static org.larpconnect.tayt.api.studio.StudioRequestWebMvcSupport.requesterPending;
import static org.larpconnect.tayt.api.studio.StudioRequestWebMvcSupport.requesterRejected;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.google.common.collect.ImmutableList;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.larpconnect.tayt.api.TestApiSecurityConfiguration;
import org.larpconnect.tayt.api.studio.StudioRequestWebMvcSupport.ConfigurableStudioRequestService;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.resilience.InvocationRejectedException;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest
@ContextConfiguration(classes = StudioRequestWebMvcSupport.SliceConfiguration.class)
final class StudioRequestWebMvcTest {
  private static final String MDC_TRACE_ID_KEY = "traceId";
  private static final String X_TRACE_ID = "X-Trace-Id";
  private static final String VALID_TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
  private static final String VALID_CREATE_JSON =
      "{\"displayName\":\"Lantern Guild\",\"alias\":\"lantern-guild\"}";

  private final MockMvc mockMvc;
  private final ConfigurableStudioRequestService requestService;

  @Autowired
  StudioRequestWebMvcTest(MockMvc mockMvc, ConfigurableStudioRequestService requestService) {
    this.mockMvc = mockMvc;
    this.requestService = requestService;
  }

  @BeforeEach
  void reset() {
    MDC.clear();
    requestService.reset();
  }

  @AfterEach
  void tearDown() {
    MDC.clear();
  }

  @Test
  void createStudioRequest_validPayload_returnsOpenApiValid201WithLocationAndTraceHeader()
      throws Exception {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    requestService.setCreateResult(new CreateStudioRequestResult.Created(requesterPending()));
    var payload =
        "{\"displayName\":\" Lantern Guild \",\"alias\":\"lantern-guild\","
            + "\"description\":\"Chamber larps\\r\\nLine 2\","
            + "\"requestNote\":\"Monthly runs\"}";

    var created = performPostJson(mockMvc, REQUESTS_PATH, payload);

    assertOpenApi("POST", REQUESTS_PATH, 201, created);
    assertThat(created.getHeader(HttpHeaders.LOCATION))
        .isEqualTo("/api/v1/studioRequests/" + REQUEST_ID.value());
    assertThat(created.getHeader(X_TRACE_ID)).isEqualTo(VALID_TRACE_ID);
    assertThat(requestService.lastCreateCommand())
        .isEqualTo(
            new CreateStudioRequestCommand(
                "Lantern Guild",
                ALIAS,
                Optional.of("Chamber larps\nLine 2"),
                Optional.of("Monthly runs")));
  }

  @ParameterizedTest
  @ValueSource(strings = {"{\"displayName\":\"   \",\"alias\":\"lantern-guild\"}", "{\"extra\":1}"})
  void createStudioRequest_invalidClientPayloads_returnOpenApiValid400(String jsonBody)
      throws Exception {
    var response = performPostJson(mockMvc, REQUESTS_PATH, jsonBody);

    assertOpenApi("POST", REQUESTS_PATH, 400, response);
  }

  @ParameterizedTest
  @MethodSource("createServiceErrorCases")
  void createStudioRequest_serviceErrorOutcomes_returnOpenApiValidProblemDetails(
      CreateStudioRequestResult result, int expectedStatus) throws Exception {
    requestService.setCreateResult(result);

    var response = performPostJson(mockMvc, REQUESTS_PATH, VALID_CREATE_JSON);

    assertOpenApi("POST", REQUESTS_PATH, expectedStatus, response);
  }

  @Test
  void createStudioRequest_expiredSessionUnauthorized_returns401AndClearsSessionCookie()
      throws Exception {
    requestService.setCreateResult(new CreateStudioRequestResult.Unauthorized("Expired.", true));

    var response = performPostJson(mockMvc, REQUESTS_PATH, VALID_CREATE_JSON);

    assertOpenApi("POST", REQUESTS_PATH, 401, response);
    assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).contains("Max-Age=0");
  }

  @Test
  void createStudioRequest_missingSessionUnauthorized_returns401WithoutClearingCookie()
      throws Exception {
    requestService.setCreateResult(new CreateStudioRequestResult.Unauthorized("Required.", false));

    var response = performPostJson(mockMvc, REQUESTS_PATH, VALID_CREATE_JSON);

    assertOpenApi("POST", REQUESTS_PATH, 401, response);
    assertThat(response.getHeader(HttpHeaders.SET_COOKIE)).isNull();
  }

  @Test
  void createStudioRequest_nonJsonContentType_returnsOpenApiValid415() throws Exception {
    var response =
        mockMvc
            .perform(
                post(REQUESTS_PATH)
                    .contentType(MediaType.TEXT_PLAIN)
                    .content(VALID_CREATE_JSON)
                    .with(authentication(TestApiSecurityConfiguration.sampleAuthentication())))
            .andReturn()
            .getResponse();

    assertOpenApi("POST", REQUESTS_PATH, 415, response);
    assertThat(response.getContentAsString(StandardCharsets.UTF_8))
        .contains("\"instance\":\"/api/v1/studioRequests\"");
  }

  @Test
  void createStudioRequest_oversizedPayload_returnsOpenApiValid413() throws Exception {
    var oversized =
        "{\"displayName\":\"A\",\"alias\":\"lantern\",\"description\":\""
            + "a".repeat(33_000)
            + "\"}";

    var response = performPostJson(mockMvc, REQUESTS_PATH, oversized);

    assertOpenApi("POST", REQUESTS_PATH, 413, response);
    assertThat(response.getContentAsString(StandardCharsets.UTF_8))
        .contains("\"instance\":\"/api/v1/studioRequests\"");
  }

  @Test
  void createStudioRequest_unexpectedRuntimeException_returnsSanitizedOpenApiValid500()
      throws Exception {
    requestService.setThrowOnCreate(new IllegalStateException("secret-db-error"));

    var response = performPostJson(mockMvc, REQUESTS_PATH, VALID_CREATE_JSON);

    assertOpenApi("POST", REQUESTS_PATH, 500, response);
    assertThat(response.getContentAsString(StandardCharsets.UTF_8))
        .doesNotContain("secret-db-error")
        .contains("\"instance\":\"/api/v1/studioRequests\"");
  }

  @Test
  void createStudioRequest_bulkheadRejected_returnsOpenApiValid503WithRetryAfter()
      throws Exception {
    requestService.setThrowOnCreate(new InvocationRejectedException("busy", new Object()));

    var response = performPostJson(mockMvc, REQUESTS_PATH, VALID_CREATE_JSON);

    assertOpenApi("POST", REQUESTS_PATH, 503, response);
    assertThat(response.getHeader(HttpHeaders.RETRY_AFTER)).isEqualTo("1");
    assertThat(response.getContentAsString(StandardCharsets.UTF_8))
        .contains("\"instance\":\"/api/v1/studioRequests\"");
  }

  @Test
  void listStudioRequests_requesterProjection_omitsAdminFieldsAndSetsTraceHeader()
      throws Exception {
    MDC.put(MDC_TRACE_ID_KEY, VALID_TRACE_ID);
    requestService.setListResult(
        new ListStudioRequestsResult.Success(
            new ListStudioRequestsResponse(ImmutableList.of(requesterRejected()), null)));

    var response = performGet(mockMvc, REQUESTS_PATH + "?mine=true&state=REJECTED");

    assertOpenApi("GET", REQUESTS_PATH, 200, response);
    assertThat(response.getHeader(X_TRACE_ID)).isEqualTo(VALID_TRACE_ID);
    assertThat(response.getContentAsString(StandardCharsets.UTF_8))
        .contains("\"sharedRejectionReason\":\"Please use full troupe name\"")
        .doesNotContain("privateRejectionReason")
        .doesNotContain("decidedBy")
        .doesNotContain("requester")
        .doesNotContain("nextPageToken");
    assertThat(requestService.lastPageRequest())
        .isEqualTo(
            new StudioRequestPageRequest(
                true, Optional.of(StudioRequestState.REJECTED), 20, Optional.empty()));
  }

  @Test
  void listStudioRequests_adminProjection_includesAdminFieldsAndNextPageToken() throws Exception {
    requestService.setListResult(
        new ListStudioRequestsResult.Success(
            new ListStudioRequestsResponse(ImmutableList.of(adminRejected()), "cursor-2")));

    var response = performGet(mockMvc, REQUESTS_PATH + "?pageSize=10&pageToken=cursor-1");

    assertOpenApi("GET", REQUESTS_PATH, 200, response);
    assertThat(response.getContentAsString(StandardCharsets.UTF_8))
        .contains("\"privateRejectionReason\":\"Internal moderation note\"")
        .contains("\"decidedByEmail\":\"ops@example.org\"")
        .contains("\"nextPageToken\":\"cursor-2\"");
    assertThat(requestService.lastPageRequest())
        .isEqualTo(
            new StudioRequestPageRequest(false, Optional.empty(), 10, Optional.of("cursor-1")));
  }

  @ParameterizedTest
  @ValueSource(strings = {"?state=INVALID", "?pageSize=0", "?mine=bad"})
  void listStudioRequests_invalidQueryParameters_returnOpenApiValid400(String query)
      throws Exception {
    var response = performGet(mockMvc, REQUESTS_PATH + query);

    assertOpenApi("GET", REQUESTS_PATH, 400, response);
  }

  @ParameterizedTest
  @MethodSource("listServiceErrorCases")
  void listStudioRequests_serviceErrorOutcomes_returnOpenApiValidProblemDetails(
      String query, ListStudioRequestsResult result, int expectedStatus) throws Exception {
    requestService.setListResult(result);

    var response = performGet(mockMvc, REQUESTS_PATH + query);

    assertOpenApi("GET", REQUESTS_PATH, expectedStatus, response);
  }

  @Test
  void listStudioRequests_bulkheadRejected_returnsOpenApiValid503() throws Exception {
    requestService.setThrowOnList(new InvocationRejectedException("busy", new Object()));

    var response = performGet(mockMvc, REQUESTS_PATH);

    assertOpenApi("GET", REQUESTS_PATH, 503, response);
    assertThat(response.getContentAsString(StandardCharsets.UTF_8))
        .contains("\"instance\":\"/api/v1/studioRequests\"");
  }

  private static Stream<Arguments> createServiceErrorCases() {
    return Stream.of(
        Arguments.of(new CreateStudioRequestResult.BadRequest("Invalid request."), 400),
        Arguments.of(new CreateStudioRequestResult.Forbidden("Mode is ADMIN_ONLY."), 403),
        Arguments.of(new CreateStudioRequestResult.Conflict("Alias is already reserved."), 409));
  }

  private static Stream<Arguments> listServiceErrorCases() {
    return Stream.of(
        Arguments.of(
            "?pageToken=stale",
            new ListStudioRequestsResult.BadRequest("pageToken does not match active filter."),
            400),
        Arguments.of("", new ListStudioRequestsResult.Unauthorized("Expired.", true), 401),
        Arguments.of(
            "", new ListStudioRequestsResult.Forbidden("Instance Admin access required."), 403));
  }
}
