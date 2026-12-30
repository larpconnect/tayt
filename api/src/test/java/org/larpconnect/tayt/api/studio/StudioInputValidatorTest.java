package org.larpconnect.tayt.api.studio;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.StudioAlias;

final class StudioInputValidatorTest {
  private static final PublicStudioId PUBLIC_STUDIO_ID =
      PublicStudioId.parse("f47ac10b-58cc-4372-a567-0e02b2c3d479");
  private static final String SAMPLE_INVITE_TOKEN = "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789_-AbCdE";
  private final StudioInputValidator validator = StudioInputValidator.create();

  @Test
  void routeCreate_validFullAndMinimalRequests_normalizesFieldsAndProducesCommand() {
    var full =
        validator.routeCreate(
            new CreateStudioRequest(
                "  Emerald Troupe  ",
                "emerald-troupe",
                " Pacific Northwest parlour larps\r\nSecond line ",
                "  Director@Example.ORG  ",
                null),
            Result::valid,
            Result::invalid);

    assertThat(full.command())
        .contains(
            new CreateStudioCommand(
                "Emerald Troupe",
                StudioAlias.parse("emerald-troupe"),
                Optional.of("Pacific Northwest parlour larps\nSecond line"),
                Optional.of("director@example.org"),
                Optional.empty()));

    var minimal =
        validator.routeCreate(
            new CreateStudioRequest("Raven Collective", "raven-collective", "   ", null, null),
            Result::valid,
            Result::invalid);

    assertThat(minimal.command())
        .contains(
            new CreateStudioCommand(
                "Raven Collective",
                StudioAlias.parse("raven-collective"),
                Optional.empty(),
                Optional.empty(),
                Optional.empty()));
  }

  @Test
  void routeCreate_boundaryLengths_normalizesFieldsAndProducesCommand() {
    var boundary =
        validator.routeCreate(
            new CreateStudioRequest(
                " " + "a".repeat(118) + " ",
                "boundary-studio",
                "a".repeat(2000),
                "a".repeat(242) + "@example.org",
                null),
            Result::valid,
            Result::invalid);

    assertThat(boundary.command())
        .contains(
            new CreateStudioCommand(
                "a".repeat(118),
                StudioAlias.parse("boundary-studio"),
                Optional.of("a".repeat(2000)),
                Optional.of("a".repeat(242) + "@example.org"),
                Optional.empty()));
  }

  @Test
  void routeCreate_validAndInvalidInviteToken_routesAppropriately() {
    var withInvite =
        validator.routeCreate(
            new CreateStudioRequest(
                "Emerald Troupe", "emerald-troupe", null, null, SAMPLE_INVITE_TOKEN),
            Result::valid,
            Result::invalid);

    assertThat(withInvite.command())
        .contains(
            new CreateStudioCommand(
                "Emerald Troupe",
                StudioAlias.parse("emerald-troupe"),
                Optional.empty(),
                Optional.empty(),
                Optional.of(SAMPLE_INVITE_TOKEN)));

    var combined =
        validator.routeCreate(
            new CreateStudioRequest(
                "Emerald Troupe",
                "emerald-troupe",
                null,
                "director@example.org",
                SAMPLE_INVITE_TOKEN),
            Result::valid,
            Result::invalid);
    assertThat(combined.command()).isEmpty();
    assertThat(combined.error()).hasValueSatisfying(msg -> assertThat(msg).contains("both"));

    assertCreateInvalid(new CreateStudioRequest("Emerald", "emerald-troupe", null, null, ""));
    assertCreateInvalid(new CreateStudioRequest("Emerald", "emerald-troupe", null, null, "   "));
    assertCreateInvalid(
        new CreateStudioRequest("Emerald", "emerald-troupe", null, null, "short-token"));
    assertCreateInvalid(
        new CreateStudioRequest(
            "Emerald", "emerald-troupe", null, null, SAMPLE_INVITE_TOKEN + "X"));
    assertCreateInvalid(
        new CreateStudioRequest(
            "Emerald",
            "emerald-troupe",
            null,
            null,
            "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789+/AbCdE"));
    assertCreateInvalid(
        new CreateStudioRequest(
            "Emerald", "emerald-troupe", null, null, " " + SAMPLE_INVITE_TOKEN.substring(1)));
  }

