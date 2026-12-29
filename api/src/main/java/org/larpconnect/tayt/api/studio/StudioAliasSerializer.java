package org.larpconnect.tayt.api.studio;

import org.larpconnect.tayt.common.id.StudioAlias;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ser.std.StdSerializer;

/** Serializes a validated non-UUID {@link StudioAlias} as its canonical lowercase string. */
final class StudioAliasSerializer extends StdSerializer<StudioAlias> {
  StudioAliasSerializer() {
    super(StudioAlias.class);
  }

  @Override
  public void serialize(StudioAlias value, JsonGenerator generator, SerializationContext provider) {
    generator.writeString(value.value());
  }
}
