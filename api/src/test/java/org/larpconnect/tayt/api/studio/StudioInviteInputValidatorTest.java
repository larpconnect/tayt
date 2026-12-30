package org.larpconnect.tayt.api.studio;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.larpconnect.tayt.common.id.StudioInviteId;

final class StudioInviteInputValidatorTest {
  private static final StudioInviteId SAMPLE_INVITE_ID =
      StudioInviteId.parse("01960b6a-7e20-7c10-8000-000000000010");
  private static final String SAMPLE_TOKEN = "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789_-AbCdE";
  private final StudioInviteInputValidator validator = StudioInviteInputValidator.create();

  @Test
  void routeCreate_validAndBlankInputs_normalizesAndTreatsBlankAsOmitted() {
    var empty =
        validator.routeCreate(
            new CreateStudioInviteRequest(null, null), CreateOut::valid, CreateOut::invalid);
    assertThat(empty.command())
        .contains(new CreateStudioInviteCommand(Optional.empty(), Optional.empty()));

    var blanks =
        validator.routeCreate(
            new CreateStudioInviteRequest("   ", ""), CreateOut::valid, CreateOut::invalid);
    assertThat(blanks.command())
        .contains(new CreateStudioInviteCommand(Optional.empty(), Optional.empty()));

    var full =
        validator.routeCreate(
            new CreateStudioInviteRequest("  Director@Example.ORG  ", "  Emerald founder  "),
            CreateOut::valid,
            CreateOut::invalid);
    assertThat(full.command())
        .contains(
            new CreateStudioInviteCommand(
                Optional.of("director@example.org"), Optional.of("Emerald founder")));

    var boundaryLabel = "a".repeat(255);
    var boundary =
        validator.routeCreate(
            new CreateStudioInviteRequest("a".repeat(242) + "@example.org", boundaryLabel),
            CreateOut::valid,
            CreateOut::invalid);
    assertThat(boundary.command())
        .contains(
            new CreateStudioInviteCommand(
                Optional.of("a".repeat(242) + "@example.org"), Optional.of(boundaryLabel)));
  }

  @Test
  void routeCreate_invalidEmailOrLabel_routesToInvalid() {
    assertCreateInvalid(new CreateStudioInviteRequest("not-an-email", null));
    assertCreateInvalid(new CreateStudioInviteRequest("a@b@example.org", null));
    assertCreateInvalid(new CreateStudioInviteRequest("user@localhost", null));
    assertCreateInvalid(new CreateStudioInviteRequest("user name@example.org", null));
    assertCreateInvalid(new CreateStudioInviteRequest("user\u00A0name@example.org", null));
    assertCreateInvalid(new CreateStudioInviteRequest("bad\n@example.org", null));
    assertCreateInvalid(new CreateStudioInviteRequest("bad\u0085@example.org", null));
    assertCreateInvalid(new CreateStudioInviteRequest("bad\u202E@example.org", null));
    assertCreateInvalid(new CreateStudioInviteRequest("a".repeat(244) + "@example.org", null));

    assertCreateInvalid(new CreateStudioInviteRequest(null, "a".repeat(256)));
    assertCreateInvalid(new CreateStudioInviteRequest(null, " " + "a".repeat(255)));
    assertCreateInvalid(new CreateStudioInviteRequest(null, "Bad\nLabel"));
    assertCreateInvalid(new CreateStudioInviteRequest(null, "Bad\rLabel"));
    assertCreateInvalid(new CreateStudioInviteRequest(null, "Bad\tLabel"));
    assertCreateInvalid(new CreateStudioInviteRequest(null, "Bad\u0000Label"));
    assertCreateInvalid(new CreateStudioInviteRequest(null, "Bad\u0085Label"));
    assertCreateInvalid(new CreateStudioInviteRequest(null, "Bad\u202ELabel"));
  }

  @Test
  void routePageRequest_validAndInvalidParameters_routesAppropriately() {
    var defaults = validator.routePageRequest(null, null, PageOut::valid, PageOut::invalid);
    assertThat(defaults.request())
        .contains(
            new StudioInvitePageRequest(
                StudioInvitePageRequest.DEFAULT_PAGE_SIZE, Optional.empty()));

    var explicit = validator.routePageRequest(100, "cursor-1", PageOut::valid, PageOut::invalid);
    assertThat(explicit.request())
        .contains(new StudioInvitePageRequest(100, Optional.of("cursor-1")));

    var emptyToken = validator.routePageRequest(1, "", PageOut::valid, PageOut::invalid);
    assertThat(emptyToken.request()).contains(new StudioInvitePageRequest(1, Optional.empty()));

    assertThat(validator.routePageRequest(0, null, PageOut::valid, PageOut::invalid).error())
        .isPresent();
    assertThat(validator.routePageRequest(-1, null, PageOut::valid, PageOut::invalid).error())
        .isPresent();
    assertThat(validator.routePageRequest(101, null, PageOut::valid, PageOut::invalid).error())
        .isPresent();
    assertThat(
            validator.routePageRequest(20, "bad token", PageOut::valid, PageOut::invalid).error())
        .isPresent();
    assertThat(
            validator
                .routePageRequest(20, "bad\u00A0token", PageOut::valid, PageOut::invalid)
                .error())
        .isPresent();
    assertThat(
            validator
                .routePageRequest(20, "a".repeat(257), PageOut::valid, PageOut::invalid)
                .error())
        .isPresent();
    assertThat(
            validator.routePageRequest(20, "bad\ntoken", PageOut::valid, PageOut::invalid).error())
        .isPresent();
  }