  @Test
  void routeCreate_nonCanonicalTrailingBitsInviteToken_routesToInvalid() {
    assertCreateInvalid(
        new CreateStudioRequest(
            "Emerald",
            "emerald-troupe",
            null,
            null,
            "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789_-AbCdF"));
    assertCreateInvalid(
        new CreateStudioRequest(
            "Emerald",
            "emerald-troupe",
            null,
            null,
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAB"));
    assertCreateInvalid(
        new CreateStudioRequest(
            "Emerald",
            "emerald-troupe",
            null,
            null,
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAC"));
    assertCreateInvalid(
        new CreateStudioRequest(
            "Emerald",
            "emerald-troupe",
            null,
            null,
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAD"));

    var allZeroCanonical =
        validator.routeCreate(
            new CreateStudioRequest(
                "Emerald Troupe",
                "emerald-troupe",
                null,
                null,
                "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"),
            Result::valid,
            Result::invalid);
    assertThat(allZeroCanonical.command()).isPresent();
  }

  @Test
  void routeCreate_invalidDisplayNameOrDescription_routesToInvalid() {
    assertCreateInvalid(new CreateStudioRequest(null, "emerald-troupe", null, null, null));
    assertCreateInvalid(new CreateStudioRequest("   ", "emerald-troupe", null, null, null));
    assertCreateInvalid(
        new CreateStudioRequest("a".repeat(121), "emerald-troupe", null, null, null));
    assertCreateInvalid(
        new CreateStudioRequest("  " + "a".repeat(120) + "  ", "emerald-troupe", null, null, null));
    assertCreateInvalid(new CreateStudioRequest("Bad\nName", "emerald-troupe", null, null, null));
    assertCreateInvalid(
        new CreateStudioRequest("Bad\u0085Name", "emerald-troupe", null, null, null));
    assertCreateInvalid(
        new CreateStudioRequest("Bad\u202EName", "emerald-troupe", null, null, null));
    assertCreateInvalid(new CreateStudioRequest("Emerald", null, null, null, null));
    assertCreateInvalid(
        new CreateStudioRequest("Emerald", "emerald-troupe", "Bad\u0000Desc", null, null));
    assertCreateInvalid(
        new CreateStudioRequest("Emerald", "emerald-troupe", "Bad\u0085Desc", null, null));
    assertCreateInvalid(
        new CreateStudioRequest("Emerald", "emerald-troupe", "Bad\u202EDesc", null, null));
    assertCreateInvalid(
        new CreateStudioRequest("Emerald", "emerald-troupe", "a".repeat(2001), null, null));
    assertCreateInvalid(
        new CreateStudioRequest(
            "Emerald", "emerald-troupe", "  " + "a".repeat(2000) + "  ", null, null));
    assertCreateInvalid(
        new CreateStudioRequest("Emerald", "emerald-troupe", "\r\n".repeat(1001), null, null));
  }

  @Test
  void routeCreate_invalidOwnerEmail_routesToInvalid() {
    assertCreateInvalid(new CreateStudioRequest("Emerald", "emerald-troupe", null, "", null));
    assertCreateInvalid(new CreateStudioRequest("Emerald", "emerald-troupe", null, "   ", null));
    assertCreateInvalid(new CreateStudioRequest("Emerald", "emerald-troupe", null, "\u00A0", null));
    assertCreateInvalid(
        new CreateStudioRequest("Emerald", "emerald-troupe", null, "bad\n@example.org", null));
    assertCreateInvalid(
        new CreateStudioRequest("Emerald", "emerald-troupe", null, "bad\u0085@example.org", null));
    assertCreateInvalid(
        new CreateStudioRequest("Emerald", "emerald-troupe", null, "bad\u202E@example.org", null));
    assertCreateInvalid(
        new CreateStudioRequest(
            "Emerald", "emerald-troupe", null, "user\u00A0name@example.org", null));
    assertCreateInvalid(
        new CreateStudioRequest("Emerald", "emerald-troupe", null, "not-an-email", null));
    assertCreateInvalid(
        new CreateStudioRequest("Emerald", "emerald-troupe", null, "a@b@example.org", null));
    assertCreateInvalid(
        new CreateStudioRequest("Emerald", "emerald-troupe", null, "@example.org", null));
    assertCreateInvalid(
        new CreateStudioRequest("Emerald", "emerald-troupe", null, "user@localhost", null));
    assertCreateInvalid(
        new CreateStudioRequest("Emerald", "emerald-troupe", null, "user@.example.org", null));
    assertCreateInvalid(
        new CreateStudioRequest("Emerald", "emerald-troupe", null, "user@example.org.", null));
    assertCreateInvalid(
        new CreateStudioRequest("Emerald", "emerald-troupe", null, "user@example..org", null));
    assertCreateInvalid(
        new CreateStudioRequest("Emerald", "emerald-troupe", null, "user name@example.org", null));
    assertCreateInvalid(
        new CreateStudioRequest(
            "Emerald", "emerald-troupe", null, "a".repeat(244) + "@example.org", null));
    assertCreateInvalid(
        new CreateStudioRequest(
            "Emerald", "emerald-troupe", null, "  " + "a".repeat(242) + "@example.org  ", null));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "1st-guild",
        "Bad_Slug",
        "ab",
        "admin",
        "api",
        "me",
        "new",
        "studios",
        "a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d",
        "abcdef0123456789abcdef0123456789"
      })
  void routeCreate_invalidReservedOrUuidShapedAlias_routesToInvalid(String alias) {
    assertCreateInvalid(new CreateStudioRequest("Emerald", alias, null, null, null));
  }

  @Test
  void routePageRequest_validAndInvalidParameters_routesAppropriately() {
    var defaults = validator.routePageRequest(null, null, null, PageOut::valid, PageOut::invalid);
    assertThat(defaults.request())
        .contains(
            new StudioPageRequest(false, StudioPageRequest.DEFAULT_PAGE_SIZE, Optional.empty()));

    var explicit =
        validator.routePageRequest(true, 100, "cursor-abc", PageOut::valid, PageOut::invalid);
    assertThat(explicit.request())
        .contains(new StudioPageRequest(true, 100, Optional.of("cursor-abc")));

    var emptyToken = validator.routePageRequest(false, 1, "", PageOut::valid, PageOut::invalid);
    assertThat(emptyToken.request()).contains(new StudioPageRequest(false, 1, Optional.empty()));

    assertThat(validator.routePageRequest(false, 0, null, PageOut::valid, PageOut::invalid).error())
        .isPresent();
    assertThat(
            validator.routePageRequest(false, -5, null, PageOut::valid, PageOut::invalid).error())
        .isPresent();
    assertThat(
            validator.routePageRequest(false, 101, null, PageOut::valid, PageOut::invalid).error())
        .isPresent();
    assertThat(
            validator
                .routePageRequest(false, 20, "bad token", PageOut::valid, PageOut::invalid)
                .error())
        .isPresent();
    assertThat(
            validator
                .routePageRequest(false, 20, "bad\u00A0token", PageOut::valid, PageOut::invalid)
                .error())
        .isPresent();
    assertThat(
            validator
                .routePageRequest(false, 20, "a".repeat(257), PageOut::valid, PageOut::invalid)
                .error())
        .isPresent();
  }

  @Test
  void routeTarget_uuidV4AndValidAlias_disambiguatesDeterministically() {
    var byId =
        validator.routeTarget(
            PUBLIC_STUDIO_ID.value().toString(), TargetOut::valid, TargetOut::invalid);
    var byAlias = validator.routeTarget("emerald-troupe", TargetOut::valid, TargetOut::invalid);

    assertThat(byId.target()).contains(new StudioResourceTarget.ByPublicId(PUBLIC_STUDIO_ID));
    assertThat(byAlias.target())
        .contains(new StudioResourceTarget.ByAlias(StudioAlias.parse("emerald-troupe")));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "01960b6a-7e20-7c10-8000-000000000010",
        "F47AC10B-58CC-4372-A567-0E02B2C3D479",
        "1st-guild",
        "admin",
        "studios",
        "Bad_Slug",
        "abcdef0123456789abcdef0123456789",
        "a1b2c3d4-e5f6-7a7b-8c9d-0e1f2a3b4c5d"
      })
  void routeTarget_invalidTarget_routesToInvalid(String rawTarget) {
    var outcome = validator.routeTarget(rawTarget, TargetOut::valid, TargetOut::invalid);

    assertThat(outcome.target()).isEmpty();
    assertThat(outcome.error()).isPresent();
  }

  private void assertCreateInvalid(CreateStudioRequest request) {
    var result = validator.routeCreate(request, Result::valid, Result::invalid);
    assertThat(result.command()).isEmpty();
    assertThat(result.error()).isPresent();
  }

  private record Result(Optional<CreateStudioCommand> command, Optional<String> error) {
    static Result valid(CreateStudioCommand command) {
      return new Result(Optional.of(command), Optional.empty());
    }

    static Result invalid(String error) {
      return new Result(Optional.empty(), Optional.of(error));
    }
  }

  private record PageOut(Optional<StudioPageRequest> request, Optional<String> error) {
    static PageOut valid(StudioPageRequest request) {
      return new PageOut(Optional.of(request), Optional.empty());
    }

    static PageOut invalid(String error) {
      return new PageOut(Optional.empty(), Optional.of(error));
    }
  }

  private record TargetOut(Optional<StudioResourceTarget> target, Optional<String> error) {
    static TargetOut valid(StudioResourceTarget target) {
      return new TargetOut(Optional.of(target), Optional.empty());
    }

    static TargetOut invalid(String error) {
      return new TargetOut(Optional.empty(), Optional.of(error));
    }
  }
}
