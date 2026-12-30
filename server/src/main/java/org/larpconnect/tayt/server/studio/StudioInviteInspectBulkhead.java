package org.larpconnect.tayt.server.studio;

import java.time.Instant;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.studio.InspectStudioInviteOutcome;
import org.larpconnect.tayt.database.studio.StudioInviteRepository;
import org.larpconnect.tayt.server.auth.AdminAuthBulkhead;

/**
 * Request-path bulkhead bounding concurrent user-facing {@code POST /api/v1/studioInvites:inspect}
 * calls strictly below {@link AdminAuthBulkhead} and isolated from {@link StudioInviteBulkhead} so
 * inspect bursts fail closed with HTTP 503 without starving Instance Admin invite management or
 * auth traffic.
 */
public interface StudioInviteInspectBulkhead {
  /**
   * Creates a default {@link StudioInviteInspectBulkhead} acquiring its own inspection permit
   * before entering {@code adminAuthBulkhead}.
   *
   * @param adminAuthBulkhead shared {@code tayt_admin} bulkhead
   * @param studioInviteRepository {@code tayt_admin} Studio invite repository
   * @return configured {@link StudioInviteInspectBulkhead}
   */
  static StudioInviteInspectBulkhead create(
      AdminAuthBulkhead adminAuthBulkhead, StudioInviteRepository studioInviteRepository) {
    return DefaultStudioInviteInspectBulkhead.create(adminAuthBulkhead, studioInviteRepository);
  }

  /**
   * Executes {@link StudioInviteRepository#inspectInvite(UserId, String, Instant)} inside both the
   * invite inspection sub-bulkhead and {@link AdminAuthBulkhead}.
   *
   * @param callerUserId authenticated caller internal user identifier
   * @param tokenHashBase64Url canonical 43-character Base64URL SHA-256 digest of the candidate
   *     token
   * @param now evaluation timestamp for expiration checks
   * @return sealed non-PII inspection outcome
   */
  InspectStudioInviteOutcome inspectInvite(
      UserId callerUserId, String tokenHashBase64Url, Instant now);
}
