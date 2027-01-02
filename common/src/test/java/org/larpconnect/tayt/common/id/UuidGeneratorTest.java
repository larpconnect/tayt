package org.larpconnect.tayt.common.id;

import static java.util.Arrays.fill;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

final class UuidGeneratorTest {
  @Test
  void systemGenerator_defaultConfiguration_producesValidRfc9562Identifiers() {
    var generator = UuidGenerator.system();

    var v7 = generator.nextV7();
    var v4 = generator.nextV4();
    var userId = generator.nextUserId();
    var publicUserId = generator.nextPublicUserId();
    var studioId = generator.nextStudioId();
    var publicStudioId = generator.nextPublicStudioId();
    var studioInviteId = generator.nextStudioInviteId();
    var studioRequestId = generator.nextStudioRequestId();
    var entityId = generator.nextEntityId();

    assertThat(UuidVersions.isVersion(v7, UuidVersions.VERSION_7)).isTrue();
    assertThat(UuidVersions.isVersion(v4, UuidVersions.VERSION_4)).isTrue();
    assertThat(userId.value().version()).isEqualTo(7);
    assertThat(publicUserId.value().version()).isEqualTo(4);
    assertThat(studioId.value().version()).isEqualTo(7);
    assertThat(publicStudioId.value().version()).isEqualTo(4);
    assertThat(studioInviteId.value().version()).isEqualTo(7);
    assertThat(studioInviteId.value().variant()).isEqualTo(UuidVersions.RFC_9562_VARIANT);
    assertThat(studioRequestId.value().version()).isEqualTo(7);
    assertThat(studioRequestId.value().variant()).isEqualTo(UuidVersions.RFC_9562_VARIANT);
    assertThat(entityId.value().version()).isEqualTo(7);
    assertThat(userId.value()).isNotEqualTo(entityId.value());
    assertThat(studioId.value()).isNotEqualTo(entityId.value());
    assertThat(studioInviteId.value()).isNotEqualTo(studioId.value());
    assertThat(studioInviteId.value()).isNotEqualTo(entityId.value());
    assertThat(studioRequestId.value()).isNotEqualTo(studioId.value());
    assertThat(studioRequestId.value()).isNotEqualTo(studioInviteId.value());
    assertThat(studioRequestId.value()).isNotEqualTo(entityId.value());
    assertThat(StudioAlias.isValid(publicStudioId.value().toString())).isFalse();
  }

  @Test
  void nextV7_withFixedClockAndDeterministicBytes_encodesExactRfc9562Layout() {
    var fixedEpochMillis = 1_645_557_742_000L; // 0x017F22E279B0
    var clock = Clock.fixed(Instant.ofEpochMilli(fixedEpochMillis), ZoneOffset.UTC);
    var random =
        new FixedBytesSecureRandom(
            new byte[] {
              0x0c,
              (byte) 0xc3,
              (byte) 0x18,
              (byte) 0xc4,
              (byte) 0xdc,
              0x0c,
              0x0c,
              0x07,
              0x39,
              (byte) 0x8f
            });
    var generator = UuidGenerator.create(clock, random);

    var uuid = generator.nextV7();

    assertThat(uuid.toString()).isEqualTo("017f22e2-79b0-7cc3-98c4-dc0c0c07398f");
    assertThat(uuid.version()).isEqualTo(7);
    assertThat(uuid.variant()).isEqualTo(2);
    assertThat(UuidVersions.extractV7EpochMillis(uuid)).isEqualTo(fixedEpochMillis);
  }

  @Test
  void nextStudioInviteId_withAdvancingClockAndSystemGenerator_producesMonotonicUniqueV7Ids() {
    var earlierMillis = 1_645_557_742_000L; // 0x017F22E279B0
    var laterMillis = earlierMillis + 1L;
    var fixedBytes =
        new byte[] {
          0x0c,
          (byte) 0xc3,
          (byte) 0x18,
          (byte) 0xc4,
          (byte) 0xdc,
          0x0c,
          0x0c,
          0x07,
          0x39,
          (byte) 0x8f
        };
    var earlierGenerator =
        UuidGenerator.create(
            Clock.fixed(Instant.ofEpochMilli(earlierMillis), ZoneOffset.UTC),
            new FixedBytesSecureRandom(fixedBytes));
    var laterGenerator =
        UuidGenerator.create(
            Clock.fixed(Instant.ofEpochMilli(laterMillis), ZoneOffset.UTC),
            new FixedBytesSecureRandom(fixedBytes));

    var earlierId = earlierGenerator.nextStudioInviteId();
    var laterId = laterGenerator.nextStudioInviteId();
    var systemGenerator = UuidGenerator.system();
    var firstSystemId = systemGenerator.nextStudioInviteId();
    var secondSystemId = systemGenerator.nextStudioInviteId();

    assertThat(earlierId).isEqualTo(StudioInviteId.parse("017f22e2-79b0-7cc3-98c4-dc0c0c07398f"));
    assertThat(UuidVersions.extractV7EpochMillis(earlierId.value())).isEqualTo(earlierMillis);
    assertThat(UuidVersions.extractV7EpochMillis(laterId.value())).isEqualTo(laterMillis);
    assertThat(earlierId.value().toString()).isLessThan(laterId.value().toString());
    assertThat(firstSystemId).isNotEqualTo(secondSystemId);
    assertThat(UuidVersions.isVersion(firstSystemId.value(), UuidVersions.VERSION_7)).isTrue();
    assertThat(UuidVersions.isVersion(secondSystemId.value(), UuidVersions.VERSION_7)).isTrue();
  }

