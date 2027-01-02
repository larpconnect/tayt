package org.larpconnect.tayt.api.studio;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioRequestId;

final class StudioRequestInputValidatorTest {
  private static final StudioRequestId SAMPLE_REQUEST_ID =
      StudioRequestId.parse("01960b6a-7e20-7c10-8000-000000000010");
  private final StudioRequestInputValidator validator = StudioRequestInputValidator.create();

  @Test
  void routeCreate_validNullBlankAndMultilineInputs_normalizesLineEndingsAndTrims() {
    var minimal =
        validator.routeCreate(
            new CreateStudioRequestPayload("  Lantern Guild  ", "lantern-guild", null, "   \r\n "),
            CreateOut::valid,
            CreateOut::invalid);
    assertThat(minimal.command())
        .contains(
            new CreateStudioRequestCommand(
                "Lantern Guild",
                StudioAlias.parse("lantern-guild"),
                Optional.empty(),
                Optional.empty()));

    var full =
        validator.routeCreate(
            new CreateStudioRequestPayload(
                "Lantern Guild",
                "lantern-guild",
                "  Chamber larps\r\nLine 2\rLine 3  ",
                "  Monthly runs\r\nSeattle  "),
            CreateOut::valid,
            CreateOut::invalid);
    assertThat(full.command())
        .contains(
            new CreateStudioRequestCommand(
                "Lantern Guild",
                StudioAlias.parse("lantern-guild"),
                Optional.of("Chamber larps\nLine 2\nLine 3"),
                Optional.of("Monthly runs\nSeattle")));

    var boundary =
        validator.routeCreate(
            new CreateStudioRequestPayload(
                " " + "a".repeat(120) + " ", "lantern-guild", "a".repeat(2000), "b".repeat(1000)),
            CreateOut::valid,
            CreateOut::invalid);
    assertThat(boundary.command())
        .contains(
            new CreateStudioRequestCommand(
                "a".repeat(120),
                StudioAlias.parse("lantern-guild"),
                Optional.of("a".repeat(2000)),
                Optional.of("b".repeat(1000))));
  }

  @Test
  void routeCreate_invalidDisplayNameAliasDescriptionOrNote_routesToInvalid() {
    assertCreateInvalid(new CreateStudioRequestPayload(null, "lantern-guild", null, null));
    assertCreateInvalid(new CreateStudioRequestPayload("   ", "lantern-guild", null, null));
    assertCreateInvalid(
        new CreateStudioRequestPayload("a".repeat(121), "lantern-guild", null, null));
    assertCreateInvalid(new CreateStudioRequestPayload("Bad\nName", "lantern-guild", null, null));
    assertCreateInvalid(new CreateStudioRequestPayload("Bad\tName", "lantern-guild", null, null));
    assertCreateInvalid(
        new CreateStudioRequestPayload("Bad\u202EName", "lantern-guild", null, null));

    assertCreateInvalid(new CreateStudioRequestPayload("Lantern", null, null, null));
    assertCreateInvalid(new CreateStudioRequestPayload("Lantern", "1st-guild", null, null));
    assertCreateInvalid(new CreateStudioRequestPayload("Lantern", "studio-requests", null, null));
    assertCreateInvalid(
        new CreateStudioRequestPayload(
            "Lantern", "a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d", null, null));

    assertCreateInvalid(
        new CreateStudioRequestPayload("Lantern", "lantern-guild", "a".repeat(2001), null));
    assertCreateInvalid(
        new CreateStudioRequestPayload("Lantern", "lantern-guild", "Bad\tDesc", null));
    assertCreateInvalid(
        new CreateStudioRequestPayload("Lantern", "lantern-guild", "Bad\u0000Desc", null));
    assertCreateInvalid(
        new CreateStudioRequestPayload("Lantern", "lantern-guild", "Bad\u202EDesc", null));
    assertCreateInvalid(
        new CreateStudioRequestPayload("Lantern", "lantern-guild", "Bad\u2028Desc", null));

    assertCreateInvalid(
        new CreateStudioRequestPayload("Lantern", "lantern-guild", null, "a".repeat(1001)));
    assertCreateInvalid(
        new CreateStudioRequestPayload("Lantern", "lantern-guild", null, "Bad\tNote"));
    assertCreateInvalid(
        new CreateStudioRequestPayload("Lantern", "lantern-guild", null, "Bad\u0085Note"));
    assertCreateInvalid(
        new CreateStudioRequestPayload("Lantern", "lantern-guild", null, "Bad\u202ENote"));
  }

