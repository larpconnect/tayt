package org.larpconnect.tayt.database.studio;

import java.time.Instant;
import java.util.Optional;
import org.larpconnect.tayt.common.id.StudioInviteId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.tx.AdminTransactionRunner;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Default {@link StudioInviteRepository} orchestrating transactional {@code @AdminDatabase} Studio
 * invite minting, newest-first cursor pagination, idempotent revocation, and non-PII inspection
 * over {@link StudioInviteAdminQueries} and pure helpers in {@link StudioInviteDatabaseSupport}.
 */
final class DefaultStudioInviteRepository implements StudioInviteRepository {
  private final StudioInviteAdminQueries adminQueries;
  private final AdminTransactionRunner adminTransactionRunner;

  private DefaultStudioInviteRepository(
      StudioInviteAdminQueries adminQueries, AdminTransactionRunner adminTransactionRunner) {
    this.adminQueries = adminQueries;
    this.adminTransactionRunner = adminTransactionRunner;
  }

  static DefaultStudioInviteRepository create(
      JdbcClient adminJdbcClient, AdminTransactionRunner adminTransactionRunner) {
    return createWithDependencies(
        StudioInviteAdminQueries.create(adminJdbcClient), adminTransactionRunner);
  }

  private static DefaultStudioInviteRepository createWithDependencies(
      StudioInviteAdminQueries adminQueries, AdminTransactionRunner adminTransactionRunner) {
    return new DefaultStudioInviteRepository(adminQueries, adminTransactionRunner);
  }

  @Override
  public CreateStudioInviteOutcome createInvite(CreateStudioInviteCommand command) {
    return adminTransactionRunner.execute(() -> createInviteInTransaction(command));
  }

  @Override
  public StudioInvitePageResult listInvites(
      UserId actorUserId, int pageSize, Optional<String> pageToken, Instant now) {
    var validatedPageSize = StudioDatabaseSupport.requireValidPageSize(pageSize);
    return adminTransactionRunner.execute(
        () -> listInvitesInTransaction(actorUserId, validatedPageSize, pageToken, now));
  }

  @Override
  public RevokeStudioInviteOutcome revokeInvite(
      UserId actorUserId, StudioInviteId inviteId, Instant revokedAt) {
    return adminTransactionRunner.execute(
        () -> revokeInviteInTransaction(actorUserId, inviteId, revokedAt));
  }

  @Override
  public InspectStudioInviteOutcome inspectInvite(
      UserId callerUserId, String tokenHashBase64Url, Instant now) {
    var validatedHash =
        StudioInviteDatabaseSupport.requireSha256Base64Url(
            "tokenHashBase64Url", tokenHashBase64Url);
    var row =
        adminTransactionRunner.execute(
            () -> adminQueries.findInviteInspection(callerUserId, validatedHash));
    return StudioInviteDatabaseSupport.evaluateInspection(row, now);
  }

  private CreateStudioInviteOutcome createInviteInTransaction(CreateStudioInviteCommand command) {
    var isAdmin = adminQueries.existsInstanceAdmin(command.createdByUserId());
    return StudioInviteDatabaseSupport.routeAdminAuthorized(
        isAdmin,
        CreateStudioInviteOutcome.Forbidden::new,
        () -> insertInviteAndBuildOutcome(command));
  }

  private CreateStudioInviteOutcome insertInviteAndBuildOutcome(CreateStudioInviteCommand command) {
    adminQueries.insertInvite(command);
    StudioDatabaseSupport.runIfPresent(
        command.restrictedEmail(),
        email -> adminQueries.insertEmailRestriction(command.inviteId(), email));
    StudioDatabaseSupport.runIfPresent(
        command.label(), label -> adminQueries.insertLabel(command.inviteId(), label));
    return StudioInviteDatabaseSupport.createdInviteOutcome(command);
  }

  private StudioInvitePageResult listInvitesInTransaction(
      UserId actorUserId, int pageSize, Optional<String> pageToken, Instant now) {
    var isAdmin = adminQueries.existsInstanceAdmin(actorUserId);
    return StudioInviteDatabaseSupport.routeAdminAuthorized(
        isAdmin,
        StudioInvitePageResult.Forbidden::new,
        () -> decodeCursorAndListInvites(pageSize, pageToken, now));
  }

  private StudioInvitePageResult decodeCursorAndListInvites(
      int pageSize, Optional<String> pageToken, Instant now) {
    return StudioInviteDatabaseSupport.routePageToken(
        pageToken, cursor -> fetchInvitePage(pageSize, cursor, now));
  }

  private StudioInvitePageResult fetchInvitePage(
      int pageSize, Optional<StudioInvitePageCursor> cursor, Instant now) {
    var fetchedRows =
        adminQueries.listInvites(cursor, StudioDatabaseSupport.fetchLimit(pageSize), now);
    return StudioInvitePageCursor.buildPage(fetchedRows, pageSize);
  }

  private RevokeStudioInviteOutcome revokeInviteInTransaction(
      UserId actorUserId, StudioInviteId inviteId, Instant revokedAt) {
    var isAdmin = adminQueries.existsInstanceAdmin(actorUserId);
    return StudioInviteDatabaseSupport.routeAdminAuthorized(
        isAdmin,
        RevokeStudioInviteOutcome.Forbidden::new,
        () -> lockAndRevokeInvite(actorUserId, inviteId, revokedAt));
  }

  private RevokeStudioInviteOutcome lockAndRevokeInvite(
      UserId actorUserId, StudioInviteId inviteId, Instant revokedAt) {
    var lockedCreateTime = adminQueries.lockInviteById(inviteId);
    return StudioInviteDatabaseSupport.routeInviteLocked(
        lockedCreateTime,
        createTime -> verifyUnredeemedAndRevoke(actorUserId, inviteId, createTime, revokedAt));
  }

  private RevokeStudioInviteOutcome verifyUnredeemedAndRevoke(
      UserId actorUserId, StudioInviteId inviteId, Instant createTime, Instant revokedAt) {
    var redeemed = adminQueries.existsRedemption(inviteId);
    return StudioInviteDatabaseSupport.routeNotRedeemed(
        redeemed,
        () ->
            recordRevocationAndReload(
                actorUserId,
                inviteId,
                StudioInviteDatabaseSupport.clampNotBefore(createTime, revokedAt)));
  }

  private RevokeStudioInviteOutcome recordRevocationAndReload(
      UserId actorUserId, StudioInviteId inviteId, Instant effectiveRevokedAt) {
    adminQueries.insertRevocationIdempotent(inviteId, actorUserId, effectiveRevokedAt);
    var reloaded = adminQueries.findInviteById(inviteId, effectiveRevokedAt);
    return StudioInviteDatabaseSupport.requireRevokedInvite(inviteId, reloaded);
  }
}