  @Test
  void nextStudioRequestId_withAdvancingClockAndSystemGenerator_producesMonotonicUniqueV7Ids() {
    var earlierMillis = 1_645_557_742_000L; // 0x017F22E279B0
    var laterMillis = earlierMillis + 1L;
    var fixedBytes =
        new byte[] {
          0x0c,
          (byte) 0xc3,
          (byte) 0x18,
          (byte) 0xc4,
          (byte) 0xdc,
          0x0c,
          0x0c,
          0x07,
          0x39,
          (byte) 0x8f
        };
    var earlierGenerator =
        UuidGenerator.create(
            Clock.fixed(Instant.ofEpochMilli(earlierMillis), ZoneOffset.UTC),
            new FixedBytesSecureRandom(fixedBytes));
    var laterGenerator =
        UuidGenerator.create(
            Clock.fixed(Instant.ofEpochMilli(laterMillis), ZoneOffset.UTC),
            new FixedBytesSecureRandom(fixedBytes));

    var earlierId = earlierGenerator.nextStudioRequestId();
    var laterId = laterGenerator.nextStudioRequestId();
    var systemGenerator = UuidGenerator.system();
    var firstSystemId = systemGenerator.nextStudioRequestId();
    var secondSystemId = systemGenerator.nextStudioRequestId();

    assertThat(earlierId).isEqualTo(StudioRequestId.parse("017f22e2-79b0-7cc3-98c4-dc0c0c07398f"));
    assertThat(UuidVersions.extractV7EpochMillis(earlierId.value())).isEqualTo(earlierMillis);
    assertThat(UuidVersions.extractV7EpochMillis(laterId.value())).isEqualTo(laterMillis);
    assertThat(earlierId.value().toString()).isLessThan(laterId.value().toString());
    assertThat(firstSystemId).isNotEqualTo(secondSystemId);
    assertThat(UuidVersions.isVersion(firstSystemId.value(), UuidVersions.VERSION_7)).isTrue();
    assertThat(UuidVersions.isVersion(secondSystemId.value(), UuidVersions.VERSION_7)).isTrue();
  }

  @Test
  void nextV4_withAllOnesOrAllZerosRandomBytes_preservesVersion4AndVariant2() {
    var clock = Clock.fixed(Instant.EPOCH, ZoneOffset.UTC);
    var allZeros = new byte[16];
    var allOnes = new byte[16];
    fill(allOnes, (byte) 0xFF);

    var zeroUuid = UuidGenerator.create(clock, new FixedBytesSecureRandom(allZeros)).nextV4();
    var onesUuid = UuidGenerator.create(clock, new FixedBytesSecureRandom(allOnes)).nextV4();

    assertThat(zeroUuid.toString()).isEqualTo("00000000-0000-4000-8000-000000000000");
    assertThat(onesUuid.toString()).isEqualTo("ffffffff-ffff-4fff-bfff-ffffffffffff");
    assertThat(zeroUuid.version()).isEqualTo(4);
    assertThat(zeroUuid.variant()).isEqualTo(2);
    assertThat(onesUuid.version()).isEqualTo(4);
    assertThat(onesUuid.variant()).isEqualTo(2);
  }

  @Test
  void buildV7MostSigBits_boundaryAndOutOfRangeTimestamps_enforces48BitUnsignedRange() {
    var randomBytes = new byte[10];

    assertThatThrownBy(() -> DefaultUuidGenerator.buildV7MostSigBits(-1L, randomBytes))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("48-bit");
    assertThatThrownBy(
            () -> DefaultUuidGenerator.buildV7MostSigBits(0x1_0000_0000_0000L, randomBytes))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("48-bit");
    assertThat(DefaultUuidGenerator.buildV7MostSigBits(0L, randomBytes)).isEqualTo(0x7000L);
    assertThat(DefaultUuidGenerator.buildV7MostSigBits(0xFFFF_FFFF_FFFFL, randomBytes))
        .isEqualTo(0xFFFF_FFFF_FFFF_7000L);
  }

  private static final class FixedBytesSecureRandom extends SecureRandom {
    private static final long serialVersionUID = 1L;
    private final byte[] source;

    private FixedBytesSecureRandom(byte[] source) {
      this.source = source.clone();
    }

    @Override
    public void nextBytes(byte[] bytes) {
      System.arraycopy(source, 0, bytes, 0, bytes.length);
    }
  }
}
