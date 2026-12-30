package org.larpconnect.tayt.api.studio;

import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.common.id.StudioInviteId;

/**
 * Port interface decoupling the {@code :api} {@code /api/v1/studioInvites*} endpoints from {@code
 * :server} Instance Admin policy enforcement, concurrency bulkheads, and {@code :database}
 * repositories.
 */
public interface StudioInviteService {
  /**
   * Mints a single-use 256-bit Base64URL Studio magic-link invite for an Instance Admin, persisting
   * only its 32-byte SHA-256 digest in {@code tayt_admin}.
   */
  CreateStudioInviteResult createStudioInvite(
      TaytAuthenticatedPrincipal principal, CreateStudioInviteCommand command);

  /**
   * Lists Studio invites newest-first with AIP-158 keyset cursor pagination exclusively for
   * Instance Admins, without exposing raw tokens or SHA-256 digests.
   */
  ListStudioInvitesResult listStudioInvites(
      TaytAuthenticatedPrincipal principal, StudioInvitePageRequest pageRequest);

  /**
   * Idempotently revokes an unredeemed Studio invite for an Instance Admin, returning conflict if
   * the invite has already been redeemed.
   */
  RevokeStudioInviteResult revokeStudioInvite(
      TaytAuthenticatedPrincipal principal, StudioInviteId studioInviteId);

  /**
   * Preflight-inspects a candidate Studio magic-link invite token for an authenticated User without
   * mutating state or leaking PII.
   */
  InspectStudioInviteResult inspectStudioInvite(
      TaytAuthenticatedPrincipal principal, InspectStudioInviteCommand command);
}
