package org.larpconnect.tayt.database.studio;

import java.time.Instant;
import java.util.Optional;
import org.larpconnect.tayt.common.id.StudioRequestId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.tx.AdminTransactionRunner;
import org.larpconnect.tayt.database.tx.UserRlsTransactionRunner;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Default {@link StudioRequestRepository} orchestrating {@code @Primary} {@code tayt_user} RLS
 * own-request listing and {@code @AdminDatabase} Studio request submission, moderation queue
 * listing, requester cancellation, unconditional approval, and dual-reason rejection over {@link
 * StudioRequestUserQueries}, {@link StudioRequestAdminQueries}, and pure helpers in {@link
 * StudioRequestDatabaseSupport}.
 */
final class DefaultStudioRequestRepository implements StudioRequestRepository {
  private final StudioRequestAdminQueries adminQueries;
  private final AdminTransactionRunner adminTransactionRunner;
  private final StudioRequestUserQueries userQueries;
  private final UserRlsTransactionRunner userRlsTransactionRunner;

  private DefaultStudioRequestRepository(
      StudioRequestAdminQueries adminQueries,
      AdminTransactionRunner adminTransactionRunner,
      StudioRequestUserQueries userQueries,
      UserRlsTransactionRunner userRlsTransactionRunner) {
    this.adminQueries = adminQueries;
    this.adminTransactionRunner = adminTransactionRunner;
    this.userQueries = userQueries;
    this.userRlsTransactionRunner = userRlsTransactionRunner;
  }

  static DefaultStudioRequestRepository create(
      JdbcClient adminJdbcClient,
      AdminTransactionRunner adminTransactionRunner,
      JdbcClient userJdbcClient,
      UserRlsTransactionRunner userRlsTransactionRunner) {
    return createWithDependencies(
        StudioRequestAdminQueries.create(adminJdbcClient),
        adminTransactionRunner,
        StudioRequestUserQueries.create(userJdbcClient),
        userRlsTransactionRunner);
  }

  private static DefaultStudioRequestRepository createWithDependencies(
      StudioRequestAdminQueries adminQueries,
      AdminTransactionRunner adminTransactionRunner,
      StudioRequestUserQueries userQueries,
      UserRlsTransactionRunner userRlsTransactionRunner) {
    return new DefaultStudioRequestRepository(
        adminQueries, adminTransactionRunner, userQueries, userRlsTransactionRunner);
  }

  @Override
  public StudioRequestOwnPageResult listOwnRequests(
      UserId viewerUserId,
      Optional<StudioRequestStatus> statusFilter,
      int pageSize,
      Optional<String> pageToken) {
    var validatedPageSize = StudioDatabaseSupport.requireValidPageSize(pageSize);
    return StudioRequestDatabaseSupport.routeOwnPageToken(
        pageToken,
        statusFilter,
        cursor -> executeListOwnRequests(viewerUserId, statusFilter, validatedPageSize, cursor));
  }

  @Override
  public CreateStudioRequestOutcome createRequest(CreateStudioRequestCommand command) {
    return StudioRequestDatabaseSupport.executeTranslatingAliasConflict(
        () -> adminTransactionRunner.execute(() -> createRequestInTransaction(command)));
  }

  @Override
  public StudioRequestAdminPageResult listAdminRequests(
      UserId actorUserId,
      Optional<StudioRequestStatus> statusFilter,
      int pageSize,
      Optional<String> pageToken) {
    var validatedPageSize = StudioDatabaseSupport.requireValidPageSize(pageSize);
    return adminTransactionRunner.execute(() ->
        listAdminRequestsInTransaction(actorUserId, statusFilter, validatedPageSize, pageToken));
  }

  @Override
  public CancelStudioRequestOutcome cancelRequest(
      UserId actorUserId, StudioRequestId requestId, Instant cancelledAt) {
    return adminTransactionRunner.execute(
        () -> cancelRequestInTransaction(actorUserId, requestId, cancelledAt));
  }

  @Override
  public ApproveStudioRequestOutcome approveRequest(ApproveStudioRequestCommand command) {
    return adminTransactionRunner.execute(() -> approveRequestInTransaction(command));
  }

  @Override
  public RejectStudioRequestOutcome rejectRequest(RejectStudioRequestCommand command) {
    return adminTransactionRunner.execute(() -> rejectRequestInTransaction(command));
  }

  private StudioRequestOwnPageResult executeListOwnRequests(
      UserId viewerUserId,
      Optional<StudioRequestStatus> statusFilter,
      int pageSize,
      Optional<StudioRequestPageCursor> cursor) {
    var fetchedRows =
        userRlsTransactionRunner.executeAsUser(
            viewerUserId,
            () ->
                userQueries.listOwnRequests(
                    viewerUserId,
                    statusFilter,
                    cursor,
                    StudioDatabaseSupport.fetchLimit(pageSize)));
    return StudioRequestPageCursor.buildOwnPage(fetchedRows, pageSize, statusFilter);
  }

