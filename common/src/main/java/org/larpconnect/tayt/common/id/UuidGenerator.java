package org.larpconnect.tayt.common.id;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.UUID;

/** Generates RFC 9562 UUIDv7 and UUIDv4 identifiers backed by {@link SecureRandom}. */
public interface UuidGenerator {
  /** Generates a new RFC 9562 version-7 (time-ordered) UUID. */
  UUID nextV7();

  /** Generates a new RFC 9562 version-4 (random) UUID. */
  UUID nextV4();

  /** Generates a new internal version-7 {@link UserId}. */
  default UserId nextUserId() {
    return new UserId(nextV7());
  }

  /** Generates a new external version-4 {@link PublicUserId}. */
  default PublicUserId nextPublicUserId() {
    return new PublicUserId(nextV4());
  }

  /** Generates a new internal version-7 {@link StudioId}. */
  default StudioId nextStudioId() {
    return new StudioId(nextV7());
  }

  /** Generates a new external version-4 {@link PublicStudioId}. */
  default PublicStudioId nextPublicStudioId() {
    return new PublicStudioId(nextV4());
  }

  /** Generates a new version-7 {@link StudioInviteId}. */
  default StudioInviteId nextStudioInviteId() {
    return new StudioInviteId(nextV7());
  }

  /** Generates a new version-7 {@link StudioRequestId}. */
  default StudioRequestId nextStudioRequestId() {
    return new StudioRequestId(nextV7());
  }

  /** Generates a new generic version-7 {@link EntityId}. */
  default EntityId nextEntityId() {
    return new EntityId(nextV7());
  }

  /** Creates a system-clock, {@link SecureRandom}-backed {@link UuidGenerator}. */
  static UuidGenerator system() {
    return DefaultUuidGenerator.system();
  }

  /** Creates a {@link UuidGenerator} using the given {@link Clock} and {@link SecureRandom}. */
  static UuidGenerator create(Clock clock, SecureRandom secureRandom) {
    return DefaultUuidGenerator.create(clock, secureRandom);
  }
}
