package org.larpconnect.tayt.database.studio;

import static java.util.Objects.requireNonNull;

import com.google.common.collect.ImmutableList;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioId;
import org.larpconnect.tayt.common.id.UserId;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Thin JDBC I/O operations executing schema-qualified {@code tayt_user.studios} listing and lookup
 * queries over the primary {@code tayt_user} {@link JdbcClient} under active Row-Level Security.
 */
final class StudioUserQueries {
  private static final String STUDIO_SELECT_COLUMNS =
      """
      SELECT
          s.id,
          s.public_id,
          s.alias,
          s.display_name,
          d.description,
          (sa.studio_id IS NOT NULL) AS viewer_is_studio_admin,
          s.created_at,
          GREATEST(s.updated_at, COALESCE(d.updated_at, s.updated_at)) AS update_time
      """;
  private static final String STUDIO_BASE_FROM =
      """
      FROM tayt_user.studios s
      LEFT JOIN tayt_user.studio_descriptions d ON d.studio_id = s.id
      """;
  private static final String STUDIO_LEFT_JOIN_ADMINS =
      """
      LEFT JOIN tayt_user.studio_admins sa
          ON sa.studio_id = s.id AND sa.user_id = :viewerUserId
      """;
  private static final String STUDIO_INNER_JOIN_ADMINS =
      """
      JOIN tayt_user.studio_admins sa
          ON sa.studio_id = s.id AND sa.user_id = :viewerUserId
      """;
  private static final String STUDIO_PAGE_ORDER_LIMIT =
      """
      ORDER BY s.created_at ASC, s.public_id ASC
      LIMIT :limit
      """;
  static final String LIST_ALL_STUDIOS_FIRST_PAGE_SQL =
      STUDIO_SELECT_COLUMNS + STUDIO_BASE_FROM + STUDIO_LEFT_JOIN_ADMINS + STUDIO_PAGE_ORDER_LIMIT;
  static final String LIST_ALL_STUDIOS_AFTER_CURSOR_SQL =
      STUDIO_SELECT_COLUMNS
          + STUDIO_BASE_FROM
          + STUDIO_LEFT_JOIN_ADMINS
          + """
          WHERE (s.created_at, s.public_id) > (:cursorCreatedAt, :cursorPublicId)
          """
          + STUDIO_PAGE_ORDER_LIMIT;
  static final String LIST_MY_STUDIOS_FIRST_PAGE_SQL =
      STUDIO_SELECT_COLUMNS + STUDIO_BASE_FROM + STUDIO_INNER_JOIN_ADMINS + STUDIO_PAGE_ORDER_LIMIT;
  static final String LIST_MY_STUDIOS_AFTER_CURSOR_SQL =
      STUDIO_SELECT_COLUMNS
          + STUDIO_BASE_FROM
          + STUDIO_INNER_JOIN_ADMINS
          + """
          WHERE (s.created_at, s.public_id) > (:cursorCreatedAt, :cursorPublicId)
          """
          + STUDIO_PAGE_ORDER_LIMIT;
  static final String FIND_STUDIO_BY_PUBLIC_ID_SQL =
      STUDIO_SELECT_COLUMNS
          + STUDIO_BASE_FROM
          + STUDIO_LEFT_JOIN_ADMINS
          + """
          WHERE s.public_id = :publicId
          """;
  static final String FIND_STUDIO_BY_ALIAS_SQL =
      STUDIO_SELECT_COLUMNS
          + STUDIO_BASE_FROM
          + STUDIO_LEFT_JOIN_ADMINS
          + """
          WHERE s.alias = :alias
          """;

  private final JdbcClient userJdbcClient;

  private StudioUserQueries(JdbcClient userJdbcClient) {
    this.userJdbcClient = userJdbcClient;
  }

  static StudioUserQueries create(JdbcClient userJdbcClient) {
    return new StudioUserQueries(userJdbcClient);
  }

  ImmutableList<StudioRecord> listStudios(
      UserId viewerUserId, boolean mineOnly, Optional<StudioPageCursor> cursor, int limit) {
    if (cursor.isEmpty()) {
      return mineOnly
          ? listMyStudiosFirstPage(viewerUserId, limit)
          : listAllStudiosFirstPage(viewerUserId, limit);
    }
    var pageCursor = cursor.orElseThrow();
    return mineOnly
        ? listMyStudiosAfterCursor(viewerUserId, pageCursor, limit)
        : listAllStudiosAfterCursor(viewerUserId, pageCursor, limit);
  }

