package org.larpconnect.tayt.common.id;

import com.google.errorprone.annotations.Immutable;
import java.util.UUID;

/**
 * Internal RFC 9562 UUIDv7 identifier for a Studio ({@code tayt_user.studios.id}).
 *
 * @param value validated RFC 9562 UUIDv7 value
 */
@Immutable
public record StudioId(UUID value) {
  /** Validates that {@code value} is an RFC 9562 version-7 UUID. */
  public StudioId {
    UuidVersions.requireV7(value);
  }

  /** Parses a canonical UUID string into an internal version-7 {@link StudioId}. */
  public static StudioId parse(String raw) {
    return new StudioId(UuidVersions.parseV7(raw));
  }
}
