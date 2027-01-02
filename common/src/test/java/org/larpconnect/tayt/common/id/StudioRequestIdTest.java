package org.larpconnect.tayt.common.id;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableList;
import java.util.Locale;
import java.util.UUID;
import org.junit.jupiter.api.Test;

final class StudioRequestIdTest {
  private static final UUID VALID_V7 = UUID.fromString("017f22e2-79b0-7cc3-98c4-dc0c0c07398f");
  private static final UUID OTHER_VALID_V7 =
      UUID.fromString("017f22e2-79b1-7cc3-98c4-dc0c0c07398f");
  private static final UUID VALID_V4 = UUID.fromString("550e8400-e29b-41d4-a716-446655440000");
  private static final UUID VALID_V1 = UUID.fromString("6ba7b810-9dad-11d1-80b4-00c04fd430c8");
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
  void studioRequestId_validUuidV7_constructsParsesAndPreservesValueSemantics() {
    var constructed = new StudioRequestId(VALID_V7);
    var parsed = StudioRequestId.parse(VALID_V7.toString());
    var parsedUppercase = StudioRequestId.parse(VALID_V7.toString().toUpperCase(Locale.ROOT));
    var other = new StudioRequestId(OTHER_VALID_V7);

    assertThat(constructed).isEqualTo(parsed);
    assertThat(constructed).isEqualTo(parsedUppercase);
    assertThat(constructed.hashCode()).isEqualTo(parsed.hashCode());
    assertThat(constructed.value()).isEqualTo(VALID_V7);
    assertThat(constructed).isNotEqualTo(other);
  }

  @Test
  void studioRequestId_nonV7OrMalformedInputs_throwsIllegalArgumentException() {
    assertThatThrownBy(() -> new StudioRequestId(VALID_V4))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("version 7")
        .hasMessageNotContaining(VALID_V4.toString());
    assertThatThrownBy(() -> new StudioRequestId(VALID_V1))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("version 7")
        .hasMessageNotContaining(VALID_V1.toString());
    assertThatThrownBy(() -> new StudioRequestId(NON_RFC_VARIANT_V7))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("variant 2")
        .hasMessageNotContaining(NON_RFC_VARIANT_V7.toString());
    assertThatThrownBy(() -> StudioRequestId.parse(VALID_V4.toString()))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("version 7")
        .hasMessageNotContaining(VALID_V4.toString());
    assertThatThrownBy(() -> StudioRequestId.parse(VALID_V1.toString()))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("version 7")
        .hasMessageNotContaining(VALID_V1.toString());
    assertThatThrownBy(() -> StudioRequestId.parse(NON_RFC_VARIANT_V7.toString()))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("variant 2")
        .hasMessageNotContaining(NON_RFC_VARIANT_V7.toString());
    assertThatThrownBy(() -> StudioRequestId.parse("not-a-uuid"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Expected canonical RFC 9562 UUID string")
        .hasMessageNotContaining("not-a-uuid");
    assertThatThrownBy(() -> StudioRequestId.parse(""))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Expected canonical RFC 9562 UUID string");
    assertThatThrownBy(() -> StudioRequestId.parse("   "))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Expected canonical RFC 9562 UUID string");
  }

  @Test
  void studioRequestId_nonCanonicalUuidStrings_throwsWithoutReflectingInput() {
    for (var raw : NON_CANONICAL_UUID_STRINGS) {
      assertThatThrownBy(() -> StudioRequestId.parse(raw))
          .as("non-canonical UUID string %s", raw)
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessage("Expected canonical RFC 9562 UUID string")
          .hasMessageNotContaining(raw)
          .hasMessageNotContaining("dc0c0c07398g");
    }
  }
}