  private CreateStudioRequestOutcome createRequestInTransaction(
      CreateStudioRequestCommand command) {
    var locked = adminQueries.lockActorUser(command.actorUserId());
    return StudioRequestDatabaseSupport.routeActorLockedForCreate(
        locked, () -> verifyCreateEligibilityAndQuotas(command));
  }

  private CreateStudioRequestOutcome verifyCreateEligibilityAndQuotas(
      CreateStudioRequestCommand command) {
    var eligibility = adminQueries.findActorEligibility(command.actorUserId());
    return StudioRequestDatabaseSupport.routeCreateEligibility(
        command, eligibility, () -> checkCreateQuotasAndInsert(command));
  }

  private CreateStudioRequestOutcome checkCreateQuotasAndInsert(
      CreateStudioRequestCommand command) {
    var quotaCounts = adminQueries.findActorQuotaCounts(command.actorUserId());
    return StudioRequestDatabaseSupport.routeCreateQuotas(
        command, quotaCounts, () -> insertRequestRowsAndBuildOutcome(command));
  }

  private CreateStudioRequestOutcome insertRequestRowsAndBuildOutcome(
      CreateStudioRequestCommand command) {
    adminQueries.insertReservedStudioAlias(command.alias());
    adminQueries.insertStudioRequest(command);
    adminQueries.insertOpenAlias(command.requestId(), command.alias());
    StudioDatabaseSupport.runIfPresent(
        command.description(),
        description -> adminQueries.insertRequestDescription(command.requestId(), description));
    StudioDatabaseSupport.runIfPresent(
        command.requestNote(), note -> adminQueries.insertRequestNote(command.requestId(), note));
    return StudioRequestDatabaseSupport.createdRequestOutcome(command);
  }

  private StudioRequestAdminPageResult listAdminRequestsInTransaction(
      UserId actorUserId,
      Optional<StudioRequestStatus> statusFilter,
      int pageSize,
      Optional<String> pageToken) {
    var isAdmin = adminQueries.existsInstanceAdmin(actorUserId);
    return StudioInviteDatabaseSupport.routeAdminAuthorized(
        isAdmin,
        StudioRequestAdminPageResult.NotInstanceAdmin::new,
        () -> decodeCursorAndListAdminRequests(statusFilter, pageSize, pageToken));
  }

  private StudioRequestAdminPageResult decodeCursorAndListAdminRequests(
      Optional<StudioRequestStatus> statusFilter, int pageSize, Optional<String> pageToken) {
    return StudioRequestDatabaseSupport.routeAdminPageToken(
        pageToken, statusFilter, cursor -> fetchAdminRequestPage(statusFilter, pageSize, cursor));
  }

  private StudioRequestAdminPageResult fetchAdminRequestPage(
      Optional<StudioRequestStatus> statusFilter,
      int pageSize,
      Optional<StudioRequestPageCursor> cursor) {
    var fetchedRows =
        adminQueries.listAdminRequests(
            statusFilter, cursor, StudioDatabaseSupport.fetchLimit(pageSize));
    return StudioRequestPageCursor.buildAdminPage(fetchedRows, pageSize, statusFilter);
  }

  private CancelStudioRequestOutcome cancelRequestInTransaction(
      UserId actorUserId, StudioRequestId requestId, Instant cancelledAt) {
    var locked = adminQueries.lockRequestById(requestId);
    return StudioRequestDatabaseSupport.routeLockedRequest(
        locked,
        CancelStudioRequestOutcome.NotFound::new,
        request -> verifyCancelOwner(actorUserId, request, cancelledAt));
  }

  private CancelStudioRequestOutcome verifyCancelOwner(
      UserId actorUserId,
      StudioRequestDatabaseSupport.LockedStudioRequest locked,
      Instant cancelledAt) {
    return StudioRequestDatabaseSupport.routeCancelOwner(
        locked, actorUserId, () -> verifyPendingAndCancel(locked, cancelledAt));
  }

  private CancelStudioRequestOutcome verifyPendingAndCancel(
      StudioRequestDatabaseSupport.LockedStudioRequest locked, Instant cancelledAt) {
    var deletedOpenAlias = adminQueries.deleteOpenAlias(locked.id());
    return StudioRequestDatabaseSupport.routePendingDeleted(
        deletedOpenAlias,
        locked.createTime(),
        cancelledAt,
        CancelStudioRequestOutcome.AlreadyTerminal::new,
        effectiveCancelledAt -> finishCancellation(locked, effectiveCancelledAt));
  }

  private CancelStudioRequestOutcome finishCancellation(
      StudioRequestDatabaseSupport.LockedStudioRequest locked, Instant effectiveCancelledAt) {
    adminQueries.deleteReservedStudioAlias(locked.requestedAlias());
    adminQueries.insertCancellation(locked.id(), effectiveCancelledAt);
    var reloaded = adminQueries.findRequesterRequestById(locked.id());
    return StudioRequestDatabaseSupport.requireCancelledRequest(locked.id(), reloaded);
  }

