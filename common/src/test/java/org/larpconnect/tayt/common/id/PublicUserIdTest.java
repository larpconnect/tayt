package org.larpconnect.tayt.common.id;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;

final class PublicUserIdTest {
  private static final UUID VALID_V4 = UUID.fromString("550e8400-e29b-41d4-a716-446655440000");
  private static final UUID VALID_V7 = UUID.fromString("017f22e2-79b0-7cc3-98c4-dc0c0c07398f");

  @Test
  void publicUserId_v4AndV7Inputs_acceptsUuidV4AndRejectsUuidV7() {
    var constructed = new PublicUserId(VALID_V4);
    var parsed = PublicUserId.parse(VALID_V4.toString());

    assertThat(constructed).isEqualTo(parsed);
    assertThat(constructed.value()).isEqualTo(VALID_V4);

    assertThatThrownBy(() -> new PublicUserId(VALID_V7))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("version 4")
        .hasMessageNotContaining(VALID_V7.toString());
    assertThatThrownBy(() -> PublicUserId.parse(VALID_V7.toString()))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
