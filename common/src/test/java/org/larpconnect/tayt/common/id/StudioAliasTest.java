package org.larpconnect.tayt.common.id;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

final class StudioAliasTest {
  private static final String HEX_DIGITS = "0123456789abcdef";

  @ParameterizedTest
  @ValueSource(
      strings = {
        "abc",
        "a1b",
        "a-b",
        "emerald-troupe",
        "raven-collective-2026",
        "admin-guild",
        "my-studios",
        "api-larp",
        "new-haven",
        "sessions",
        "well-known-troupe",
        "g1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d",
        "a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5z",
        "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaag"
      })
  void studioAlias_validInputs_acceptedByConstructorParseTryParseAndIsValid(String raw) {
    var constructed = new StudioAlias(raw);
    var parsed = StudioAlias.parse(raw);

    assertThat(constructed).isEqualTo(parsed);
    assertThat(constructed.value()).isEqualTo(raw);
    assertThat(StudioAlias.isValid(raw)).isTrue();
    assertThat(StudioAlias.tryParse(raw)).contains(constructed);
  }

  @Test
  void lengthBoundaries_minAndMaxLengths_acceptedAndOutOfRangeRejected() {
    var minAlias = "a".repeat(StudioAlias.MIN_LENGTH);
    var maxAlias = "a" + "b".repeat(StudioAlias.MAX_LENGTH - 1);

    assertThat(StudioAlias.isValid(minAlias)).isTrue();
    assertThat(StudioAlias.isValid(maxAlias)).isTrue();
    assertThat(StudioAlias.parse(maxAlias).value()).hasSize(63);

    assertInvalid("ab", "length");
    assertInvalid("", "length");
    assertInvalid("a", "length");
    var tooLong = "a" + "b".repeat(StudioAlias.MAX_LENGTH);
    assertInvalid(tooLong, "length");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "0abc",
        "1st-guild",
        "9-lives",
        "123456",
        "Abc",
        "Bad_Slug",
        "EMERALD",
        "emerald_troupe",
        "emerald.troupe",
        "emerald/troupe",
        "emerald troupe",
        " emerald",
        "emerald ",
        "-emerald",
        "emerald-",
        "a--b",
        "emerald--troupe",
        "café",
        "abc\u0000def",
        "abc\ndef",
        "abc\n"
      })
  void studioAlias_invalidSyntaxOrLeadingDigits_throwsIllegalArgumentException(String raw) {
    assertInvalid(raw, "lowercase kebab-case");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "admin",
        "api",
        "auth",
        "healthz",
        "login",
        "logout",
        "me",
        "new",
        "pronoun-presets",
        "pronounpresets",
        "session",
        "studio-invites",
        "studio-requests",
        "studios",
        "users",
        "well-known"
      })
  void studioAlias_reservedRouteTokens_throwsIllegalArgumentException(String reserved) {
    assertThat(StudioAlias.RESERVED_TOKENS).contains(reserved);
    var expectedDetail = reserved.length() < StudioAlias.MIN_LENGTH ? "length" : "reserved";
    assertInvalid(reserved, expectedDetail);
  }

  @Test
  void reservedTokens_constantDefinition_containsExactSixteenRouteTokens() {
    assertThat(StudioAlias.RESERVED_TOKENS)
        .containsExactlyInAnyOrder(
            "admin",
            "api",
            "auth",
            "healthz",
            "login",
            "logout",
            "me",
            "new",
            "pronoun-presets",
            "pronounpresets",
            "session",
            "studio-invites",
            "studio-requests",
            "studios",
            "users",
            "well-known");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d",
        "ffffffff-ffff-4fff-bfff-ffffffffffff",
        "abcdef01-2345-7678-9abc-def012345678",
        "a0000000-0000-0000-0000-000000000000",
        "deadbeef-cafe-1234-5678-9abcdef01234",
        "abcdef0123456789abcdef0123456789",
        "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa",
        "f0000000000000000000000000000000"
      })
  void leadingHexUuidShapes_hyphenatedAndCompact_rejected(String uuidShaped) {
    assertInvalid(uuidShaped, "UUID");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "550e8400-e29b-41d4-a716-446655440000",
        "017f22e2-79b0-7cc3-98c4-dc0c0c07398f",
        "0123456789abcdef0123456789abcdef"
      })
  void studioAlias_leadingDigitUuidShapes_throwsIllegalArgumentException(String uuidShaped) {
    assertInvalid(uuidShaped, "lowercase kebab-case");
  }

  @Test
  void disjointness_allLeadingHexNibblesAndGeneratedPublicStudioIds_neverValidStudioAliases() {
    for (var i = 0; i < HEX_DIGITS.length(); i++) {
      var nibble = HEX_DIGITS.charAt(i);
      var rawUuidV4 = nibble + "1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d";
      var publicStudioId = PublicStudioId.parse(rawUuidV4);
      var canonical = publicStudioId.value().toString();
      var compact = canonical.replace("-", "");

      assertThat(StudioAlias.isValid(canonical)).isFalse();
      assertThat(StudioAlias.tryParse(canonical)).isEmpty();
      assertThat(StudioAlias.isValid(compact)).isFalse();
      assertThat(StudioAlias.tryParse(compact)).isEmpty();
    }

    var generator = UuidGenerator.system();
    for (var i = 0; i < 64; i++) {
      var publicStudioId = generator.nextPublicStudioId();
      var canonical = publicStudioId.value().toString();
      var compact = canonical.replace("-", "");

      assertThat(StudioAlias.isValid(canonical)).isFalse();
      assertThat(StudioAlias.isValid(compact)).isFalse();
    }
  }

  @Test
  void disjointness_validStudioAliases_neverParseAsPublicStudioId() {
    var aliases =
        List.of(
            "emerald-troupe",
            "g1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d",
            "a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5z",
            "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaag");

    for (var raw : aliases) {
      var alias = StudioAlias.parse(raw);
      assertThatThrownBy(() -> PublicStudioId.parse(alias.value()))
          .isInstanceOf(IllegalArgumentException.class);
    }
  }

  private static void assertInvalid(String raw, String expectedMessageFragment) {
    assertThat(StudioAlias.isValid(raw)).isFalse();
    assertThat(StudioAlias.tryParse(raw)).isEmpty();
    assertThatThrownBy(() -> new StudioAlias(raw))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining(expectedMessageFragment)
        .satisfies(ex -> {
          if (raw.length() >= 4) {
            assertThat(ex.getMessage()).doesNotContain(raw);
          }
        });
    assertThatThrownBy(() -> StudioAlias.parse(raw)).isInstanceOf(IllegalArgumentException.class);
  }
}
