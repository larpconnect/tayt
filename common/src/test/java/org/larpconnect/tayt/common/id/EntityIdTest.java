package org.larpconnect.tayt.common.id;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;

final class EntityIdTest {
  private static final UUID VALID_V7 = UUID.fromString("017f22e2-79b0-7cc3-98c4-dc0c0c07398f");
  private static final UUID VALID_V4 = UUID.fromString("550e8400-e29b-41d4-a716-446655440000");

  @Test
  void entityId_v7AndV4Inputs_acceptsUuidV7AndRejectsUuidV4() {
    var constructed = new EntityId(VALID_V7);
    var parsed = EntityId.parse(VALID_V7.toString());

    assertThat(constructed).isEqualTo(parsed);
    assertThat(constructed.value()).isEqualTo(VALID_V7);

    assertThatThrownBy(() -> new EntityId(VALID_V4))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("version 7")
        .hasMessageNotContaining(VALID_V4.toString());
    assertThatThrownBy(() -> EntityId.parse(VALID_V4.toString()))
        .isInstanceOf(IllegalArgumentException.class);
  }
}
