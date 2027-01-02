package org.larpconnect.tayt.database.studio;

import com.google.errorprone.annotations.Immutable;
import java.time.Instant;
import java.util.Optional;
import org.larpconnect.tayt.common.id.StudioRequestId;
import org.larpconnect.tayt.common.id.UserId;

/**
 * Immutable command carrying validated identifiers, dual-visibility moderation reasons, and
 * timestamp for Instance Admin Studio request rejection on {@code @AdminDatabase}.
 *
 * @param actorUserId internal UUIDv7 identifier of the acting Instance Admin
 * @param requestId RFC 9562 UUIDv7 identifier of the {@code PENDING} Studio request to reject
 * @param sharedReason optional {@code \n}-normalized rejection reason visible to the requester
 *     ({@code <= 500} characters; blank treated as absent)
 * @param privateReason optional {@code \n}-normalized private moderation note visible only to
 *     Instance Admins ({@code <= 1000} characters; blank treated as absent)
 * @param now UTC rejection timestamp applied to persisted rejection rows
 */
@Immutable
public record RejectStudioRequestCommand(
    UserId actorUserId,
    StudioRequestId requestId,
    Optional<String> sharedReason,
    Optional<String> privateReason,
    Instant now) {
  /** Normalizes optional shared ({@code <= 500}) and private ({@code <= 1000}) reason texts. */
  public RejectStudioRequestCommand {
    sharedReason = StudioRequestDatabaseSupport.normalizeOptionalSharedReason(sharedReason);
    privateReason = StudioRequestDatabaseSupport.normalizeOptionalPrivateReason(privateReason);
  }

  /** Returns a string representation with {@code privateReason} redacted. */
  @Override
  public String toString() {
    return "RejectStudioRequestCommand[actorUserId="
        + actorUserId
        + ", requestId="
        + requestId
        + ", sharedReason="
        + sharedReason
        + ", privateReason="
        + privateReason.map(ignored -> "[REDACTED]")
        + ", now="
        + now
        + "]";
  }
}
