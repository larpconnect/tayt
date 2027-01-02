package org.larpconnect.tayt.database.studio;

import static com.google.common.base.Preconditions.checkState;
import static java.util.Objects.requireNonNull;

import com.google.common.collect.ImmutableList;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioId;
import org.larpconnect.tayt.common.id.StudioRequestId;
import org.larpconnect.tayt.common.id.UserId;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Thin JDBC I/O operations executing schema-qualified {@code @AdminDatabase} ({@code tayt_admin})
 * Studio approval request submission, moderation queue listing, requester cancellation,
 * unconditional approval, and dual-reason rejection.
 */
final class StudioRequestAdminQueries {
  static final String FIND_ACTOR_QUOTA_COUNTS_SQL =
      """
      SELECT
          (
              SELECT COUNT(*)
              FROM tayt_admin.studio_request_open_aliases oa
              JOIN tayt_admin.studio_requests sr ON sr.id = oa.request_id
              WHERE sr.requested_by_user_id = :actorUserId
          ) AS open_request_count,
          (
              SELECT COUNT(*)
              FROM tayt_user.studio_admins sa
              WHERE sa.user_id = :actorUserId
          ) AS owned_studio_count
      """;
  static final String INSERT_STUDIO_REQUEST_SQL =
      """
      INSERT INTO tayt_admin.studio_requests (
          id,
          requested_by_user_id,
          display_name,
          requested_alias,
          created_at
      ) VALUES (
          :id,
          :requestedByUserId,
          :displayName,
          :requestedAlias,
          :createdAt
      )
      """;
  static final String INSERT_OPEN_ALIAS_SQL =
      """
      INSERT INTO tayt_admin.studio_request_open_aliases (request_id, alias)
      VALUES (:requestId, :alias)
      """;
  static final String INSERT_REQUEST_DESCRIPTION_SQL =
      """
      INSERT INTO tayt_admin.studio_request_descriptions (request_id, description)
      VALUES (:requestId, :description)
      """;
  static final String INSERT_REQUEST_NOTE_SQL =
      """
      INSERT INTO tayt_admin.studio_request_notes (request_id, request_note)
      VALUES (:requestId, :requestNote)
      """;
  static final String LOCK_REQUEST_BY_ID_SQL =
      """
      SELECT id, requested_by_user_id, display_name, requested_alias, created_at
      FROM tayt_admin.studio_requests
      WHERE id = :requestId
      FOR NO KEY UPDATE
      """;
  static final String DELETE_OPEN_ALIAS_SQL =
      """
      DELETE FROM tayt_admin.studio_request_open_aliases
      WHERE request_id = :requestId
      """;
  static final String DELETE_RESERVED_STUDIO_ALIAS_SQL =
      """
      DELETE FROM tayt_admin.reserved_studio_aliases
      WHERE alias = :alias
      """;
  static final String INSERT_CANCELLATION_SQL =
      """
      INSERT INTO tayt_admin.studio_request_cancellations (request_id, cancelled_at)
      VALUES (:requestId, :cancelledAt)
      """;
  static final String COPY_REQUEST_DESCRIPTION_TO_STUDIO_SQL =
      """
      INSERT INTO tayt_user.studio_descriptions (studio_id, description, updated_at)
      SELECT :studioId, d.description, :updatedAt
      FROM tayt_admin.studio_request_descriptions d
      WHERE d.request_id = :requestId
      """;
  static final String INSERT_APPROVAL_SQL =
      """
      INSERT INTO tayt_admin.studio_request_approvals (request_id, studio_id, approved_at)
      VALUES (:requestId, :studioId, :approvedAt)
      """;
  static final String INSERT_APPROVAL_ACTOR_SQL =
      """
      INSERT INTO tayt_admin.studio_request_approval_actors (request_id, approved_by_user_id)
      VALUES (:requestId, :approvedByUserId)
      """;
  static final String INSERT_REJECTION_SQL =
      """
      INSERT INTO tayt_admin.studio_request_rejections (request_id, rejected_at)
      VALUES (:requestId, :rejectedAt)
      """;
  static final String INSERT_REJECTION_ACTOR_SQL =
      """
      INSERT INTO tayt_admin.studio_request_rejection_actors (request_id, rejected_by_user_id)
      VALUES (:requestId, :rejectedByUserId)
      """;
  static final String INSERT_SHARED_REJECTION_REASON_SQL =
      """
      INSERT INTO tayt_admin.studio_request_shared_rejection_reasons (request_id, shared_reason)
      VALUES (:requestId, :sharedReason)
      """;
  static final String INSERT_PRIVATE_REJECTION_REASON_SQL =
      """
      INSERT INTO tayt_admin.studio_request_private_rejection_reasons (request_id, private_reason)
      VALUES (:requestId, :privateReason)
      """;
  static final String ADMIN_REQUEST_SELECT_PROJECTION =
      """
      SELECT
          sr.id,
          sr.display_name,
          sr.requested_alias,
          sr.created_at,
          d.description,
          n.request_note,
          (oa.request_id IS NOT NULL) AS open_alias_present,
          ap.approved_at,
          s.public_id AS approved_studio_public_id,
          s.alias AS approved_studio_alias,
          rj.rejected_at,
          srr.shared_reason,
          cn.cancelled_at,
          ru.public_id AS requester_public_id,
          rp.display_name AS requester_display_name,
          re.email AS requester_email,
          du.public_id AS decided_by_public_id,
          de.email AS decided_by_email,
          prr.private_reason
      FROM tayt_admin.studio_requests sr
      JOIN tayt_user.users ru ON ru.id = sr.requested_by_user_id
      JOIN tayt_user.user_profiles rp ON rp.user_id = ru.id
      JOIN tayt_user.user_primary_emails rpe ON rpe.user_id = ru.id
      JOIN tayt_user.user_emails re ON re.id = rpe.user_email_id AND re.user_id = ru.id
      LEFT JOIN tayt_admin.studio_request_descriptions d ON d.request_id = sr.id
      LEFT JOIN tayt_admin.studio_request_notes n ON n.request_id = sr.id
      LEFT JOIN tayt_admin.studio_request_open_aliases oa ON oa.request_id = sr.id
      LEFT JOIN tayt_admin.studio_request_approvals ap ON ap.request_id = sr.id
      LEFT JOIN tayt_user.studios s ON s.id = ap.studio_id
      LEFT JOIN tayt_admin.studio_request_approval_actors apa ON apa.request_id = ap.request_id
      LEFT JOIN tayt_admin.studio_request_rejections rj ON rj.request_id = sr.id
      LEFT JOIN tayt_admin.studio_request_rejection_actors rja ON rja.request_id = rj.request_id
      LEFT JOIN tayt_admin.studio_request_shared_rejection_reasons srr
          ON srr.request_id = rj.request_id
      LEFT JOIN tayt_admin.studio_request_private_rejection_reasons prr
          ON prr.request_id = rj.request_id
      LEFT JOIN tayt_admin.studio_request_cancellations cn ON cn.request_id = sr.id
      LEFT JOIN tayt_user.users du
          ON du.id = COALESCE(apa.approved_by_user_id, rja.rejected_by_user_id)
      LEFT JOIN tayt_user.user_primary_emails dpe ON dpe.user_id = du.id
      LEFT JOIN tayt_user.user_emails de ON de.id = dpe.user_email_id AND de.user_id = du.id
      """;
  private static final String PAGE_ORDER_LIMIT =
      """
      ORDER BY sr.created_at DESC, sr.id DESC
      LIMIT :limit
      """;
  static final String FIND_REQUESTER_REQUEST_BY_ID_SQL =
      StudioRequestUserQueries.REQUESTER_SELECT_PROJECTION
          + """
          WHERE sr.id = :requestId
          """;
  static final String FIND_ADMIN_REQUEST_BY_ID_SQL =
      ADMIN_REQUEST_SELECT_PROJECTION
          + """
          WHERE sr.id = :requestId
          """;

