package org.larpconnect.tayt.api.auth;

/**
 * Active instance-level registration mode governing Studio creation and approval requests, matching
 * {@code StudioRegistrationMode} in {@code openapi.json}.
 */
public enum StudioRegistrationMode {
  /** Only Instance Admins may create Studios (fail-closed default). */
  ADMIN_ONLY,
  /** Instance Admins or Users redeeming a single-use magic-link invite may create Studios. */
  INVITE_ONLY,
  /**
   * Onboarded Users may submit bounded Studio approval requests for Instance Admin review, while
   * Instance Admins and valid magic-link invite holders may still create Studios directly.
   */
  ADMIN_APPROVAL,
  /** Onboarded Users may create Studios within the configured per-User ownership quota. */
  SELF_SERVE
}
