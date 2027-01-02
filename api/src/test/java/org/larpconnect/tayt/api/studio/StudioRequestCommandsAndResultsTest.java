package org.larpconnect.tayt.api.studio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableList;
import java.time.Instant;
import java.util.Optional;
import java.util.stream.IntStream;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioRequestId;

final class StudioRequestCommandsAndResultsTest {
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

  @Test
  void studioRequest_invalidRequesterAdminFields_throwsIllegalArgumentException() {
    assertInvalid(
        () -> withAdminFields(StudioRequestState.PENDING, null, "Morgan", null, null, null, null));
    assertInvalid(
        () -> withAdminFields(StudioRequestState.PENDING, null, null, "a@b.co", null, null, null));
    assertInvalid(() ->
        withAdminFields(
            StudioRequestState.PENDING, REQUESTER_NAME, null, "a@b.co", null, null, null));
    assertInvalid(() ->
        withAdminFields(
            StudioRequestState.PENDING, REQUESTER_NAME, "Morgan", null, null, null, null));
    assertInvalid(() ->
        withAdminFields(
            StudioRequestState.PENDING, "users/bad", "Morgan", "a@b.co", null, null, null));
    assertInvalid(() ->
        withAdminFields(
            StudioRequestState.PENDING, REQUESTER_NAME, " ", "a@b.co", null, null, null));
    assertInvalid(() -> withRequesterEmail("ab"));
    assertInvalid(() -> withRequesterEmail("UPPER@b.co"));
    assertInvalid(() -> withRequesterEmail("a@b"));
    assertInvalid(() -> withRequesterEmail("@b.co"));
    assertInvalid(() -> withRequesterEmail("a@b@c.co"));
    assertInvalid(() -> withRequesterEmail("a@.b.co"));
    assertInvalid(() -> withRequesterEmail("a@b.co."));
    assertInvalid(() -> withRequesterEmail("a@b..co"));
    assertInvalid(() -> withRequesterEmail("a b@c.co"));
    assertInvalid(() -> withRequesterEmail("a\u202E@c.co"));
    assertInvalid(() -> withRequesterEmail("a".repeat(243) + "@example.org"));

    var maxLengthEmail = "a".repeat(242) + "@example.org";
    assertThat(withRequesterEmail(maxLengthEmail).requesterEmail()).isEqualTo(maxLengthEmail);
  }

  @Test
  void studioRequest_invalidDecidedByOrPrivateReasonLeak_throwsIllegalArgumentException() {
    assertInvalid(
        () -> withAdminFields(StudioRequestState.REJECTED, null, null, null, "secret", null, null));
    assertInvalid(() ->
        withAdminFields(
            StudioRequestState.APPROVED, null, null, null, null, ADMIN_NAME, "ops@b.co"));
    assertInvalid(() -> withDecidedBy(StudioRequestState.APPROVED, null, "ops@b.co"));
    assertInvalid(() -> withDecidedBy(StudioRequestState.APPROVED, ADMIN_NAME, null));
    assertInvalid(() -> withDecidedBy(StudioRequestState.PENDING, ADMIN_NAME, "ops@b.co"));
    assertInvalid(() -> withDecidedBy(StudioRequestState.CANCELLED, ADMIN_NAME, "ops@b.co"));
    assertInvalid(() -> withDecidedBy(StudioRequestState.APPROVED, "users/bad", "ops@b.co"));
    assertInvalid(() -> withDecidedBy(StudioRequestState.APPROVED, ADMIN_NAME, "BAD@b.co"));
  }

  private static StudioRequest withDecidedBy(
      StudioRequestState state, @Nullable String decidedBy, @Nullable String decidedByEmail) {
    return withAdminFields(
        state, REQUESTER_NAME, "Morgan", "a@b.co", null, decidedBy, decidedByEmail);
  }