  private final JdbcClient adminJdbcClient;
  private final StudioAdminQueries studioAdminQueries;
  private final StudioInviteAdminQueries inviteAdminQueries;

  private StudioRequestAdminQueries(
      JdbcClient adminJdbcClient,
      StudioAdminQueries studioAdminQueries,
      StudioInviteAdminQueries inviteAdminQueries) {
    this.adminJdbcClient = adminJdbcClient;
    this.studioAdminQueries = studioAdminQueries;
    this.inviteAdminQueries = inviteAdminQueries;
  }

  static StudioRequestAdminQueries create(JdbcClient adminJdbcClient) {
    return createWithCollaborators(
        adminJdbcClient,
        StudioAdminQueries.create(adminJdbcClient),
        StudioInviteAdminQueries.create(adminJdbcClient));
  }

  private static StudioRequestAdminQueries createWithCollaborators(
      JdbcClient adminJdbcClient,
      StudioAdminQueries studioAdminQueries,
      StudioInviteAdminQueries inviteAdminQueries) {
    return new StudioRequestAdminQueries(adminJdbcClient, studioAdminQueries, inviteAdminQueries);
  }

  boolean existsInstanceAdmin(UserId actorUserId) {
    return inviteAdminQueries.existsInstanceAdmin(actorUserId);
  }

