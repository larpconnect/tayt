package org.larpconnect.tayt.database.studio;

/**
 * Instance-level registration policy mode governing direct Studio creation and Studio approval
 * request submission inside {@code :database} repositories.
 */
public enum StudioCreationMode {
  /** Only Instance Admins (or valid single-use invite redemptions) may create Studios. */
  ADMIN_ONLY,
  /** Instance Admins or Users redeeming a single-use magic-link invite may create Studios. */
  INVITE_ONLY,
  /**
   * Onboarded non-Instance Admins submit Studio approval requests rather than creating Studios
   * directly (unless redeeming a valid single-use magic-link invite).
   */
  ADMIN_APPROVAL,
  /** Onboarded Users may create Studios directly within per-User ownership quotas. */
  SELF_SERVE
}
