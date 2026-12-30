package org.larpconnect.tayt.database.studio;

/**
 * Computed lifecycle state of a single-use Studio magic-link invite stored across {@code
 * tayt_admin.studio_invites} and its {@code 1:0..1} redemption and revocation tables.
 *
 * <p>Precedence is strictly {@code REDEEMED > REVOKED > EXPIRED} (when {@code now >= expires_at})
 * {@code > ACTIVE}.
 */
public enum StudioInviteState {
  /** Invite is unredeemed, unrevoked, and strictly before {@code expires_at}. */
  ACTIVE,
  /** Invite has been atomically redeemed to create a Studio. */
  REDEEMED,
  /** Invite has been administratively revoked prior to redemption. */
  REVOKED,
  /** Invite is unredeemed and unrevoked, and {@code now >= expires_at}. */
  EXPIRED
}
