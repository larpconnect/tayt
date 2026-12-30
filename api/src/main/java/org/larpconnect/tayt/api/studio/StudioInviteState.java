package org.larpconnect.tayt.api.studio;

/**
 * Computed lifecycle state of a single-use Studio magic-link invite, matching {@code
 * StudioInviteState} in {@code openapi.json} (precedence: {@code REDEEMED > REVOKED > EXPIRED >
 * ACTIVE}).
 */
public enum StudioInviteState {
  /** Invite is unredeemed, unrevoked, and has not expired. */
  ACTIVE,
  /** Invite has been redeemed to create a Studio. */
  REDEEMED,
  /** Invite was revoked by an Instance Admin before redemption. */
  REVOKED,
  /** Invite passed its expiration timestamp without being redeemed or revoked. */
  EXPIRED
}
