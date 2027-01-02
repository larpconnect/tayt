package org.larpconnect.tayt.api.studio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.larpconnect.tayt.api.studio.StudioRequestWebMvcSupport.REQUESTS_PATH;
import static org.larpconnect.tayt.api.studio.StudioRequestWebMvcSupport.REQUEST_ID;
import static org.larpconnect.tayt.api.studio.StudioRequestWebMvcSupport.STUDIO_ID;
import static org.larpconnect.tayt.api.studio.StudioRequestWebMvcSupport.adminApproved;
import static org.larpconnect.tayt.api.studio.StudioRequestWebMvcSupport.adminRejected;
import static org.larpconnect.tayt.api.studio.StudioRequestWebMvcSupport.assertOpenApi;
import static org.larpconnect.tayt.api.studio.StudioRequestWebMvcSupport.performPostEmptyBody;
import static org.larpconnect.tayt.api.studio.StudioRequestWebMvcSupport.performPostJson;
import static org.larpconnect.tayt.api.studio.StudioRequestWebMvcSupport.requesterCancelled;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.larpconnect.tayt.api.TestApiSecurityConfiguration;
import org.larpconnect.tayt.api.studio.StudioRequestWebMvcSupport.ConfigurableStudioRequestService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.resilience.InvocationRejectedException;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest
@ContextConfiguration(classes = StudioRequestWebMvcSupport.SliceConfiguration.class)
final class StudioRequestModerationWebMvcTest {
  private static final String CANCEL_PATH = REQUESTS_PATH + "/" + REQUEST_ID.value() + ":cancel";
  private static final String APPROVE_PATH = REQUESTS_PATH + "/" + REQUEST_ID.value() + ":approve";
  private static final String REJECT_PATH = REQUESTS_PATH + "/" + REQUEST_ID.value() + ":reject";

  private final MockMvc mockMvc;
  private final ConfigurableStudioRequestService requestService;

  @Autowired
  StudioRequestModerationWebMvcTest(
      MockMvc mockMvc, ConfigurableStudioRequestService requestService) {
    this.mockMvc = mockMvc;
    this.requestService = requestService;
  }

  @BeforeEach
  void reset() {
    requestService.reset();
  }

  @ParameterizedTest
  @MethodSource("emptyActionBodies")
  void cancelStudioRequest_emptyObjectOrEmptyBody_returnsOpenApiValid200(@Nullable String body)
      throws Exception {
    requestService.setCancelResult(new CancelStudioRequestResult.Cancelled(requesterCancelled()));

    var response = performActionPost(CANCEL_PATH, body);

    assertOpenApi("POST", CANCEL_PATH, 200, response);
    assertThat(requestService.lastCancelId()).isEqualTo(REQUEST_ID);
  }

  @ParameterizedTest
  @MethodSource("cancelInvalidInputCases")
  void cancelStudioRequest_invalidPathOrPayload_returnsOpenApiValid400(String path, String body)
      throws Exception {
    var response = performPostJson(mockMvc, path, body);

    assertOpenApi("POST", path, 400, response);
  }

  @ParameterizedTest
  @MethodSource("cancelServiceErrorCases")
  void cancelStudioRequest_serviceErrorOutcomes_returnOpenApiValidProblemDetails(
      CancelStudioRequestResult result, int expectedStatus) throws Exception {
    requestService.setCancelResult(result);

    var response = performPostJson(mockMvc, CANCEL_PATH, "{}");

    assertOpenApi("POST", CANCEL_PATH, expectedStatus, response);
  }

  @ParameterizedTest
  @MethodSource("emptyActionBodies")
  void approveStudioRequest_emptyObjectOrEmptyBody_returnsOpenApiValid200(@Nullable String body)
      throws Exception {
    requestService.setApproveResult(new ApproveStudioRequestResult.Approved(adminApproved()));

    var response = performActionPost(APPROVE_PATH, body);

    assertOpenApi("POST", APPROVE_PATH, 200, response);
    assertThat(response.getContentAsString(StandardCharsets.UTF_8))
        .contains("\"state\":\"APPROVED\"")
        .contains("\"approvedStudio\":\"studios/" + STUDIO_ID.value() + "\"");
  }

  @Test
  void approveStudioRequest_nonUuidPath_returnsOpenApiValid400() throws Exception {
    var badApprovePath = "/api/v1/studioRequests/not-a-uuid:approve";

    var response = performPostJson(mockMvc, badApprovePath, "{}");

    assertOpenApi("POST", badApprovePath, 400, response);
  }

  @ParameterizedTest
  @MethodSource("approveServiceErrorCases")
  void approveStudioRequest_serviceErrorOutcomes_returnOpenApiValidProblemDetails(
      ApproveStudioRequestResult result, int expectedStatus) throws Exception {
    requestService.setApproveResult(result);

    var response = performPostJson(mockMvc, APPROVE_PATH, "{}");

    assertOpenApi("POST", APPROVE_PATH, expectedStatus, response);
  }

  @ParameterizedTest
  @MethodSource("rejectSuccessCases")
  void rejectStudioRequest_validBodyVariants_normalizesCommandAndReturnsOpenApiValid200(
      @Nullable String body, RejectStudioRequestCommand expectedCommand) throws Exception {
    requestService.setRejectResult(new RejectStudioRequestResult.Rejected(adminRejected()));

    var response = performActionPost(REJECT_PATH, body);

    assertOpenApi("POST", REJECT_PATH, 200, response);
    assertThat(requestService.lastRejectCommand()).isEqualTo(expectedCommand);
  }

