package org.larpconnect.tayt.database.studio;

import com.google.errorprone.annotations.Immutable;
import java.time.Instant;
import java.util.Optional;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioInviteId;

/**
 * Immutable administrative projection of a Studio magic-link invite persisted in {@code
 * tayt_admin.studio_invites} and its {@code 1:0..1} attribute and lifecycle tables.
 *
 * <p>This projection never carries raw bearer tokens or {@code token_sha256} digests.
 *
 * @param id UUIDv7 invite identifier ({@code tayt_admin.studio_invites.id})
 * @param state computed lifecycle state ({@code REDEEMED > REVOKED > EXPIRED > ACTIVE})
 * @param createTime UTC creation timestamp ({@code tayt_admin.studio_invites.created_at})
 * @param expireTime UTC expiry timestamp strictly after {@code createTime}
 * @param restrictedEmail optional lowercase normalized verified email restriction
 * @param label optional trimmed single-line administrative label ({@code 1..255} characters)
 * @param redeemTime UTC redemption timestamp when {@code state == REDEEMED}
 * @param revokeTime UTC revocation timestamp when {@code state == REVOKED}
 * @param redeemedStudioPublicId external UUIDv4 public ID of the redeemed Studio when {@code state
 *     == REDEEMED}
 * @param redeemedStudioAlias validated alias of the redeemed Studio when {@code state == REDEEMED}
 */
@Immutable
public record StudioInviteRecord(
    StudioInviteId id,
    StudioInviteState state,
    Instant createTime,
    Instant expireTime,
    Optional<String> restrictedEmail,
    Optional<String> label,
    Optional<Instant> redeemTime,
    Optional<Instant> revokeTime,
    Optional<PublicStudioId> redeemedStudioPublicId,
    Optional<StudioAlias> redeemedStudioAlias) {
  /** Validates timestamps, optional attributes, and lifecycle field consistency. */
  public StudioInviteRecord {
    StudioInviteDatabaseSupport.requireExpireTimeAfterCreateTime(createTime, expireTime);
    restrictedEmail =
        StudioDatabaseSupport.normalizeOptionalEmail("restrictedEmail", restrictedEmail);
    label = StudioInviteDatabaseSupport.normalizeOptionalLabel(label);
    StudioInviteDatabaseSupport.requireConsistentLifecycleFields(
        state, createTime, redeemTime, revokeTime, redeemedStudioPublicId, redeemedStudioAlias);
  }

  /** Returns a string representation with {@code restrictedEmail} and {@code label} redacted. */
  @Override
  public String toString() {
    return "StudioInviteRecord[id="
        + id
        + ", state="
        + state
        + ", createTime="
        + createTime
        + ", expireTime="
        + expireTime
        + ", restrictedEmail="
        + restrictedEmail.map(ignored -> "[REDACTED]")
        + ", label="
        + label.map(ignored -> "[REDACTED]")
        + ", redeemTime="
        + redeemTime
        + ", revokeTime="
        + revokeTime
        + ", redeemedStudioPublicId="
        + redeemedStudioPublicId
        + ", redeemedStudioAlias="
        + redeemedStudioAlias
        + "]";
  }
}
