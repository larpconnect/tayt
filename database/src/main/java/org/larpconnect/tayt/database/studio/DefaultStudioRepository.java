package org.larpconnect.tayt.database.studio;

import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.tx.AdminTransactionRunner;
import org.larpconnect.tayt.database.tx.UserRlsTransactionRunner;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Default {@link StudioRepository} orchestrating atomic {@code @AdminDatabase} Studio creation and
 * {@code @Primary} {@code tayt_user} RLS reads over {@link StudioAdminQueries}, {@link
 * StudioUserQueries}, and pure helpers in {@link StudioDatabaseSupport}.
 */
final class DefaultStudioRepository implements StudioRepository {
  private final StudioAdminQueries adminQueries;
  private final AdminTransactionRunner adminTransactionRunner;
  private final StudioUserQueries userQueries;
  private final UserRlsTransactionRunner userRlsTransactionRunner;

  private DefaultStudioRepository(
      StudioAdminQueries adminQueries,
      AdminTransactionRunner adminTransactionRunner,
      StudioUserQueries userQueries,
      UserRlsTransactionRunner userRlsTransactionRunner) {
    this.adminQueries = adminQueries;
    this.adminTransactionRunner = adminTransactionRunner;
    this.userQueries = userQueries;
    this.userRlsTransactionRunner = userRlsTransactionRunner;
  }

  static DefaultStudioRepository create(
      JdbcClient adminJdbcClient,
      AdminTransactionRunner adminTransactionRunner,
      JdbcClient userJdbcClient,
      UserRlsTransactionRunner userRlsTransactionRunner) {
    return createWithDependencies(
        StudioAdminQueries.create(adminJdbcClient),
        adminTransactionRunner,
        StudioUserQueries.create(userJdbcClient),
        userRlsTransactionRunner);
  }

  private static DefaultStudioRepository createWithDependencies(
      StudioAdminQueries adminQueries,
      AdminTransactionRunner adminTransactionRunner,
      StudioUserQueries userQueries,
      UserRlsTransactionRunner userRlsTransactionRunner) {
    return new DefaultStudioRepository(
        adminQueries, adminTransactionRunner, userQueries, userRlsTransactionRunner);
  }

  @Override
  public CreateStudioOutcome createStudio(CreateStudioCommand command) {
    return StudioDatabaseSupport.executeTranslatingAliasConflict(
        () -> adminTransactionRunner.execute(() -> createStudioInTransaction(command)));
  }

  @Override
  public StudioPageResult listStudios(
      UserId viewerUserId, boolean mineOnly, int pageSize, @Nullable String pageToken) {
    var validatedPageSize = StudioDatabaseSupport.requireValidPageSize(pageSize);
    return StudioDatabaseSupport.routePageToken(
        pageToken, cursor -> executeListStudios(viewerUserId, mineOnly, validatedPageSize, cursor));
  }

  @Override
  public Optional<StudioRecord> findStudioByPublicId(UserId viewerUserId, PublicStudioId publicId) {
    return userRlsTransactionRunner.executeAsUser(
        viewerUserId, () -> userQueries.findStudioByPublicId(viewerUserId, publicId));
  }

  @Override
  public Optional<StudioRecord> findStudioByAlias(UserId viewerUserId, StudioAlias alias) {
    return userRlsTransactionRunner.executeAsUser(
        viewerUserId, () -> userQueries.findStudioByAlias(viewerUserId, alias));
  }

  private CreateStudioOutcome createStudioInTransaction(CreateStudioCommand command) {
    var actorLocked = adminQueries.lockActorUser(command.actorUserId());
    return StudioDatabaseSupport.routeActorLocked(
        actorLocked, () -> evaluatePolicyAndCreate(command));
  }

  private CreateStudioOutcome evaluatePolicyAndCreate(CreateStudioCommand command) {
    var eligibility = adminQueries.findActorEligibility(command.actorUserId());
    return StudioDatabaseSupport.routeInviteOrStandardPolicy(
        command,
        eligibility,
        tokenHash -> lockAndRedeemInvite(command, tokenHash),
        () -> createAsInstanceAdmin(command),
        () -> checkQuotaAndCreateForRegularUser(command));
  }