  Optional<StudioRecord> findStudioByPublicId(UserId viewerUserId, PublicStudioId publicId) {
    return userJdbcClient
        .sql(FIND_STUDIO_BY_PUBLIC_ID_SQL)
        .param("viewerUserId", viewerUserId.value())
        .param("publicId", publicId.value())
        .query(StudioUserQueries::mapStudioRow)
        .optional();
  }

  Optional<StudioRecord> findStudioByAlias(UserId viewerUserId, StudioAlias alias) {
    return userJdbcClient
        .sql(FIND_STUDIO_BY_ALIAS_SQL)
        .param("viewerUserId", viewerUserId.value())
        .param("alias", alias.value())
        .query(StudioUserQueries::mapStudioRow)
        .optional();
  }

  private ImmutableList<StudioRecord> listAllStudiosFirstPage(UserId viewerUserId, int limit) {
    return ImmutableList.copyOf(
        userJdbcClient
            .sql(LIST_ALL_STUDIOS_FIRST_PAGE_SQL)
            .param("viewerUserId", viewerUserId.value())
            .param("limit", limit)
            .query(StudioUserQueries::mapStudioRow)
            .list());
  }

  private ImmutableList<StudioRecord> listAllStudiosAfterCursor(
      UserId viewerUserId, StudioPageCursor cursor, int limit) {
    return ImmutableList.copyOf(
        userJdbcClient
            .sql(LIST_ALL_STUDIOS_AFTER_CURSOR_SQL)
            .param("viewerUserId", viewerUserId.value())
            .param(
                "cursorCreatedAt", StudioDatabaseSupport.toUtcOffsetDateTime(cursor.createTime()))
            .param("cursorPublicId", cursor.publicId().value())
            .param("limit", limit)
            .query(StudioUserQueries::mapStudioRow)
            .list());
  }

  private ImmutableList<StudioRecord> listMyStudiosFirstPage(UserId viewerUserId, int limit) {
    return ImmutableList.copyOf(
        userJdbcClient
            .sql(LIST_MY_STUDIOS_FIRST_PAGE_SQL)
            .param("viewerUserId", viewerUserId.value())
            .param("limit", limit)
            .query(StudioUserQueries::mapStudioRow)
            .list());
  }

  private ImmutableList<StudioRecord> listMyStudiosAfterCursor(
      UserId viewerUserId, StudioPageCursor cursor, int limit) {
    return ImmutableList.copyOf(
        userJdbcClient
            .sql(LIST_MY_STUDIOS_AFTER_CURSOR_SQL)
            .param("viewerUserId", viewerUserId.value())
            .param(
                "cursorCreatedAt", StudioDatabaseSupport.toUtcOffsetDateTime(cursor.createTime()))
            .param("cursorPublicId", cursor.publicId().value())
            .param("limit", limit)
            .query(StudioUserQueries::mapStudioRow)
            .list());
  }

  private static StudioRecord mapStudioRow(ResultSet rs, int rowNum) throws SQLException {
    var id = requireNonNull(rs.getObject("id", UUID.class), "studios.id must not be null");
    var publicId =
        requireNonNull(rs.getObject("public_id", UUID.class), "studios.public_id must not be null");
    var alias = requireNonNull(rs.getString("alias"), "studios.alias must not be null");
    var displayName =
        requireNonNull(rs.getString("display_name"), "studios.display_name must not be null");
    var description = Optional.ofNullable(rs.getString("description"));
    var viewerIsStudioAdmin = rs.getBoolean("viewer_is_studio_admin");
    var createTime =
        requireNonNull(
                rs.getObject("created_at", OffsetDateTime.class),
                "studios.created_at must not be null")
            .toInstant();
    var updateTime =
        requireNonNull(
                rs.getObject("update_time", OffsetDateTime.class),
                "studio update_time must not be null")
            .toInstant();
    return new StudioRecord(
        new StudioId(id),
        new PublicStudioId(publicId),
        StudioAlias.parse(alias),
        displayName,
        description,
        viewerIsStudioAdmin,
        createTime,
        updateTime);
  }
}