  @ParameterizedTest
  @MethodSource("rejectInvalidInputCases")
  void rejectStudioRequest_invalidPathOrPayload_returnsOpenApiValid400(String path, String body)
      throws Exception {
    var response = performPostJson(mockMvc, path, body);

    assertOpenApi("POST", path, 400, response);
  }

  @ParameterizedTest
  @MethodSource("rejectServiceErrorCases")
  void rejectStudioRequest_serviceErrorOutcomes_returnOpenApiValidProblemDetails(
      RejectStudioRequestResult result, int expectedStatus) throws Exception {
    requestService.setRejectResult(result);

    var response = performPostJson(mockMvc, REJECT_PATH, "{}");

    assertOpenApi("POST", REJECT_PATH, expectedStatus, response);
  }

  @Test
  void rejectStudioRequest_missingContentType_returnsOpenApiValid415() throws Exception {
    var response =
        mockMvc
            .perform(
                post(REJECT_PATH)
                    .with(authentication(TestApiSecurityConfiguration.sampleAuthentication())))
            .andReturn()
            .getResponse();

    assertOpenApi("POST", REJECT_PATH, 415, response);
    assertThat(response.getContentAsString(StandardCharsets.UTF_8))
        .contains("\"instance\":\"" + REJECT_PATH + "\"");
  }

  @Test
  void rejectStudioRequest_oversizedPayload_returnsOpenApiValid413() throws Exception {
    var oversized = "{\"privateReason\":\"" + "p".repeat(33_000) + "\"}";

    var response = performPostJson(mockMvc, REJECT_PATH, oversized);

    assertOpenApi("POST", REJECT_PATH, 413, response);
    assertThat(response.getContentAsString(StandardCharsets.UTF_8))
        .contains("\"instance\":\"" + REJECT_PATH + "\"");
  }

  @Test
  void rejectStudioRequest_bulkheadRejected_returnsOpenApiValid503() throws Exception {
    requestService.setThrowOnReject(new InvocationRejectedException("busy", new Object()));

    var response = performPostJson(mockMvc, REJECT_PATH, "{}");

    assertOpenApi("POST", REJECT_PATH, 503, response);
    assertThat(response.getContentAsString(StandardCharsets.UTF_8))
        .contains("\"instance\":\"" + REJECT_PATH + "\"");
  }

  private MockHttpServletResponse performActionPost(String path, @Nullable String body)
      throws Exception {
    if (body == null) {
      return performPostEmptyBody(mockMvc, path);
    }
    return performPostJson(mockMvc, path, body);
  }

  private static Stream<Arguments> emptyActionBodies() {
    return Stream.of(Arguments.of("{}"), Arguments.of((Object) null));
  }

  private static Stream<Arguments> cancelInvalidInputCases() {
    return Stream.of(
        Arguments.of("/api/v1/studioRequests/f47ac10b-58cc-4372-a567-0e02b2c3d479:cancel", "{}"),
        Arguments.of(CANCEL_PATH, "{\"extra\":1}"));
  }

  private static Stream<Arguments> cancelServiceErrorCases() {
    return Stream.of(
        Arguments.of(new CancelStudioRequestResult.Unauthorized("Expired.", false), 401),
        Arguments.of(new CancelStudioRequestResult.Forbidden("Not owner."), 403),
        Arguments.of(new CancelStudioRequestResult.NotFound("Not found."), 404),
        Arguments.of(new CancelStudioRequestResult.Conflict("Already terminal."), 409));
  }

  private static Stream<Arguments> approveServiceErrorCases() {
    return Stream.of(
        Arguments.of(new ApproveStudioRequestResult.Unauthorized("Expired.", true), 401),
        Arguments.of(new ApproveStudioRequestResult.Forbidden("Admin required."), 403),
        Arguments.of(new ApproveStudioRequestResult.NotFound("Not found."), 404),
        Arguments.of(new ApproveStudioRequestResult.Conflict("Already terminal."), 409));
  }

  private static Stream<Arguments> rejectSuccessCases() {
    return Stream.of(
        Arguments.of(null, new RejectStudioRequestCommand(Optional.empty(), Optional.empty())),
        Arguments.of("{}", new RejectStudioRequestCommand(Optional.empty(), Optional.empty())),
        Arguments.of(
            "{\"sharedReason\":\" Shared\\r\\nreason \",\"privateReason\":\" Private note \"}",
            new RejectStudioRequestCommand(
                Optional.of("Shared\nreason"), Optional.of("Private note"))));
  }

  private static Stream<Arguments> rejectInvalidInputCases() {
    return Stream.of(
        Arguments.of("/api/v1/studioRequests/not-a-uuid:reject", "{}"),
        Arguments.of(REJECT_PATH, "{\"sharedReason\":\"" + "s".repeat(501) + "\"}"),
        Arguments.of(REJECT_PATH, "{\"extra\":\"no\"}"));
  }

  private static Stream<Arguments> rejectServiceErrorCases() {
    return Stream.of(
        Arguments.of(new RejectStudioRequestResult.BadRequest("Invalid reason."), 400),
        Arguments.of(new RejectStudioRequestResult.Unauthorized("Expired.", true), 401),
        Arguments.of(new RejectStudioRequestResult.Forbidden("Admin required."), 403),
        Arguments.of(new RejectStudioRequestResult.NotFound("Not found."), 404),
        Arguments.of(new RejectStudioRequestResult.Conflict("Already terminal."), 409));
  }
}
