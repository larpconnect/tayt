package org.larpconnect.tayt.common.id;

import com.google.errorprone.annotations.Immutable;
import java.util.UUID;

/**
 * Generic RFC 9562 UUIDv7 identifier for non-privacy-sensitive entity primary keys.
 *
 * @param value validated RFC 9562 UUIDv7 value
 */
@Immutable
public record EntityId(UUID value) {
  /** Validates that {@code value} is an RFC 9562 version-7 UUID. */
  public EntityId {
    UuidVersions.requireV7(value);
  }

  /** Parses a canonical UUID string into a version-7 {@link EntityId}. */
  public static EntityId parse(String raw) {
    return new EntityId(UuidVersions.parseV7(raw));
  }
}