  @Test
  void commandsPageRequestsAndListBounds_validAndInvalidInputs_enforceInvariants() {
    var createCmd =
        new CreateStudioRequestCommand(
            "Lantern Guild", ALIAS, Optional.of("Desc"), Optional.of("Note"));
    assertThat(createCmd.displayName()).isEqualTo("Lantern Guild");
    assertInvalid(
        () -> new CreateStudioRequestCommand(" ", ALIAS, Optional.empty(), Optional.empty()));
    assertInvalid(() ->
        new CreateStudioRequestCommand(
            "Lantern", ALIAS, Optional.of("a".repeat(2001)), Optional.empty()));
    assertInvalid(() ->
        new CreateStudioRequestCommand(
            "Lantern", ALIAS, Optional.empty(), Optional.of("a".repeat(1001))));
    assertInvalid(
        () -> new RejectStudioRequestCommand(Optional.of("a".repeat(501)), Optional.empty()));
    assertInvalid(
        () -> new RejectStudioRequestCommand(Optional.empty(), Optional.of("a".repeat(1001))));

    var page =
        new StudioRequestPageRequest(
            true, Optional.of(StudioRequestState.PENDING), 20, Optional.of("cursor-1"));
    assertThat(page.mineOnly()).isTrue();
    assertInvalid(() -> new StudioRequestPageRequest(false, Optional.empty(), 0, Optional.empty()));
    assertInvalid(
        () -> new StudioRequestPageRequest(false, Optional.empty(), 101, Optional.empty()));
    assertInvalid(
        () -> new StudioRequestPageRequest(false, Optional.empty(), 20, Optional.of("bad token")));

    var pending = StudioRequestDtosTest.requesterPending(null, null);
    var tooMany =
        IntStream.range(0, 101)
            .mapToObj(ignored -> pending)
            .collect(ImmutableList.toImmutableList());
    assertInvalid(() -> new ListStudioRequestsResponse(tooMany, null));
    assertInvalid(() -> new ListStudioRequestsResponse(ImmutableList.of(), "bad token"));
    assertInvalid(() -> new ListStudioRequestsResponse(ImmutableList.of(), "a".repeat(257)));
  }

  @Test
  void resultRecords_invalidProblemDetail_throwsIllegalArgumentException() {
    assertInvalid(() -> new CreateStudioRequestResult.BadRequest(" "));
    assertInvalid(() -> new CreateStudioRequestResult.Unauthorized(" ", false));
    assertInvalid(() -> new CreateStudioRequestResult.Forbidden("Bad\nDetail"));
    assertInvalid(() -> new CreateStudioRequestResult.Conflict(" "));
    assertInvalid(() -> new ListStudioRequestsResult.BadRequest(" "));
    assertInvalid(() -> new ListStudioRequestsResult.Unauthorized(" ", true));
    assertInvalid(() -> new ListStudioRequestsResult.Forbidden(" "));
    assertInvalid(() -> new CancelStudioRequestResult.Unauthorized(" ", false));
    assertInvalid(() -> new CancelStudioRequestResult.Forbidden(" "));
    assertInvalid(() -> new CancelStudioRequestResult.NotFound(" "));
    assertInvalid(() -> new CancelStudioRequestResult.Conflict(" "));
    assertInvalid(() -> new ApproveStudioRequestResult.Unauthorized(" ", true));
    assertInvalid(() -> new ApproveStudioRequestResult.Forbidden(" "));
    assertInvalid(() -> new ApproveStudioRequestResult.NotFound(" "));
    assertInvalid(() -> new ApproveStudioRequestResult.Conflict(" "));
    assertInvalid(() -> new RejectStudioRequestResult.BadRequest(" "));
    assertInvalid(() -> new RejectStudioRequestResult.Unauthorized(" ", false));
    assertInvalid(() -> new RejectStudioRequestResult.Forbidden(" "));
    assertInvalid(() -> new RejectStudioRequestResult.NotFound(" "));
    assertInvalid(() -> new RejectStudioRequestResult.Conflict(" "));
  }

  private static StudioRequest withRequesterEmail(String email) {
    return withAdminFields(
        StudioRequestState.PENDING, REQUESTER_NAME, "Morgan", email, null, null, null);
  }

  private static StudioRequest withAdminFields(
      StudioRequestState state,
      @Nullable String requester,
      @Nullable String requesterDisplayName,
      @Nullable String requesterEmail,
      @Nullable String privateReason,
      @Nullable String decidedBy,
      @Nullable String decidedByEmail) {
    return new StudioRequest(
        REQUEST_NAME,
        state,
        "Lantern Guild",
        ALIAS,
        null,
        null,
        CREATE_TIME,
        state == StudioRequestState.APPROVED ? DECISION_TIME : null,
        state == StudioRequestState.REJECTED ? DECISION_TIME : null,
        state == StudioRequestState.CANCELLED ? DECISION_TIME : null,
        null,
        state == StudioRequestState.APPROVED ? STUDIO_NAME : null,
        state == StudioRequestState.APPROVED ? ALIAS : null,
        requester,
        requesterDisplayName,
        requesterEmail,
        privateReason,
        decidedBy,
        decidedByEmail);
  }

  private static void assertInvalid(Runnable action) {
    assertThatThrownBy(action::run).isInstanceOf(IllegalArgumentException.class);
  }
}
