package org.larpconnect.tayt.common.id;

import com.google.errorprone.annotations.Immutable;
import java.util.UUID;

/**
 * Internal RFC 9562 UUIDv7 identifier for a global User account ({@code tayt_user.users.id}).
 *
 * @param value validated RFC 9562 UUIDv7 value
 */
@Immutable
public record UserId(UUID value) {
  /** Validates that {@code value} is an RFC 9562 version-7 UUID. */
  public UserId {
    UuidVersions.requireV7(value);
  }

  /** Parses a canonical UUID string into an internal version-7 {@link UserId}. */
  public static UserId parse(String raw) {
    return new UserId(UuidVersions.parseV7(raw));
  }
}
