package org.larpconnect.tayt.common.id;

import com.google.errorprone.annotations.Immutable;
import java.util.UUID;

/**
 * RFC 9562 UUIDv7 identifier for a Studio invite ({@code tayt_admin.studio_invites.id}).
 *
 * @param value validated RFC 9562 UUIDv7 value
 */
@Immutable
public record StudioInviteId(UUID value) {
  /** Validates that {@code value} is an RFC 9562 version-7 UUID. */
  public StudioInviteId {
    UuidVersions.requireV7(value);
  }

  /** Parses a canonical UUID string into a version-7 {@link StudioInviteId}. */
  public static StudioInviteId parse(String raw) {
    return new StudioInviteId(UuidVersions.parseV7(raw));
  }
}
