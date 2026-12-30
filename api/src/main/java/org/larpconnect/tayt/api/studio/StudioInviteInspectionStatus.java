package org.larpconnect.tayt.api.studio;

/**
 * Non-PII preflight inspection outcome for a candidate Studio magic-link invite token, matching
 * {@code StudioInviteInspectionStatus} in {@code openapi.json}.
 */
public enum StudioInviteInspectionStatus {
  /** Invite is active and usable by the authenticated caller. */
  USABLE,
  /** Invite is active but restricted to a different verified email address. */
  EMAIL_MISMATCH,
  /** Invite has passed its expiration timestamp. */
  EXPIRED,
  /** Invite has already been redeemed to create a Studio. */
  ALREADY_REDEEMED,
  /** Invite has been revoked by an Instance Admin. */
  REVOKED,
  /** Submitted token is syntactically invalid or does not match any invite. */
  INVALID_TOKEN
}
