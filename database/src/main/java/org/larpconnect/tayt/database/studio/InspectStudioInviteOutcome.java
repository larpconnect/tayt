package org.larpconnect.tayt.database.studio;

import com.google.errorprone.annotations.Immutable;
import java.time.Instant;

/**
 * Exhaustive non-PII sealed outcome of read-only preflight Studio invite inspection executed by
 * {@link StudioInviteRepository#inspectInvite}.
 *
 * <p>No variant carries {@code restrictedEmail}, administrative {@code label}, invite resource ID,
 * creator identity, or redeemer identity.
 */
@Immutable
public sealed interface InspectStudioInviteOutcome
    permits InspectStudioInviteOutcome.Usable,
        InspectStudioInviteOutcome.EmailMismatch,
        InspectStudioInviteOutcome.Expired,
        InspectStudioInviteOutcome.AlreadyRedeemed,
        InspectStudioInviteOutcome.Revoked,
        InspectStudioInviteOutcome.InvalidToken {
  /**
   * The invite is active, unexpired, unrevoked, unredeemed, and eligible for the inspecting User.
   *
   * @param expireTime UTC timestamp after which the invite expires
   */
  @Immutable
  record Usable(Instant expireTime) implements InspectStudioInviteOutcome {}

  /** The invite is restricted to a verified email address not owned by the inspecting User. */
  @Immutable
  record EmailMismatch() implements InspectStudioInviteOutcome {}

  /** The invite is unredeemed and unrevoked, and {@code now >= expires_at}. */
  @Immutable
  record Expired() implements InspectStudioInviteOutcome {}

  /** The invite has already been redeemed to create a Studio. */
  @Immutable
  record AlreadyRedeemed() implements InspectStudioInviteOutcome {}

  /** The invite has been administratively revoked prior to redemption. */
  @Immutable
  record Revoked() implements InspectStudioInviteOutcome {}

  /** No persisted invite matches the submitted token digest. */
  @Immutable
  record InvalidToken() implements InspectStudioInviteOutcome {}
}