  @Test
  void routePageRequest_validDefaultsAndAllStates_routesToValid() {
    var defaults =
        validator.routePageRequest(null, null, null, null, PageOut::valid, PageOut::invalid);
    assertThat(defaults.request())
        .contains(
            new StudioRequestPageRequest(
                false,
                Optional.empty(),
                StudioRequestPageRequest.DEFAULT_PAGE_SIZE,
                Optional.empty()));

    for (var state : StudioRequestState.values()) {
      var parsed =
          validator.routePageRequest(
              true, state.name(), 50, "cursor-1", PageOut::valid, PageOut::invalid);
      assertThat(parsed.request())
          .contains(
              new StudioRequestPageRequest(true, Optional.of(state), 50, Optional.of("cursor-1")));
    }

    var emptyToken =
        validator.routePageRequest(false, null, 1, "", PageOut::valid, PageOut::invalid);
    assertThat(emptyToken.request())
        .contains(new StudioRequestPageRequest(false, Optional.empty(), 1, Optional.empty()));
  }

  @Test
  void routePageRequest_invalidParameters_routesToInvalid() {
    assertPageInvalid("", 20, null);
    assertPageInvalid("pending", 20, null);
    assertPageInvalid("UNKNOWN", 20, null);
    assertPageInvalid(null, 0, null);
    assertPageInvalid(null, -1, null);
    assertPageInvalid(null, 101, null);
    assertPageInvalid(null, 20, "bad token");
    assertPageInvalid(null, 20, "bad\ntoken");
    assertPageInvalid(null, 20, "a".repeat(257));
  }

  @Test
  void routeRequestIdAndRouteReject_validBodies_normalizeAndRouteToValid() {
    var rawId = SAMPLE_REQUEST_ID.value().toString();
    assertThat(validator.routeRequestId(rawId, IdOut::valid, IdOut::invalid).requestId())
        .contains(SAMPLE_REQUEST_ID);

    var nullBodyReject = validator.routeReject(rawId, null, RejectOut::valid, RejectOut::invalid);
    assertThat(nullBodyReject.requestId()).contains(SAMPLE_REQUEST_ID);
    assertThat(nullBodyReject.command())
        .contains(new RejectStudioRequestCommand(Optional.empty(), Optional.empty()));

    var blankBodyReject =
        validator.routeReject(
            rawId,
            new RejectStudioRequestPayload("   ", "\r\n"),
            RejectOut::valid,
            RejectOut::invalid);
    assertThat(blankBodyReject.command())
        .contains(new RejectStudioRequestCommand(Optional.empty(), Optional.empty()));

    var populatedReject =
        validator.routeReject(
            rawId,
            new RejectStudioRequestPayload(
                "  Shared line 1\r\nline 2  ", "  Private line 1\rline 2  "),
            RejectOut::valid,
            RejectOut::invalid);
    assertThat(populatedReject.command())
        .contains(
            new RejectStudioRequestCommand(
                Optional.of("Shared line 1\nline 2"), Optional.of("Private line 1\nline 2")));

    var boundaryReject =
        validator.routeReject(
            rawId,
            new RejectStudioRequestPayload("s".repeat(500), "p".repeat(1000)),
            RejectOut::valid,
            RejectOut::invalid);
    assertThat(boundaryReject.command()).isPresent();
  }