  private ApproveStudioRequestOutcome approveRequestInTransaction(
      ApproveStudioRequestCommand command) {
    var isAdmin = adminQueries.existsInstanceAdmin(command.actorUserId());
    return StudioInviteDatabaseSupport.routeAdminAuthorized(
        isAdmin,
        ApproveStudioRequestOutcome.NotInstanceAdmin::new,
        () -> lockAndApproveRequest(command));
  }

  private ApproveStudioRequestOutcome lockAndApproveRequest(ApproveStudioRequestCommand command) {
    var locked = adminQueries.lockRequestById(command.requestId());
    return StudioRequestDatabaseSupport.routeLockedRequest(
        locked,
        ApproveStudioRequestOutcome.NotFound::new,
        request -> verifyPendingAndMaterializeApprovedStudio(command, request));
  }

  private ApproveStudioRequestOutcome verifyPendingAndMaterializeApprovedStudio(
      ApproveStudioRequestCommand command,
      StudioRequestDatabaseSupport.LockedStudioRequest locked) {
    var deletedOpenAlias = adminQueries.deleteOpenAlias(locked.id());
    return StudioRequestDatabaseSupport.routePendingDeleted(
        deletedOpenAlias,
        locked.createTime(),
        command.now(),
        ApproveStudioRequestOutcome.AlreadyTerminal::new,
        effectiveApprovedAt -> finishApproval(command, locked, effectiveApprovedAt));
  }

  private ApproveStudioRequestOutcome finishApproval(
      ApproveStudioRequestCommand command,
      StudioRequestDatabaseSupport.LockedStudioRequest locked,
      Instant effectiveApprovedAt) {
    adminQueries.insertApprovedStudio(command, locked, effectiveApprovedAt);
    adminQueries.copyRequestDescriptionToStudio(
        locked.id(), command.studioId(), effectiveApprovedAt);
    adminQueries.insertApprovedStudioAdmin(
        command.studioId(), locked.requestedByUserId(), effectiveApprovedAt);
    adminQueries.insertApproval(locked.id(), command.studioId(), effectiveApprovedAt);
    adminQueries.insertApprovalActor(locked.id(), command.actorUserId());
    var reloaded = adminQueries.findAdminRequestById(locked.id());
    return StudioRequestDatabaseSupport.requireApprovedRequest(locked.id(), reloaded);
  }

  private RejectStudioRequestOutcome rejectRequestInTransaction(
      RejectStudioRequestCommand command) {
    var isAdmin = adminQueries.existsInstanceAdmin(command.actorUserId());
    return StudioInviteDatabaseSupport.routeAdminAuthorized(
        isAdmin,
        RejectStudioRequestOutcome.NotInstanceAdmin::new,
        () -> lockAndRejectRequest(command));
  }

  private RejectStudioRequestOutcome lockAndRejectRequest(RejectStudioRequestCommand command) {
    var locked = adminQueries.lockRequestById(command.requestId());
    return StudioRequestDatabaseSupport.routeLockedRequest(
        locked,
        RejectStudioRequestOutcome.NotFound::new,
        request -> verifyPendingReleaseAliasAndReject(command, request));
  }

  private RejectStudioRequestOutcome verifyPendingReleaseAliasAndReject(
      RejectStudioRequestCommand command, StudioRequestDatabaseSupport.LockedStudioRequest locked) {
    var deletedOpenAlias = adminQueries.deleteOpenAlias(locked.id());
    return StudioRequestDatabaseSupport.routePendingDeleted(
        deletedOpenAlias,
        locked.createTime(),
        command.now(),
        RejectStudioRequestOutcome.AlreadyTerminal::new,
        effectiveRejectedAt -> finishRejection(command, locked, effectiveRejectedAt));
  }

  private RejectStudioRequestOutcome finishRejection(
      RejectStudioRequestCommand command,
      StudioRequestDatabaseSupport.LockedStudioRequest locked,
      Instant effectiveRejectedAt) {
    adminQueries.deleteReservedStudioAlias(locked.requestedAlias());
    adminQueries.insertRejection(locked.id(), effectiveRejectedAt);
    adminQueries.insertRejectionActor(locked.id(), command.actorUserId());
    StudioDatabaseSupport.runIfPresent(
        command.sharedReason(),
        shared -> adminQueries.insertSharedRejectionReason(locked.id(), shared));
    StudioDatabaseSupport.runIfPresent(
        command.privateReason(),
        privateNote -> adminQueries.insertPrivateRejectionReason(locked.id(), privateNote));
    var reloaded = adminQueries.findAdminRequestById(locked.id());
    return StudioRequestDatabaseSupport.requireRejectedRequest(locked.id(), reloaded);
  }
}
