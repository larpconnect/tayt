package org.larpconnect.tayt.api.studio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableList;
import java.net.URI;
import java.time.Instant;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.api.TestOpenApiValidators;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioRequestId;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import tools.jackson.databind.json.JsonMapper;

final class StudioRequestDtosTest {
  private static final StudioRequestId REQUEST_ID =
      StudioRequestId.parse("01960b6a-7e20-7c10-8000-000000000010");
  private static final PublicStudioId STUDIO_ID =
      PublicStudioId.parse("f47ac10b-58cc-4372-a567-0e02b2c3d479");
  private static final PublicUserId REQUESTER_ID =
      PublicUserId.parse("a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d");
  private static final PublicUserId ADMIN_ID =
      PublicUserId.parse("11111111-2222-4333-8444-555555555555");
  private static final StudioAlias ALIAS = StudioAlias.parse("lantern-guild");
  private static final String REQUEST_NAME = StudioRequest.canonicalName(REQUEST_ID);
  private static final String STUDIO_NAME = StudioResponse.canonicalName(STUDIO_ID);
  private static final String REQUESTER_NAME = StudioRequest.canonicalUserName(REQUESTER_ID);
  private static final String ADMIN_NAME = StudioRequest.canonicalUserName(ADMIN_ID);
  private static final Instant CREATE_TIME = Instant.parse("2026-12-30T10:00:00Z");
  private static final Instant DECISION_TIME = Instant.parse("2026-12-30T12:00:00Z");
  private static final JsonMapper jsonMapper = JsonMapper.builder().build();
  private static final OpenApiContractValidator contractValidator =
      TestOpenApiValidators.defaultValidator();

  @Test
  void studioRequest_requesterAndAdminLifecycleStates_serializeClosedOpenApiValidJson() {
    final var requesterPending = requesterPending("Chamber larps\nLine 2", "Monthly Seattle runs");
    final var requesterApproved = approvedWith(DECISION_TIME, null, null, STUDIO_NAME, ALIAS, null);
    final var requesterRejected =
        rejectedWith(
            DECISION_TIME, null, null, null, null, "Please submit under your full troupe name");
    final var requesterCancelled = cancelledWith(DECISION_TIME, null, null, null, null);
    final var adminRejected =
        adminRejected("Please submit under your full troupe name", "Internal ticket #42");

    assertThat(requesterPending.locationUri())
        .isEqualTo(URI.create("/api/v1/studioRequests/" + REQUEST_ID.value()));
    contractValidator.assertValidResponse(
        "POST",
        "/api/v1/studioRequests",
        201,
        "application/json",
        jsonMapper.writeValueAsString(requesterPending));
    contractValidator.assertValidResponse(
        "POST",
        "/api/v1/studioRequests/" + REQUEST_ID.value() + ":cancel",
        200,
        "application/json",
        jsonMapper.writeValueAsString(requesterCancelled));

    assertThat(jsonMapper.writeValueAsString(requesterRejected))
        .contains("\"sharedRejectionReason\":\"Please submit under your full troupe name\"")
        .doesNotContain("privateRejectionReason")
        .doesNotContain("decidedBy")
        .doesNotContain("requester");

    var listNoToken =
        new ListStudioRequestsResponse(
            ImmutableList.of(
                requesterPending, requesterApproved, requesterRejected, requesterCancelled),
            null);
    var listNoTokenJson = jsonMapper.writeValueAsString(listNoToken);
    assertThat(listNoTokenJson).doesNotContain("nextPageToken");
    contractValidator.assertValidResponse(
        "GET", "/api/v1/studioRequests", 200, "application/json", listNoTokenJson);

    var listEmptyNormalized = new ListStudioRequestsResponse(ImmutableList.of(adminRejected), "");
    assertThat(listEmptyNormalized.nextPageToken()).isNull();
    contractValidator.assertValidResponse(
        "GET",
        "/api/v1/studioRequests",
        200,
        "application/json",
        jsonMapper.writeValueAsString(
            new ListStudioRequestsResponse(ImmutableList.of(adminRejected), "cursor-1")));
  }

  @Test
  void rejectDtosAndCommands_toStringAndJsonSerialization_redactPrivateReasonOnlyInToString() {
    var populatedDto = adminRejected("Shared feedback", "Secret moderation note #42");
    var omittedDto = adminRejected(null, null);
    assertThat(populatedDto.toString())
        .contains("privateRejectionReason=[REDACTED]")
        .contains("sharedRejectionReason=Shared feedback")
        .doesNotContain("Secret moderation note #42");
    assertThat(omittedDto.toString()).contains("privateRejectionReason=null");
    assertThat(jsonMapper.writeValueAsString(populatedDto))
        .contains("\"privateRejectionReason\":\"Secret moderation note #42\"");

    var payload = new RejectStudioRequestPayload("Shared", "Top secret note");
    var nullPayload = new RejectStudioRequestPayload(null, null);
    assertThat(payload.toString())
        .contains("privateReason=[REDACTED]")
        .doesNotContain("Top secret note");
    assertThat(nullPayload.toString()).contains("privateReason=null");
    assertThat(jsonMapper.writeValueAsString(payload))
        .contains("\"privateReason\":\"Top secret note\"");

    var command =
        new RejectStudioRequestCommand(Optional.of("Shared"), Optional.of("Top secret note"));
    var emptyCommand = new RejectStudioRequestCommand(Optional.empty(), Optional.empty());
    assertThat(command.toString())
        .contains("privateReason=[REDACTED]")
        .doesNotContain("Top secret note");
    assertThat(emptyCommand.toString()).contains("privateReason=Optional.empty");
  }

