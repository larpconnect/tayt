package org.larpconnect.tayt.database.studio;

import com.google.errorprone.annotations.Immutable;
import java.time.Instant;
import java.util.Optional;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.StudioRequestId;

/**
 * Immutable Instance Admin projection of a Studio approval request combining the core {@link
 * StudioRequestRecord} with requester identity/email, deciding-admin attribution, and admin-only
 * {@code privateReason}.
 *
 * @param request core Studio request attributes and lifecycle timestamps
 * @param requesterPublicId external UUIDv4 public ID of the requesting User
 * @param requesterDisplayName portable profile display name of the requesting User
 * @param requesterEmail normalized lowercase primary email of the requesting User
 * @param decidedByPublicId external UUIDv4 public ID of the approving or rejecting Instance Admin
 *     when {@code status} is {@code APPROVED} or {@code REJECTED}
 * @param decidedByEmail normalized lowercase primary email of the approving or rejecting Instance
 *     Admin when {@code status} is {@code APPROVED} or {@code REJECTED}
 * @param privateReason optional {@code \n}-normalized admin-only private rejection note ({@code <=
 *     1000} characters, present only when {@code status == REJECTED})
 */
@Immutable
public record AdminStudioRequestRecord(
    StudioRequestRecord request,
    PublicUserId requesterPublicId,
    String requesterDisplayName,
    String requesterEmail,
    Optional<PublicUserId> decidedByPublicId,
    Optional<String> decidedByEmail,
    Optional<String> privateReason) {
  /**
   * Validates requester/moderator identity fields, private reason bounds, and status invariants.
   */
  public AdminStudioRequestRecord {
    requesterDisplayName =
        StudioRequestDatabaseSupport.normalizeRequesterDisplayName(requesterDisplayName);
    requesterEmail = StudioDatabaseSupport.normalizeEmail("requesterEmail", requesterEmail);
    decidedByEmail = StudioDatabaseSupport.normalizeOptionalEmail("decidedByEmail", decidedByEmail);
    privateReason = StudioRequestDatabaseSupport.normalizeOptionalPrivateReason(privateReason);
    StudioRequestDatabaseSupport.requireConsistentAdminFields(
        request.status(), decidedByPublicId, decidedByEmail, privateReason);
  }

  public StudioRequestId id() {
    return request.id();
  }

  public StudioRequestStatus status() {
    return request.status();
  }

  public Instant createTime() {
    return request.createTime();
  }

  /** Returns a string representation with {@code privateReason} redacted. */
  @Override
  public String toString() {
    return "AdminStudioRequestRecord[request="
        + request
        + ", requesterPublicId="
        + requesterPublicId
        + ", requesterDisplayName="
        + requesterDisplayName
        + ", requesterEmail="
        + requesterEmail
        + ", decidedByPublicId="
        + decidedByPublicId
        + ", decidedByEmail="
        + decidedByEmail
        + ", privateReason="
        + privateReason.map(ignored -> "[REDACTED]")
        + "]";
  }
}
