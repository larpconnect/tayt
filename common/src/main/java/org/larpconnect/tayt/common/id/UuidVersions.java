package org.larpconnect.tayt.common.id;

import com.google.common.base.Preconditions;
import java.util.UUID;
import java.util.regex.Pattern;

/** Validation and parsing helpers for RFC 9562 UUID versions and variant checks. */
public final class UuidVersions {
  /** RFC 9562 / RFC 4122 variant identifier ({@code 10xx} bits). */
  public static final int RFC_9562_VARIANT = 2;

  /** RFC 9562 random UUID version ({@code 4}). */
  public static final int VERSION_4 = 4;

  /** RFC 9562 Unix-epoch time-ordered UUID version ({@code 7}). */
  public static final int VERSION_7 = 7;

  private static final Pattern CANONICAL_UUID_PATTERN =
      Pattern.compile(
          "^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$");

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
    Preconditions.checkArgument(
        value.variant() == RFC_9562_VARIANT && value.version() == expectedVersion,
        "Expected RFC 9562 UUID version %s (variant %s), got version %s (variant %s)",
        expectedVersion,
        RFC_9562_VARIANT,
        value.version(),
        value.variant());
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
    Preconditions.checkArgument(
        CANONICAL_UUID_PATTERN.matcher(raw).matches(), "Expected canonical RFC 9562 UUID string");
    return UUID.fromString(raw);
  }

  private static long readTop48Bits(UUID value) {
    return value.getMostSignificantBits() >>> 16;
  }
}
