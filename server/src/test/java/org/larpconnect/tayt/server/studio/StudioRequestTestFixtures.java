package org.larpconnect.tayt.server.studio;

import java.time.Instant;
import java.util.Optional;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioRequestId;
import org.larpconnect.tayt.database.studio.AdminStudioRequestRecord;
import org.larpconnect.tayt.database.studio.StudioRequestRecord;
import org.larpconnect.tayt.database.studio.StudioRequestStatus;

/** Shared immutable Studio request record fixtures for {@code :server} Layer 1 tests. */
public final class StudioRequestTestFixtures {
  /** Sample canonical Studio alias used across Studio request tests. */
  public static final StudioAlias LANTERN_ALIAS = StudioAlias.parse("lantern-guild");

  /** Sample display name matching {@link #LANTERN_ALIAS}. */
  public static final String LANTERN_DISPLAY_NAME = "Lantern Guild";

  private StudioRequestTestFixtures() {}

  /** Builds a {@code PENDING} {@link StudioRequestRecord} fixture. */
  public static StudioRequestRecord pendingRecord(
      StudioRequestId requestId,
      Instant createdAt,
      Optional<String> description,
      Optional<String> requestNote) {
    return new StudioRequestRecord(
        requestId,
        StudioRequestStatus.PENDING,
        LANTERN_DISPLAY_NAME,
        LANTERN_ALIAS,
        description,
        requestNote,
        createdAt,
        Optional.empty(),
        Optional.empty(),
        Optional.empty(),
        Optional.empty(),
        Optional.empty(),
        Optional.empty());
  }

  /** Builds an {@code APPROVED} {@link StudioRequestRecord} fixture. */
  public static StudioRequestRecord approvedRecord(
      StudioRequestId requestId, PublicStudioId studioPublicId, Instant createdAt) {
    return new StudioRequestRecord(
        requestId,
        StudioRequestStatus.APPROVED,
        LANTERN_DISPLAY_NAME,
        LANTERN_ALIAS,
        Optional.empty(),
        Optional.empty(),
        createdAt,
        Optional.of(createdAt.plusSeconds(30)),
        Optional.empty(),
        Optional.empty(),
        Optional.empty(),
        Optional.of(studioPublicId),
        Optional.of(LANTERN_ALIAS));
  }

  /** Builds a {@code REJECTED} {@link StudioRequestRecord} fixture. */
  public static StudioRequestRecord rejectedRecord(
      StudioRequestId requestId, Instant createdAt, Optional<String> sharedReason) {
    return new StudioRequestRecord(
        requestId,
        StudioRequestStatus.REJECTED,
        LANTERN_DISPLAY_NAME,
        LANTERN_ALIAS,
        Optional.empty(),
        Optional.empty(),
        createdAt,
        Optional.empty(),
        Optional.of(createdAt.plusSeconds(45)),
        Optional.empty(),
        sharedReason,
        Optional.empty(),
        Optional.empty());
  }

  /** Builds a {@code CANCELLED} {@link StudioRequestRecord} fixture. */
  public static StudioRequestRecord cancelledRecord(StudioRequestId requestId, Instant createdAt) {
    return new StudioRequestRecord(
        requestId,
        StudioRequestStatus.CANCELLED,
        LANTERN_DISPLAY_NAME,
        LANTERN_ALIAS,
        Optional.empty(),
        Optional.empty(),
        createdAt,
        Optional.empty(),
        Optional.empty(),
        Optional.of(createdAt.plusSeconds(15)),
        Optional.empty(),
        Optional.empty(),
        Optional.empty());
  }

  /** Wraps a {@link StudioRequestRecord} in an Instance Admin moderation projection fixture. */
  public static AdminStudioRequestRecord adminRecord(
      StudioRequestRecord core,
      PublicUserId requesterId,
      PublicUserId decidedById,
      Optional<String> privateReason) {
    return new AdminStudioRequestRecord(
        core,
        requesterId,
        "Rowan Vale",
        "rowan@example.org",
        Optional.of(decidedById),
        Optional.of("ops@example.org"),
        privateReason);
  }
}