  boolean lockActorUser(UserId actorUserId) {
    return studioAdminQueries.lockActorUser(actorUserId);
  }

  StudioDatabaseSupport.ActorEligibility findActorEligibility(UserId actorUserId) {
    return studioAdminQueries.findActorEligibility(actorUserId);
  }

  StudioRequestDatabaseSupport.ActorQuotaCounts findActorQuotaCounts(UserId actorUserId) {
    return adminJdbcClient
        .sql(FIND_ACTOR_QUOTA_COUNTS_SQL)
        .param("actorUserId", actorUserId.value())
        .query(StudioRequestAdminQueries::mapActorQuotaCountsRow)
        .single();
  }

  void insertReservedStudioAlias(StudioAlias alias) {
    studioAdminQueries.insertReservedStudioAlias(alias);
  }

  void insertStudioRequest(CreateStudioRequestCommand command) {
    adminJdbcClient
        .sql(INSERT_STUDIO_REQUEST_SQL)
        .param("id", command.requestId().value())
        .param("requestedByUserId", command.actorUserId().value())
        .param("displayName", command.displayName())
        .param("requestedAlias", command.alias().value())
        .param("createdAt", StudioDatabaseSupport.toUtcOffsetDateTime(command.now()))
        .update();
  }

  void insertOpenAlias(StudioRequestId requestId, StudioAlias alias) {
    try {
      adminJdbcClient
          .sql(INSERT_OPEN_ALIAS_SQL)
          .param("requestId", requestId.value())
          .param("alias", alias.value())
          .update();
    } catch (DataIntegrityViolationException ex) {
      if (StudioDatabaseSupport.isAliasDuplicateConflict(ex)) {
        throw AliasConflictException.create(ex);
      }
      throw ex;
    }
  }

  void insertRequestDescription(StudioRequestId requestId, String description) {
    adminJdbcClient
        .sql(INSERT_REQUEST_DESCRIPTION_SQL)
        .param("requestId", requestId.value())
        .param("description", description)
        .update();
  }

  void insertRequestNote(StudioRequestId requestId, String requestNote) {
    adminJdbcClient
        .sql(INSERT_REQUEST_NOTE_SQL)
        .param("requestId", requestId.value())
        .param("requestNote", requestNote)
        .update();
  }

