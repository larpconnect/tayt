package org.larpconnect.tayt.common.id;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.UUID;

/** Default {@link UuidGenerator} producing RFC 9562 UUIDv7 and UUIDv4 values. */
final class DefaultUuidGenerator implements UuidGenerator {
  private static final long MAX_UNIX_TS_MS = 0xFFFF_FFFF_FFFFL;
  private static final long VERSION_4_BITS = 0x0000_0000_0000_4000L;
  private static final long VERSION_7_BITS = 0x0000_0000_0000_7000L;
  private static final long VERSION_CLEAR_MASK = 0xFFFF_FFFF_FFFF_0FFFL;
  private static final long VARIANT_RFC_9562_BITS = 0x8000_0000_0000_0000L;
  private static final long VARIANT_CLEAR_MASK = 0x3FFF_FFFF_FFFF_FFFFL;
  private static final int V7_RANDOM_BYTES = 10;
  private static final int V4_RANDOM_BYTES = 16;

  private final Clock clock;
  private final SecureRandom secureRandom;

  private DefaultUuidGenerator(Clock clock, SecureRandom secureRandom) {
    this.clock = clock;
    this.secureRandom = secureRandom;
  }

  static DefaultUuidGenerator system() {
    return create(Clock.systemUTC(), createSecureRandom());
  }

  static DefaultUuidGenerator create(Clock clock, SecureRandom secureRandom) {
    return new DefaultUuidGenerator(clock, secureRandom);
  }

  private static SecureRandom createSecureRandom() {
    return new SecureRandom();
  }

  private static UUID createUuid(long mostSigBits, long leastSigBits) {
    return new UUID(mostSigBits, leastSigBits);
  }

  @Override
  public UUID nextV7() {
    var epochMillis = readEpochMillis();
    var randomBytes = nextRandomBytes(V7_RANDOM_BYTES);
    var mostSigBits = buildV7MostSigBits(epochMillis, randomBytes);
    var leastSigBits = buildRfc9562LeastSigBits(randomBytes, 2);
    return createUuid(mostSigBits, leastSigBits);
  }

  @Override
  public UUID nextV4() {
    var randomBytes = nextRandomBytes(V4_RANDOM_BYTES);
    var mostSigBits = buildV4MostSigBits(randomBytes);
    var leastSigBits = buildRfc9562LeastSigBits(randomBytes, 8);
    return createUuid(mostSigBits, leastSigBits);
  }

  private long readEpochMillis() {
    return clock.millis();
  }

  private byte[] nextRandomBytes(int byteLength) {
    var bytes = new byte[byteLength];
    secureRandom.nextBytes(bytes);
    return bytes;
  }

  static long buildV7MostSigBits(long epochMillis, byte[] randomBytes) {
    if (epochMillis < 0L || epochMillis > MAX_UNIX_TS_MS) {
      throw new IllegalArgumentException(
          "UUIDv7 Unix epoch milliseconds out of 48-bit unsigned range: " + epochMillis);
    }
    var randA = ((randomBytes[0] & 0x0FL) << 8) | (randomBytes[1] & 0xFFL);
    return (epochMillis << 16) | VERSION_7_BITS | randA;
  }

  static long buildV4MostSigBits(byte[] randomBytes) {
    var rawMostSigBits = readBigEndianLong(randomBytes, 0);
    return (rawMostSigBits & VERSION_CLEAR_MASK) | VERSION_4_BITS;
  }

  static long buildRfc9562LeastSigBits(byte[] randomBytes, int offset) {
    var rawLeastSigBits = readBigEndianLong(randomBytes, offset);
    return (rawLeastSigBits & VARIANT_CLEAR_MASK) | VARIANT_RFC_9562_BITS;
  }

  private static long readBigEndianLong(byte[] bytes, int offset) {
    return ((bytes[offset] & 0xFFL) << 56)
        | ((bytes[offset + 1] & 0xFFL) << 48)
        | ((bytes[offset + 2] & 0xFFL) << 40)
        | ((bytes[offset + 3] & 0xFFL) << 32)
        | ((bytes[offset + 4] & 0xFFL) << 24)
        | ((bytes[offset + 5] & 0xFFL) << 16)
        | ((bytes[offset + 6] & 0xFFL) << 8)
        | (bytes[offset + 7] & 0xFFL);
  }
}
