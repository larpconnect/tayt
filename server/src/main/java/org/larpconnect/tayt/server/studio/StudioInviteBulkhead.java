package org.larpconnect.tayt.server.studio;

import java.time.Instant;
import java.util.Optional;
import org.larpconnect.tayt.common.id.StudioInviteId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.studio.CreateStudioInviteCommand;
import org.larpconnect.tayt.database.studio.CreateStudioInviteOutcome;
import org.larpconnect.tayt.database.studio.RevokeStudioInviteOutcome;
import org.larpconnect.tayt.database.studio.StudioInvitePageResult;
import org.larpconnect.tayt.database.studio.StudioInviteRepository;
import org.larpconnect.tayt.server.auth.AdminAuthBulkhead;

/**
 * Request-path bulkhead bounding concurrent Instance Admin {@code POST/GET /api/v1/studioInvites}
 * and {@code :revoke} operations strictly below {@link AdminAuthBulkhead} and isolated from {@link
 * StudioInviteInspectBulkhead}.
 */
public interface StudioInviteBulkhead {
  /**
   * Creates a default {@link StudioInviteBulkhead} acquiring its own admin-invite permit before
   * entering {@code adminAuthBulkhead}.
   *
   * @param adminAuthBulkhead shared {@code tayt_admin} bulkhead
   * @param studioInviteRepository {@code tayt_admin} Studio invite repository
   * @return configured {@link StudioInviteBulkhead}
   */
  static StudioInviteBulkhead create(
      AdminAuthBulkhead adminAuthBulkhead, StudioInviteRepository studioInviteRepository) {
    return DefaultStudioInviteBulkhead.create(adminAuthBulkhead, studioInviteRepository);
  }

  /**
   * Executes {@link StudioInviteRepository#createInvite(CreateStudioInviteCommand)} inside both the
   * invite sub-bulkhead and {@link AdminAuthBulkhead}.
   *
   * @param command validated database create-invite command carrying a SHA-256 digest
   * @return sealed create-invite outcome
   */
  CreateStudioInviteOutcome createInvite(CreateStudioInviteCommand command);

  /**
   * Executes {@link StudioInviteRepository#listInvites(UserId, int, Optional, Instant)} inside both
   * the invite sub-bulkhead and {@link AdminAuthBulkhead}.
   *
   * @param actorUserId authenticated caller internal user identifier
   * @param pageSize bounded page size ({@code 1..100})
   * @param pageToken optional Base64URL keyset cursor token
   * @param now evaluation timestamp for computed expiration state
   * @return sealed page result
   */
  StudioInvitePageResult listInvites(
      UserId actorUserId, int pageSize, Optional<String> pageToken, Instant now);

  /**
   * Executes {@link StudioInviteRepository#revokeInvite(UserId, StudioInviteId, Instant)} inside
   * both the invite sub-bulkhead and {@link AdminAuthBulkhead}.
   *
   * @param actorUserId authenticated caller internal user identifier
   * @param inviteId target UUIDv7 invite identifier
   * @param revokedAt revocation timestamp
   * @return sealed revoke outcome
   */
  RevokeStudioInviteOutcome revokeInvite(
      UserId actorUserId, StudioInviteId inviteId, Instant revokedAt);
}