  @Test
  void studioRequest_invalidCoreFields_throwsIllegalArgumentException() {
    assertInvalid(() ->
        new StudioRequest(
            "studioRequests/" + STUDIO_ID.value(),
            StudioRequestState.PENDING,
            "Lantern",
            ALIAS,
            null,
            null,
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
            null));
    assertInvalid(() -> requesterWithDisplayName(" "));
    assertInvalid(() -> requesterWithDisplayName(" Lantern "));
    assertInvalid(() -> requesterWithDisplayName("a".repeat(121)));
    assertInvalid(() -> requesterWithDisplayName("Bad\nName"));
    assertInvalid(() -> requesterPending("   ", null));
    assertInvalid(() -> requesterPending(" padded ", null));
    assertInvalid(() -> requesterPending("a".repeat(2001), null));
    assertInvalid(() -> requesterPending("Bad\r\nLine", null));
    assertInvalid(() -> requesterPending(null, "a".repeat(1001)));
    assertInvalid(() -> requesterPending(null, "Bad\tNote"));
  }

  @Test
  void studioRequest_invalidLifecycleCombinations_throwsIllegalArgumentException() {
    assertInvalid(() -> pendingWithTimes(DECISION_TIME, null, null, null, null, null));
    assertInvalid(() -> pendingWithTimes(null, DECISION_TIME, null, null, null, null));
    assertInvalid(() -> pendingWithTimes(null, null, DECISION_TIME, null, null, null));
    assertInvalid(() -> pendingWithTimes(null, null, null, STUDIO_NAME, ALIAS, null));
    assertInvalid(() -> pendingWithTimes(null, null, null, null, null, "shared"));

    assertInvalid(() -> approvedWith(null, null, null, STUDIO_NAME, ALIAS, null));
    assertInvalid(
        () -> approvedWith(CREATE_TIME.minusSeconds(1), null, null, STUDIO_NAME, ALIAS, null));
    assertInvalid(() -> approvedWith(DECISION_TIME, DECISION_TIME, null, STUDIO_NAME, ALIAS, null));
    assertInvalid(() -> approvedWith(DECISION_TIME, null, DECISION_TIME, STUDIO_NAME, ALIAS, null));
    assertInvalid(() -> approvedWith(DECISION_TIME, null, null, null, ALIAS, null));
    assertInvalid(() -> approvedWith(DECISION_TIME, null, null, STUDIO_NAME, null, null));
    assertInvalid(() ->
        approvedWith(DECISION_TIME, null, null, "studios/" + REQUEST_ID.value(), ALIAS, null));
    assertInvalid(() -> approvedWith(DECISION_TIME, null, null, STUDIO_NAME, ALIAS, "shared"));

    assertInvalid(() -> rejectedWith(null, null, null, null, null, null));
    assertInvalid(() -> rejectedWith(CREATE_TIME.minusSeconds(1), null, null, null, null, null));
    assertInvalid(() -> rejectedWith(DECISION_TIME, DECISION_TIME, null, null, null, null));
    assertInvalid(() -> rejectedWith(DECISION_TIME, null, DECISION_TIME, null, null, null));
    assertInvalid(() -> rejectedWith(DECISION_TIME, null, null, STUDIO_NAME, ALIAS, null));
    assertInvalid(() -> rejectedWith(DECISION_TIME, null, null, null, null, "a".repeat(501)));
    assertInvalid(() -> adminRejected(null, "a".repeat(1001)));

    assertInvalid(() -> cancelledWith(null, null, null, null, null));
    assertInvalid(() -> cancelledWith(CREATE_TIME.minusSeconds(1), null, null, null, null));
    assertInvalid(() -> cancelledWith(DECISION_TIME, DECISION_TIME, null, null, null));
    assertInvalid(() -> cancelledWith(DECISION_TIME, null, DECISION_TIME, null, null));
    assertInvalid(() -> cancelledWith(DECISION_TIME, null, null, STUDIO_NAME, null));
    assertInvalid(() -> cancelledWith(DECISION_TIME, null, null, null, "shared"));
  }

