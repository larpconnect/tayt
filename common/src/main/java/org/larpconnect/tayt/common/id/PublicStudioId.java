package org.larpconnect.tayt.common.id;

import com.google.errorprone.annotations.Immutable;
import java.util.UUID;

/**
 * External RFC 9562 UUIDv4 public identifier for a Studio ({@code tayt_user.studios.public_id}).
 *
 * <p>Use this type exclusively at external API boundaries so internal UUIDv7 creation timestamps
 * cannot be inferred.
 *
 * @param value validated RFC 9562 UUIDv4 value
 */
@Immutable
public record PublicStudioId(UUID value) {
  /** Validates that {@code value} is an RFC 9562 version-4 UUID. */
  public PublicStudioId {
    UuidVersions.requireV4(value);
  }

  /** Parses a canonical UUID string into an external version-4 {@link PublicStudioId}. */
  public static PublicStudioId parse(String raw) {
    return new PublicStudioId(UuidVersions.parseV4(raw));
  }
}
