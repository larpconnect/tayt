package org.larpconnect.tayt.common.id;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableList;
import java.util.Locale;
import java.util.UUID;
import org.junit.jupiter.api.Test;

final class UuidVersionsTest {
  private static final UUID VALID_V4 = UUID.fromString("550e8400-e29b-41d4-a716-446655440000");
  private static final UUID VALID_V7 = UUID.fromString("017f22e2-79b0-7cc3-98c4-dc0c0c07398f");
  private static final UUID NON_RFC_VARIANT_V7 =
      new UUID(VALID_V7.getMostSignificantBits(), 0x0000_0000_0000_0001L);
  private static final ImmutableList<String> NON_CANONICAL_UUID_STRINGS =
      ImmutableList.of(
          "017f22e2-79b0-7cc3-98c4-dc0c0c07398",
          "17f22e2-79b0-7cc3-98c4-dc0c0c07398f",
          "0-0-7000-8000-0",
          "1-2-7ABC-9DEF-3",
          "+0-+0-+7000-+8000-+0",
          "000000000-0-7000-8000-0",
          "017f22-e279b0-7cc3-98c4-dc0c0c07398f",
          " 017f22e2-79b0-7cc3-98c4-dc0c0c07398f ",
          "017f22e2-79b0-7cc3-98c4-dc0c0c07398f\n",
          "017f22e2-79b0-7cc3-98c4-dc0c0c07398g");

  @Test
  void isVersion_matchingAndMismatchedVariantOrVersion_returnsExpectedResult() {
    assertThat(UuidVersions.isVersion(VALID_V4, UuidVersions.VERSION_4)).isTrue();
    assertThat(UuidVersions.isVersion(VALID_V4, UuidVersions.VERSION_7)).isFalse();
    assertThat(UuidVersions.isVersion(VALID_V7, UuidVersions.VERSION_7)).isTrue();
    assertThat(UuidVersions.isVersion(VALID_V7, UuidVersions.VERSION_4)).isFalse();
    assertThat(UuidVersions.isVersion(NON_RFC_VARIANT_V7, UuidVersions.VERSION_7)).isFalse();
  }

  @Test
  void requireV4AndRequireV7_matchingAndMismatchedUuids_acceptsMatchesAndRejectsMismatches() {
    assertThat(UuidVersions.requireV4(VALID_V4)).isEqualTo(VALID_V4);
    assertThat(UuidVersions.requireV7(VALID_V7)).isEqualTo(VALID_V7);

    assertThatThrownBy(() -> UuidVersions.requireV4(VALID_V7))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Expected RFC 9562 UUID version 4 (variant 2), got version 7 (variant 2)")
        .hasMessageNotContaining(VALID_V7.toString());
    assertThatThrownBy(() -> UuidVersions.requireV7(VALID_V4))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Expected RFC 9562 UUID version 7 (variant 2), got version 4 (variant 2)")
        .hasMessageNotContaining(VALID_V4.toString());
    assertThatThrownBy(() -> UuidVersions.requireV7(NON_RFC_VARIANT_V7))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Expected RFC 9562 UUID version 7 (variant 2), got version 7 (variant 0)")
        .hasMessageNotContaining(NON_RFC_VARIANT_V7.toString());
  }

  @Test
  void parseV4AndParseV7_validWrongVersionAndMalformedStrings_parsesValidAndRejectsInvalid() {
    assertThat(UuidVersions.parseV4(VALID_V4.toString())).isEqualTo(VALID_V4);
    assertThat(UuidVersions.parseV4(VALID_V4.toString().toUpperCase(Locale.ROOT)))
        .isEqualTo(VALID_V4);
    assertThat(UuidVersions.parseV7(VALID_V7.toString())).isEqualTo(VALID_V7);
    assertThat(UuidVersions.parseV7(VALID_V7.toString().toUpperCase(Locale.ROOT)))
        .isEqualTo(VALID_V7);

    assertThatThrownBy(() -> UuidVersions.parseV4(VALID_V7.toString()))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageNotContaining(VALID_V7.toString());
    assertThatThrownBy(() -> UuidVersions.parseV7(VALID_V4.toString()))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageNotContaining(VALID_V4.toString());
    assertThatThrownBy(() -> UuidVersions.parseV7("not-a-uuid"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Expected canonical RFC 9562 UUID string")
        .hasMessageNotContaining("not-a-uuid");
  }

  @Test
  void parseV4AndParseV7_nonCanonicalUuidStrings_throwsWithoutReflectingInput() {
    for (var raw : NON_CANONICAL_UUID_STRINGS) {
      assertThatThrownBy(() -> UuidVersions.parseV7(raw))
          .as("parseV7 non-canonical UUID string %s", raw)
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessage("Expected canonical RFC 9562 UUID string")
          .hasMessageNotContaining(raw)
          .hasMessageNotContaining("dc0c0c07398g");
      assertThatThrownBy(() -> UuidVersions.parseV4(raw))
          .as("parseV4 non-canonical UUID string %s", raw)
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessage("Expected canonical RFC 9562 UUID string")
          .hasMessageNotContaining(raw)
          .hasMessageNotContaining("dc0c0c07398g");
    }
  }

  @Test
  void extractV7EpochMillis_validV7AndNonV7Uuids_returnsTimestampAndRejectsNonV7() {
    // RFC 9562 Appendix A.6 UUIDv7 example timestamp: 0x017F22E279B0 == 1645557742000L
    assertThat(UuidVersions.extractV7EpochMillis(VALID_V7)).isEqualTo(1_645_557_742_000L);
    assertThatThrownBy(() -> UuidVersions.extractV7EpochMillis(VALID_V4))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
