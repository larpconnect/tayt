package org.larpconnect.tayt.database.studio;

import java.time.Instant;
import java.util.Optional;
import org.larpconnect.tayt.common.id.StudioInviteId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.tx.AdminTransactionRunner;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Schema-qualified {@code @AdminDatabase} repository managing single-use Studio magic-link invites
 * stored across {@code tayt_admin.studio_invites} and its {@code 1:0..1} attribute and lifecycle
 * tables.
 */
public interface StudioInviteRepository {
  /**
   * Creates the default {@link StudioInviteRepository} backed by the administration {@link
   * JdbcClient} and {@link AdminTransactionRunner}.
   *
   * @param adminJdbcClient {@code tayt_admin} {@link JdbcClient}
   * @param adminTransactionRunner {@code tayt_admin} transaction runner
   * @return configured {@link StudioInviteRepository}
   */
  static StudioInviteRepository create(
      JdbcClient adminJdbcClient, AdminTransactionRunner adminTransactionRunner) {
    return DefaultStudioInviteRepository.create(adminJdbcClient, adminTransactionRunner);
  }

  /**
   * Verifies transactional {@code tayt_admin.instance_admins} membership and atomically inserts
   * {@code tayt_admin.studio_invites} alongside any optional email restriction and administrative
   * label rows.
   *
   * @param command immutable validated invite creation command carrying a 32-byte {@code SHA-256}
   *     token digest
   * @return {@link CreateStudioInviteOutcome.Created} or {@link
   *     CreateStudioInviteOutcome.Forbidden}
   */
  CreateStudioInviteOutcome createInvite(CreateStudioInviteCommand command);

  /**
   * Verifies transactional {@code tayt_admin.instance_admins} membership and lists Studio invites
   * newest-first ({@code created_at DESC, id DESC}) with opaque Base64URL keyset pagination, never
   * selecting or exposing {@code token_sha256}.
   *
   * @param actorUserId internal UUIDv7 identifier of the calling User
   * @param pageSize requested page size in the inclusive range {@code 1..100}
   * @param pageToken optional opaque Base64URL cursor token from a prior page
   * @param now UTC evaluation timestamp for computing {@link StudioInviteState#EXPIRED}
   * @return {@link StudioInvitePageResult.Page}, {@link StudioInvitePageResult.InvalidPageToken},
   *     or {@link StudioInvitePageResult.Forbidden}
   */
  StudioInvitePageResult listInvites(
      UserId actorUserId, int pageSize, Optional<String> pageToken, Instant now);

  /**
   * Verifies transactional {@code tayt_admin.instance_admins} membership, locks {@code
   * tayt_admin.studio_invites} with {@code FOR NO KEY UPDATE}, rejects already-redeemed invites,
   * and idempotently records {@code tayt_admin.studio_invite_revocations}.
   *
   * @param actorUserId internal UUIDv7 identifier of the calling User
   * @param inviteId RFC 9562 UUIDv7 identifier of the invite to revoke
   * @param revokedAt UTC revocation timestamp recorded if not already revoked
   * @return sealed {@link RevokeStudioInviteOutcome}
   */
  RevokeStudioInviteOutcome revokeInvite(
      UserId actorUserId, StudioInviteId inviteId, Instant revokedAt);

  /**
   * Executes a read-only preflight inspection by 32-byte {@code SHA-256} token digest without
   * mutating state or exposing PII ({@code restrictedEmail}, {@code label}, creator, or redeemer).
   *
   * @param callerUserId internal UUIDv7 identifier of the authenticated inspecting User
   * @param tokenHashBase64Url canonical unpadded Base64URL encoding of the 32-byte {@code SHA-256}
   *     digest of the candidate token
   * @param now UTC evaluation timestamp for expiry checks ({@code now >= expires_at})
   * @return non-PII {@link InspectStudioInviteOutcome}
   */
  InspectStudioInviteOutcome inspectInvite(
      UserId callerUserId, String tokenHashBase64Url, Instant now);
}