  @Test
  void routeReject_invalidUuidOrReasons_routesToInvalidWithExpectedInstance() {
    var rawId = SAMPLE_REQUEST_ID.value().toString();
    var badIdReject =
        validator.routeReject("not-a-uuidv7", null, RejectOut::valid, RejectOut::invalid);
    assertThat(badIdReject.instance()).contains(URI.create("/api/v1/studioRequests"));

    var expectedRejectInstance = URI.create("/api/v1/studioRequests/" + rawId + ":reject");
    var badSharedReject =
        validator.routeReject(
            rawId,
            new RejectStudioRequestPayload("s".repeat(501), null),
            RejectOut::valid,
            RejectOut::invalid);
    assertThat(badSharedReject.instance()).contains(expectedRejectInstance);

    assertRejectInvalid(rawId, new RejectStudioRequestPayload("Bad\tShared", null));
    assertRejectInvalid(rawId, new RejectStudioRequestPayload(null, "Bad\tPrivate"));
    assertRejectInvalid(rawId, new RejectStudioRequestPayload(null, "Bad\u202EPrivate"));
    assertRejectInvalid(rawId, new RejectStudioRequestPayload(null, "p".repeat(1001)));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "not-a-uuid",
        "f47ac10b-58cc-4372-a567-0e02b2c3d479",
        "01960B6A-7E20-7C10-8000-000000000010",
        "01960b6a-7e20-7c10-0000-000000000010"
      })
  void routeRequestId_nonCanonicalUuidV7_routesToInvalid(String rawId) {
    var out = validator.routeRequestId(rawId, IdOut::valid, IdOut::invalid);
    assertThat(out.requestId()).isEmpty();
    assertThat(out.error()).isPresent();
  }

  private void assertCreateInvalid(CreateStudioRequestPayload payload) {
    var out = validator.routeCreate(payload, CreateOut::valid, CreateOut::invalid);
    assertThat(out.command()).isEmpty();
    assertThat(out.error()).isPresent();
  }

  private void assertPageInvalid(@Nullable String state, int pageSize, @Nullable String pageToken) {
    var out =
        validator.routePageRequest(
            false, state, pageSize, pageToken, PageOut::valid, PageOut::invalid);
    assertThat(out.request()).isEmpty();
    assertThat(out.error()).isPresent();
  }

  private void assertRejectInvalid(String rawId, RejectStudioRequestPayload payload) {
    var out = validator.routeReject(rawId, payload, RejectOut::valid, RejectOut::invalid);
    assertThat(out.command()).isEmpty();
    assertThat(out.error()).isPresent();
  }

  private record CreateOut(Optional<CreateStudioRequestCommand> command, Optional<String> error) {
    static CreateOut valid(CreateStudioRequestCommand command) {
      return new CreateOut(Optional.of(command), Optional.empty());
    }

    static CreateOut invalid(String error) {
      return new CreateOut(Optional.empty(), Optional.of(error));
    }
  }

  private record PageOut(Optional<StudioRequestPageRequest> request, Optional<String> error) {
    static PageOut valid(StudioRequestPageRequest request) {
      return new PageOut(Optional.of(request), Optional.empty());
    }

    static PageOut invalid(String error) {
      return new PageOut(Optional.empty(), Optional.of(error));
    }
  }

  private record IdOut(Optional<StudioRequestId> requestId, Optional<String> error) {
    static IdOut valid(StudioRequestId requestId) {
      return new IdOut(Optional.of(requestId), Optional.empty());
    }

    static IdOut invalid(String error) {
      return new IdOut(Optional.empty(), Optional.of(error));
    }
  }

  private record RejectOut(
      Optional<StudioRequestId> requestId,
      Optional<RejectStudioRequestCommand> command,
      Optional<String> error,
      Optional<URI> instance) {
    static RejectOut valid(StudioRequestId requestId, RejectStudioRequestCommand command) {
      return new RejectOut(
          Optional.of(requestId), Optional.of(command), Optional.empty(), Optional.empty());
    }

    static RejectOut invalid(String error, URI instance) {
      return new RejectOut(
          Optional.empty(), Optional.empty(), Optional.of(error), Optional.of(instance));
    }
  }
}
