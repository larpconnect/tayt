package org.larpconnect.tayt.common.id;

import com.google.errorprone.annotations.Immutable;
import java.util.UUID;

/**
 * RFC 9562 UUIDv7 identifier for a Studio approval request ({@code tayt_admin.studio_requests.id}).
 *
 * @param value validated RFC 9562 UUIDv7 value
 */
@Immutable
public record StudioRequestId(UUID value) {
  /** Validates that {@code value} is an RFC 9562 version-7 UUID. */
  public StudioRequestId {
    UuidVersions.requireV7(value);
  }

  /** Parses a canonical UUID string into a version-7 {@link StudioRequestId}. */
  public static StudioRequestId parse(String raw) {
    return new StudioRequestId(UuidVersions.parseV7(raw));
  }
}
