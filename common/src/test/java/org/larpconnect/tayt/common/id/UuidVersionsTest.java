package org.larpconnect.tayt.common.id;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;

final class UuidVersionsTest {
  private static final UUID VALID_V4 = UUID.fromString("550e8400-e29b-41d4-a716-446655440000");
  private static final UUID VALID_V7 = UUID.fromString("017f22e2-79b0-7cc3-98c4-dc0c0c07398f");
  private static final UUID NON_RFC_VARIANT_V7 =
      new UUID(VALID_V7.getMostSignificantBits(), 0x0000_0000_0000_0001L);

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
    assertThat(UuidVersions.parseV7(VALID_V7.toString())).isEqualTo(VALID_V7);

    assertThatThrownBy(() -> UuidVersions.parseV4(VALID_V7.toString()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> UuidVersions.parseV7(VALID_V4.toString()))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> UuidVersions.parseV7("not-a-uuid"))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void extractV7EpochMillis_validV7AndNonV7Uuids_returnsTimestampAndRejectsNonV7() {
    // RFC 9562 Appendix A.6 UUIDv7 example timestamp: 0x017F22E279B0 == 1645557742000L
    assertThat(UuidVersions.extractV7EpochMillis(VALID_V7)).isEqualTo(1_645_557_742_000L);
    assertThatThrownBy(() -> UuidVersions.extractV7EpochMillis(VALID_V4))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