  @Test
  void routeInviteId_canonicalUuidV7AcceptedAndInvalidRejected() {
    var valid =
        validator.routeInviteId(SAMPLE_INVITE_ID.value().toString(), IdOut::valid, IdOut::invalid);
    assertThat(valid.inviteId()).contains(SAMPLE_INVITE_ID);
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
  void routeInviteId_nonCanonicalOrNonUuidV7_routesToInvalid(String rawId) {
    var result = validator.routeInviteId(rawId, IdOut::valid, IdOut::invalid);
    assertThat(result.inviteId()).isEmpty();
    assertThat(result.error()).isPresent();
  }

  @Test
  void routeInspect_validPrintableAndInvalidControlOrBlankTokens_routesAppropriately() {
    var canonical =
        validator.routeInspect(
            new InspectStudioInviteRequest(SAMPLE_TOKEN), InspectOut::valid, InspectOut::invalid);
    assertThat(canonical.command()).contains(new InspectStudioInviteCommand(SAMPLE_TOKEN));

    var non43Char =
        validator.routeInspect(
            new InspectStudioInviteRequest("short-candidate-token"),
            InspectOut::valid,
            InspectOut::invalid);
    assertThat(non43Char.command())
        .contains(new InspectStudioInviteCommand("short-candidate-token"));

    var maxBoundary = "x".repeat(128);
    assertThat(
            validator
                .routeInspect(
                    new InspectStudioInviteRequest(maxBoundary),
                    InspectOut::valid,
                    InspectOut::invalid)
                .command())
        .contains(new InspectStudioInviteCommand(maxBoundary));

    assertInspectInvalid(new InspectStudioInviteRequest(null));
    assertInspectInvalid(new InspectStudioInviteRequest(""));
    assertInspectInvalid(new InspectStudioInviteRequest("   "));
    assertInspectInvalid(new InspectStudioInviteRequest("a".repeat(129)));
    assertInspectInvalid(new InspectStudioInviteRequest("bad\ntoken"));
    assertInspectInvalid(new InspectStudioInviteRequest("bad\u0000token"));
    assertInspectInvalid(new InspectStudioInviteRequest("bad\u0085token"));
    assertInspectInvalid(new InspectStudioInviteRequest("bad\u202Etoken"));
  }

  private void assertCreateInvalid(CreateStudioInviteRequest request) {
    var result = validator.routeCreate(request, CreateOut::valid, CreateOut::invalid);
    assertThat(result.command()).isEmpty();
    assertThat(result.error()).isPresent();
  }

  private void assertInspectInvalid(InspectStudioInviteRequest request) {
    var result = validator.routeInspect(request, InspectOut::valid, InspectOut::invalid);
    assertThat(result.command()).isEmpty();
    assertThat(result.error()).isPresent();
  }

  private record CreateOut(Optional<CreateStudioInviteCommand> command, Optional<String> error) {
    static CreateOut valid(CreateStudioInviteCommand command) {
      return new CreateOut(Optional.of(command), Optional.empty());
    }

    static CreateOut invalid(String error) {
      return new CreateOut(Optional.empty(), Optional.of(error));
    }
  }

  private record PageOut(Optional<StudioInvitePageRequest> request, Optional<String> error) {
    static PageOut valid(StudioInvitePageRequest request) {
      return new PageOut(Optional.of(request), Optional.empty());
    }

    static PageOut invalid(String error) {
      return new PageOut(Optional.empty(), Optional.of(error));
    }
  }

  private record IdOut(Optional<StudioInviteId> inviteId, Optional<String> error) {
    static IdOut valid(StudioInviteId inviteId) {
      return new IdOut(Optional.of(inviteId), Optional.empty());
    }

    static IdOut invalid(String error) {
      return new IdOut(Optional.empty(), Optional.of(error));
    }
  }

  private record InspectOut(Optional<InspectStudioInviteCommand> command, Optional<String> error) {
    static InspectOut valid(InspectStudioInviteCommand command) {
      return new InspectOut(Optional.of(command), Optional.empty());
    }

    static InspectOut invalid(String error) {
      return new InspectOut(Optional.empty(), Optional.of(error));
    }
  }
}
