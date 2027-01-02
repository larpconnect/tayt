package org.larpconnect.tayt.database.studio;

import com.google.errorprone.annotations.Immutable;
import java.time.Instant;
import java.util.Optional;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioRequestId;

/**
 * Immutable requester-scoped projection of a Studio approval request persisted across the eight
 * {@code tayt_user}-readable {@code tayt_admin.studio_request*} tables and {@code
 * tayt_user.studios}.
 *
 * <p>This projection physically omits {@code privateReason}, deciding-admin attribution, and
 * cross-user requester identity fields.
 *
 * @param id RFC 9562 UUIDv7 request identifier ({@code tayt_admin.studio_requests.id})
 * @param status persisted lifecycle status ({@code PENDING}, {@code APPROVED}, {@code REJECTED}, or
 *     {@code CANCELLED})
 * @param displayName trimmed single-line requested Studio display name ({@code 1..120} characters)
 * @param alias validated non-UUID {@code [a-z]} kebab-case requested Studio alias
 * @param description optional {@code \n}-normalized public Studio description ({@code <= 2000}
 *     characters)
 * @param requestNote optional {@code \n}-normalized requester note to Instance Admins ({@code <=
 *     1000} characters)
 * @param createTime UTC submission timestamp ({@code tayt_admin.studio_requests.created_at})
 * @param approveTime UTC approval timestamp when {@code status == APPROVED}
 * @param rejectTime UTC rejection timestamp when {@code status == REJECTED}
 * @param cancelTime UTC cancellation timestamp when {@code status == CANCELLED}
 * @param sharedReason optional {@code \n}-normalized rejection reason shared with the requester
 *     ({@code <= 500} characters, present only when {@code status == REJECTED})
 * @param approvedStudioPublicId external UUIDv4 public ID of the materialized Studio when {@code
 *     status == APPROVED}
 * @param approvedStudioAlias validated alias of the materialized Studio when {@code status ==
 *     APPROVED}
 */
@Immutable
public record StudioRequestRecord(
    StudioRequestId id,
    StudioRequestStatus status,
    String displayName,
    StudioAlias alias,
    Optional<String> description,
    Optional<String> requestNote,
    Instant createTime,
    Optional<Instant> approveTime,
    Optional<Instant> rejectTime,
    Optional<Instant> cancelTime,
    Optional<String> sharedReason,
    Optional<PublicStudioId> approvedStudioPublicId,
    Optional<StudioAlias> approvedStudioAlias) {
  /** Normalizes text attributes and enforces lifecycle timestamp and attribute invariants. */
  public StudioRequestRecord {
    displayName = StudioDatabaseSupport.normalizeDisplayName(displayName);
    description = StudioDatabaseSupport.normalizeOptionalDescription(description);
    requestNote = StudioRequestDatabaseSupport.normalizeOptionalRequestNote(requestNote);
    sharedReason = StudioRequestDatabaseSupport.normalizeOptionalSharedReason(sharedReason);
    StudioRequestDatabaseSupport.requireConsistentRequestFields(
        status,
        createTime,
        approveTime,
        rejectTime,
        cancelTime,
        sharedReason,
        approvedStudioPublicId,
        approvedStudioAlias);
  }
}