  private CreateStudioOutcome lockAndRedeemInvite(
      CreateStudioCommand command, String tokenHashBase64Url) {
    var lockedInvite = adminQueries.lockStudioInviteByTokenHash(tokenHashBase64Url);
    return StudioDatabaseSupport.routeLockedInvite(
        lockedInvite, invite -> verifyInviteAndInsert(command, invite));
  }

  private CreateStudioOutcome verifyInviteAndInsert(
      CreateStudioCommand command, StudioDatabaseSupport.LockedInvite lockedInvite) {
    var state =
        adminQueries.findInviteRedemptionState(lockedInvite.inviteId(), command.actorUserId());
    return StudioDatabaseSupport.routeInviteEligibility(
        lockedInvite.expireTime(),
        state,
        command.now(),
        () -> insertStudioAndRedemption(command, lockedInvite));
  }

  private CreateStudioOutcome createAsInstanceAdmin(CreateStudioCommand command) {
    return StudioDatabaseSupport.routeOptionalOwnerEmail(
        command.ownerEmail(),
        ownerEmail -> resolveOwnerEmailAndInsert(command, ownerEmail),
        () -> insertStudioAndBuildOutcome(command, command.actorUserId()));
  }

  private CreateStudioOutcome resolveOwnerEmailAndInsert(
      CreateStudioCommand command, String ownerEmail) {
    var resolvedOwner = adminQueries.findVerifiedUserIdByEmail(ownerEmail);
    return StudioDatabaseSupport.routeResolvedOwner(
        resolvedOwner, ownerUserId -> insertStudioAndBuildOutcome(command, ownerUserId));
  }

  private CreateStudioOutcome checkQuotaAndCreateForRegularUser(CreateStudioCommand command) {
    var ownedCount = adminQueries.countOwnedStudios(command.actorUserId());
    return StudioDatabaseSupport.routeQuotaCheck(
        ownedCount,
        command.maxOwnedStudiosPerUser(),
        () -> insertStudioAndBuildOutcome(command, command.actorUserId()));
  }

  private CreateStudioOutcome insertStudioAndBuildOutcome(
      CreateStudioCommand command, UserId ownerUserId) {
    insertStudioRows(command, ownerUserId);
    return StudioDatabaseSupport.createdOutcome(command, ownerUserId, Optional.empty());
  }

  private CreateStudioOutcome insertStudioAndRedemption(
      CreateStudioCommand command, StudioDatabaseSupport.LockedInvite lockedInvite) {
    insertStudioRows(command, command.actorUserId());
    adminQueries.insertStudioInviteRedemption(
        lockedInvite.inviteId(),
        command.studioId(),
        command.actorUserId(),
        StudioInviteDatabaseSupport.clampNotBefore(lockedInvite.createTime(), command.now()));
    return StudioDatabaseSupport.createdOutcome(
        command, command.actorUserId(), Optional.of(lockedInvite.inviteId()));
  }

  private void insertStudioRows(CreateStudioCommand command, UserId ownerUserId) {
    adminQueries.insertReservedStudioAlias(command.alias());
    adminQueries.insertStudio(command);
    StudioDatabaseSupport.runIfPresent(
        command.description(),
        description ->
            adminQueries.insertStudioDescription(command.studioId(), description, command.now()));
    adminQueries.insertStudioAdmin(command.studioId(), ownerUserId, command.now());
  }

  private StudioPageResult executeListStudios(
      UserId viewerUserId, boolean mineOnly, int pageSize, Optional<StudioPageCursor> cursor) {
    var fetchedRows =
        userRlsTransactionRunner.executeAsUser(
            viewerUserId,
            () ->
                userQueries.listStudios(
                    viewerUserId, mineOnly, cursor, StudioDatabaseSupport.fetchLimit(pageSize)));
    return StudioPageCursor.buildPage(fetchedRows, pageSize);
  }
}