  ImmutableList<AdminStudioRequestRecord> listAdminRequests(
      Optional<StudioRequestStatus> statusFilter,
      Optional<StudioRequestPageCursor> cursor,
      int limit) {
    var sql =
        ADMIN_REQUEST_SELECT_PROJECTION
            + StudioRequestDatabaseSupport.statusWhereClause(statusFilter, false)
            + StudioRequestDatabaseSupport.cursorWhereClause(
                cursor.isPresent(), statusFilter.isPresent())
            + PAGE_ORDER_LIMIT;
    if (cursor.isEmpty()) {
      return ImmutableList.copyOf(
          adminJdbcClient
              .sql(sql)
              .param("limit", limit)
              .query(StudioRequestRowMappers::mapAdminRow)
              .list());
    }
    var pageCursor = cursor.orElseThrow();
    return ImmutableList.copyOf(
        adminJdbcClient
            .sql(sql)
            .param(
                "cursorCreatedAt",
                StudioDatabaseSupport.toUtcOffsetDateTime(pageCursor.createTime()))
            .param("cursorRequestId", pageCursor.requestId().value())
            .param("limit", limit)
            .query(StudioRequestRowMappers::mapAdminRow)
            .list());
  }

  Optional<StudioRequestDatabaseSupport.LockedStudioRequest> lockRequestById(
      StudioRequestId requestId) {
    return adminJdbcClient
        .sql(LOCK_REQUEST_BY_ID_SQL)
        .param("requestId", requestId.value())
        .query(StudioRequestAdminQueries::mapLockedRequestRow)
        .optional();
  }

  boolean deleteOpenAlias(StudioRequestId requestId) {
    return adminJdbcClient.sql(DELETE_OPEN_ALIAS_SQL).param("requestId", requestId.value()).update()
        > 0;
  }

  void deleteReservedStudioAlias(StudioAlias alias) {
    var deleted =
        adminJdbcClient
            .sql(DELETE_RESERVED_STUDIO_ALIAS_SQL)
            .param("alias", alias.value())
            .update();
    checkState(
        deleted > 0, "Expected reserved_studio_aliases row to exist for alias %s", alias.value());
  }

  void insertCancellation(StudioRequestId requestId, Instant cancelledAt) {
    adminJdbcClient
        .sql(INSERT_CANCELLATION_SQL)
        .param("requestId", requestId.value())
        .param("cancelledAt", StudioDatabaseSupport.toUtcOffsetDateTime(cancelledAt))
        .update();
  }

  void insertApprovedStudio(
      ApproveStudioRequestCommand command,
      StudioRequestDatabaseSupport.LockedStudioRequest locked,
      Instant approvedAt) {
    var approvedUtc = StudioDatabaseSupport.toUtcOffsetDateTime(approvedAt);
    adminJdbcClient
        .sql(StudioAdminQueries.INSERT_STUDIO_SQL)
        .param("id", command.studioId().value())
        .param("publicId", command.publicStudioId().value())
        .param("displayName", locked.displayName())
        .param("alias", locked.requestedAlias().value())
        .param("createdAt", approvedUtc)
        .param("updatedAt", approvedUtc)
        .update();
  }

  void copyRequestDescriptionToStudio(
      StudioRequestId requestId, StudioId studioId, Instant updatedAt) {
    adminJdbcClient
        .sql(COPY_REQUEST_DESCRIPTION_TO_STUDIO_SQL)
        .param("studioId", studioId.value())
        .param("updatedAt", StudioDatabaseSupport.toUtcOffsetDateTime(updatedAt))
        .param("requestId", requestId.value())
        .update();
  }

  void insertApprovedStudioAdmin(StudioId studioId, UserId ownerUserId, Instant grantedAt) {
    studioAdminQueries.insertStudioAdmin(studioId, ownerUserId, grantedAt);
  }

