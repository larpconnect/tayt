package org.larpconnect.tayt.database.studio;

import com.google.errorprone.annotations.Immutable;

/**
 * Exhaustive sealed outcome of idempotent {@code @AdminDatabase} Studio invite revocation executed
 * by {@link StudioInviteRepository#revokeInvite}.
 */
@Immutable
public sealed interface RevokeStudioInviteOutcome
    permits RevokeStudioInviteOutcome.Revoked,
        RevokeStudioInviteOutcome.Forbidden,
        RevokeStudioInviteOutcome.NotFound,
        RevokeStudioInviteOutcome.AlreadyRedeemed {
  /**
   * The invite is revoked (either newly recorded or preserved idempotently).
   *
   * @param invite authoritative persisted {@link StudioInviteRecord} in {@link
   *     StudioInviteState#REVOKED}
   */
  @Immutable
  record Revoked(StudioInviteRecord invite) implements RevokeStudioInviteOutcome {}

  /** The acting User does not hold an active {@code tayt_admin.instance_admins} grant. */
  @Immutable
  record Forbidden() implements RevokeStudioInviteOutcome {}

  /** No invite row exists with the requested UUIDv7 identifier. */
  @Immutable
  record NotFound() implements RevokeStudioInviteOutcome {}

  /** The invite was already redeemed to create a Studio and cannot be revoked. */
  @Immutable
  record AlreadyRedeemed() implements RevokeStudioInviteOutcome {}
}
