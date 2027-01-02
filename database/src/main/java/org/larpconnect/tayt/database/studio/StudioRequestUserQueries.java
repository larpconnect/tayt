package org.larpconnect.tayt.database.studio;

import com.google.common.collect.ImmutableList;
import java.util.Optional;
import org.larpconnect.tayt.common.id.UserId;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Thin JDBC I/O operations executing requester-owned ({@code mine=true}) Studio request reads
 * exclusively over the {@code @Primary} {@code tayt_user} {@link JdbcClient} under forced Row-Level
 * Security.
 *
 * <p>Queries join only the eight {@code tayt_user}-readable {@code tayt_admin.studio_request*}
 * tables and {@code tayt_user.studios} ({@code public_id}, {@code alias}), never referencing {@code
 * reserved_studio_aliases}, {@code studio_request_approval_actors}, {@code
 * studio_request_rejection_actors}, or {@code studio_request_private_rejection_reasons}.
 */
final class StudioRequestUserQueries {
  static final String REQUESTER_SELECT_PROJECTION =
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
          cn.cancelled_at
      FROM tayt_admin.studio_requests sr
      LEFT JOIN tayt_admin.studio_request_descriptions d ON d.request_id = sr.id
      LEFT JOIN tayt_admin.studio_request_notes n ON n.request_id = sr.id
      LEFT JOIN tayt_admin.studio_request_open_aliases oa ON oa.request_id = sr.id
      LEFT JOIN tayt_admin.studio_request_approvals ap ON ap.request_id = sr.id
      LEFT JOIN tayt_user.studios s ON s.id = ap.studio_id
      LEFT JOIN tayt_admin.studio_request_rejections rj ON rj.request_id = sr.id
      LEFT JOIN tayt_admin.studio_request_shared_rejection_reasons srr
          ON srr.request_id = rj.request_id
      LEFT JOIN tayt_admin.studio_request_cancellations cn ON cn.request_id = sr.id
      """;
  private static final String PAGE_ORDER_LIMIT =
      """
      ORDER BY sr.created_at DESC, sr.id DESC
      LIMIT :limit
      """;

  private final JdbcClient userJdbcClient;

  private StudioRequestUserQueries(JdbcClient userJdbcClient) {
    this.userJdbcClient = userJdbcClient;
  }

  static StudioRequestUserQueries create(JdbcClient userJdbcClient) {
    return new StudioRequestUserQueries(userJdbcClient);
  }

  ImmutableList<StudioRequestRecord> listOwnRequests(
      UserId viewerUserId,
      Optional<StudioRequestStatus> statusFilter,
      Optional<StudioRequestPageCursor> cursor,
      int limit) {
    var sql =
        REQUESTER_SELECT_PROJECTION
            + "WHERE sr.requested_by_user_id = :viewerUserId\n"
            + StudioRequestDatabaseSupport.statusWhereClause(statusFilter, true)
            + StudioRequestDatabaseSupport.cursorWhereClause(cursor.isPresent(), true)
            + PAGE_ORDER_LIMIT;
    if (cursor.isEmpty()) {
      return ImmutableList.copyOf(
          userJdbcClient
              .sql(sql)
              .param("viewerUserId", viewerUserId.value())
              .param("limit", limit)
              .query(StudioRequestRowMappers::mapRequesterRow)
              .list());
    }
    var pageCursor = cursor.orElseThrow();
    return ImmutableList.copyOf(
        userJdbcClient
            .sql(sql)
            .param("viewerUserId", viewerUserId.value())
            .param(
                "cursorCreatedAt",
                StudioDatabaseSupport.toUtcOffsetDateTime(pageCursor.createTime()))
            .param("cursorRequestId", pageCursor.requestId().value())
            .param("limit", limit)
            .query(StudioRequestRowMappers::mapRequesterRow)
            .list());
  }
}