  @Test
  void studioRequest_requesterDisplayName_acceptsUpTo200CharsAndRejects201() {
    var length121 = "r".repeat(121);
    var length200 = "r".repeat(200);

    var request121 = adminPendingWithRequesterDisplayName(length121);
    var request200 = adminPendingWithRequesterDisplayName(length200);
    assertThat(request121.requesterDisplayName()).isEqualTo(length121);
    assertThat(request200.requesterDisplayName()).isEqualTo(length200);
    contractValidator.assertValidResponse(
        "GET",
        "/api/v1/studioRequests",
        200,
        "application/json",
        jsonMapper.writeValueAsString(
            new ListStudioRequestsResponse(ImmutableList.of(request121, request200), null)));

    assertInvalid(() -> adminPendingWithRequesterDisplayName("r".repeat(201)));
  }

  static StudioRequest requesterPending(
      @Nullable String description, @Nullable String requestNote) {
    return new StudioRequest(
        REQUEST_NAME,
        StudioRequestState.PENDING,
        "Lantern Guild",
        ALIAS,
        description,
        requestNote,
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

  private static StudioRequest requesterWithDisplayName(String displayName) {
    return new StudioRequest(
        REQUEST_NAME,
        StudioRequestState.PENDING,
        displayName,
        ALIAS,
        null,
        null,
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

  private static StudioRequest pendingWithTimes(
      @Nullable Instant approveTime,
      @Nullable Instant rejectTime,
      @Nullable Instant cancelTime,
      @Nullable String approvedStudio,
      @Nullable StudioAlias approvedAlias,
      @Nullable String sharedReason) {
    return new StudioRequest(
        REQUEST_NAME,
        StudioRequestState.PENDING,
        "Lantern Guild",
        ALIAS,
        null,
        null,
        CREATE_TIME,
        approveTime,
        rejectTime,
        cancelTime,
        sharedReason,
        approvedStudio,
        approvedAlias,
        null,
        null,
        null,
        null,
        null,
        null);
  }

  private static StudioRequest approvedWith(
      @Nullable Instant approveTime,
      @Nullable Instant rejectTime,
      @Nullable Instant cancelTime,
      @Nullable String approvedStudio,
      @Nullable StudioAlias approvedAlias,
      @Nullable String sharedReason) {
    return new StudioRequest(
        REQUEST_NAME,
        StudioRequestState.APPROVED,
        "Lantern Guild",
        ALIAS,
        null,
        null,
        CREATE_TIME,
        approveTime,
        rejectTime,
        cancelTime,
        sharedReason,
        approvedStudio,
        approvedAlias,
        null,
        null,
        null,
        null,
        null,
        null);
  }

  private static StudioRequest rejectedWith(
      @Nullable Instant rejectTime,
      @Nullable Instant approveTime,
      @Nullable Instant cancelTime,
      @Nullable String approvedStudio,
      @Nullable StudioAlias approvedAlias,
      @Nullable String sharedReason) {
    return new StudioRequest(
        REQUEST_NAME,
        StudioRequestState.REJECTED,
        "Lantern Guild",
        ALIAS,
        null,
        null,
        CREATE_TIME,
        approveTime,
        rejectTime,
        cancelTime,
        sharedReason,
        approvedStudio,
        approvedAlias,
        null,
        null,
        null,
        null,
        null,
        null);
  }

  private static StudioRequest cancelledWith(
      @Nullable Instant cancelTime,
      @Nullable Instant approveTime,
      @Nullable Instant rejectTime,
      @Nullable String approvedStudio,
      @Nullable String sharedReason) {
    return new StudioRequest(
        REQUEST_NAME,
        StudioRequestState.CANCELLED,
        "Lantern Guild",
        ALIAS,
        null,
        null,
        CREATE_TIME,
        approveTime,
        rejectTime,
        cancelTime,
        sharedReason,
        approvedStudio,
        null,
        null,
        null,
        null,
        null,
        null,
        null);
  }

  private static StudioRequest adminRejected(
      @Nullable String sharedReason, @Nullable String privateReason) {
    return new StudioRequest(
        REQUEST_NAME,
        StudioRequestState.REJECTED,
        "Lantern Guild",
        ALIAS,
        "Chamber larps",
        "Monthly runs",
        CREATE_TIME,
        null,
        DECISION_TIME,
        null,
        sharedReason,
        null,
        null,
        REQUESTER_NAME,
        "Morgan",
        "morgan@example.org",
        privateReason,
        ADMIN_NAME,
        "ops@example.org");
  }

  private static StudioRequest adminPendingWithRequesterDisplayName(String requesterDisplayName) {
    return new StudioRequest(
        REQUEST_NAME,
        StudioRequestState.PENDING,
        "Lantern Guild",
        ALIAS,
        null,
        null,
        CREATE_TIME,
        null,
        null,
        null,
        null,
        null,
        null,
        REQUESTER_NAME,
        requesterDisplayName,
        "morgan@example.org",
        null,
        null,
        null);
  }

  private static void assertInvalid(Runnable action) {
    assertThatThrownBy(action::run).isInstanceOf(IllegalArgumentException.class);
  }
}
