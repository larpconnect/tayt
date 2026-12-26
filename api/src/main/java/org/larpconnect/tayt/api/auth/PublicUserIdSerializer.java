package org.larpconnect.tayt.api.auth;

import org.larpconnect.tayt.common.id.PublicUserId;
import tools.jackson.core.JsonGenerator;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ser.std.StdSerializer;

/** Serializes an external RFC 9562 UUIDv4 {@link PublicUserId} as its canonical UUID string. */
final class PublicUserIdSerializer extends StdSerializer<PublicUserId> {
  PublicUserIdSerializer() {
    super(PublicUserId.class);
  }

  @Override
  public void serialize(
      PublicUserId value, JsonGenerator generator, SerializationContext provider) {
    generator.writeString(value.value().toString());
  }
}