  void insertApproval(StudioRequestId requestId, StudioId studioId, Instant approvedAt) {
    adminJdbcClient
        .sql(INSERT_APPROVAL_SQL)
        .param("requestId", requestId.value())
        .param("studioId", studioId.value())
        .param("approvedAt", StudioDatabaseSupport.toUtcOffsetDateTime(approvedAt))
        .update();
  }

  void insertApprovalActor(StudioRequestId requestId, UserId approvedByUserId) {
    adminJdbcClient
        .sql(INSERT_APPROVAL_ACTOR_SQL)
        .param("requestId", requestId.value())
        .param("approvedByUserId", approvedByUserId.value())
        .update();
  }

  void insertRejection(StudioRequestId requestId, Instant rejectedAt) {
    adminJdbcClient
        .sql(INSERT_REJECTION_SQL)
        .param("requestId", requestId.value())
        .param("rejectedAt", StudioDatabaseSupport.toUtcOffsetDateTime(rejectedAt))
        .update();
  }

  void insertRejectionActor(StudioRequestId requestId, UserId rejectedByUserId) {
    adminJdbcClient
        .sql(INSERT_REJECTION_ACTOR_SQL)
        .param("requestId", requestId.value())
        .param("rejectedByUserId", rejectedByUserId.value())
        .update();
  }

  void insertSharedRejectionReason(StudioRequestId requestId, String sharedReason) {
    adminJdbcClient
        .sql(INSERT_SHARED_REJECTION_REASON_SQL)
        .param("requestId", requestId.value())
        .param("sharedReason", sharedReason)
        .update();
  }

  void insertPrivateRejectionReason(StudioRequestId requestId, String privateReason) {
    adminJdbcClient
        .sql(INSERT_PRIVATE_REJECTION_REASON_SQL)
        .param("requestId", requestId.value())
        .param("privateReason", privateReason)
        .update();
  }

  Optional<StudioRequestRecord> findRequesterRequestById(StudioRequestId requestId) {
    return adminJdbcClient
        .sql(FIND_REQUESTER_REQUEST_BY_ID_SQL)
        .param("requestId", requestId.value())
        .query(StudioRequestRowMappers::mapRequesterRow)
        .optional();
  }

  Optional<AdminStudioRequestRecord> findAdminRequestById(StudioRequestId requestId) {
    return adminJdbcClient
        .sql(FIND_ADMIN_REQUEST_BY_ID_SQL)
        .param("requestId", requestId.value())
        .query(StudioRequestRowMappers::mapAdminRow)
        .optional();
  }

  private static StudioRequestDatabaseSupport.ActorQuotaCounts mapActorQuotaCountsRow(
      ResultSet rs, int rowNum) throws SQLException {
    return new StudioRequestDatabaseSupport.ActorQuotaCounts(
        rs.getInt("open_request_count"), rs.getInt("owned_studio_count"));
  }

  private static StudioRequestDatabaseSupport.LockedStudioRequest mapLockedRequestRow(
      ResultSet rs, int rowNum) throws SQLException {
    var id =
        new StudioRequestId(
            requireNonNull(rs.getObject("id", UUID.class), "studio_requests.id must not be null"));
    var requestedByUserId =
        new UserId(
            requireNonNull(
                rs.getObject("requested_by_user_id", UUID.class),
                "studio_requests.requested_by_user_id must not be null"));
    var displayName =
        requireNonNull(
            rs.getString("display_name"), "studio_requests.display_name must not be null");
    var requestedAlias =
        StudioAlias.parse(
            requireNonNull(
                rs.getString("requested_alias"),
                "studio_requests.requested_alias must not be null"));
    var createTime =
        requireNonNull(
                rs.getObject("created_at", OffsetDateTime.class),
                "studio_requests.created_at must not be null")
            .toInstant();
    return new StudioRequestDatabaseSupport.LockedStudioRequest(
        id, requestedByUserId, displayName, requestedAlias, createTime);
  }
}
