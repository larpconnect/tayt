package org.larpconnect.tayt.common.id;

import java.util.UUID;

/** Validation and parsing helpers for RFC 9562 UUID versions and variant checks. */
public final class UuidVersions {
  /** RFC 9562 / RFC 4122 variant identifier ({@code 10xx} bits). */
  public static final int RFC_9562_VARIANT = 2;

  /** RFC 9562 random UUID version ({@code 4}). */
  public static final int VERSION_4 = 4;

  /** RFC 9562 Unix-epoch time-ordered UUID version ({@code 7}). */
  public static final int VERSION_7 = 7;

  private UuidVersions() {}

  /** Returns whether {@code value} has RFC 9562 variant 2 and the expected version nibble. */
  public static boolean isVersion(UUID value, int expectedVersion) {
    return value.variant() == RFC_9562_VARIANT && value.version() == expectedVersion;
  }

  /**
   * Validates that {@code value} has RFC 9562 variant 2 and the expected version nibble.
   *
   * @throws IllegalArgumentException if {@code value} does not match the variant or version
   */
  public static UUID requireVersion(UUID value, int expectedVersion) {
    if (value.variant() != RFC_9562_VARIANT || value.version() != expectedVersion) {
      throw new IllegalArgumentException(
          "Expected RFC 9562 UUID version "
              + expectedVersion
              + " (variant "
              + RFC_9562_VARIANT
              + "), got version "
              + value.version()
              + " (variant "
              + value.variant()
              + ")");
    }
    return value;
  }

  /** Validates that {@code value} is an RFC 9562 UUIDv4. */
  public static UUID requireV4(UUID value) {
    return requireVersion(value, VERSION_4);
  }

  /** Validates that {@code value} is an RFC 9562 UUIDv7. */
  public static UUID requireV7(UUID value) {
    return requireVersion(value, VERSION_7);
  }

  /** Parses {@code raw} as a canonical UUID string and requires RFC 9562 UUIDv4. */
  public static UUID parseV4(String raw) {
    return requireV4(parseUuid(raw));
  }

  /** Parses {@code raw} as a canonical UUID string and requires RFC 9562 UUIDv7. */
  public static UUID parseV7(String raw) {
    return requireV7(parseUuid(raw));
  }

  /** Extracts the 48-bit Unix epoch millisecond timestamp embedded in an RFC 9562 UUIDv7. */
  public static long extractV7EpochMillis(UUID value) {
    return readTop48Bits(requireV7(value));
  }

  private static UUID parseUuid(String raw) {
    return UUID.fromString(raw);
  }

  private static long readTop48Bits(UUID value) {
    return value.getMostSignificantBits() >>> 16;
  }
}
