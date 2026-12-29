package org.larpconnect.tayt.api.auth;

/**
 * Active instance-level registration mode governing Studio creation, matching {@code
 * StudioRegistrationMode} in {@code openapi.json}.
 */
public enum StudioRegistrationMode {
  /** Only Instance Admins may create Studios (fail-closed default). */
  ADMIN_ONLY,
  /** Onboarded Users may create Studios within the configured per-User ownership quota. */
  SELF_SERVE
}
