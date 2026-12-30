package org.larpconnect.tayt.database.studio;

import static java.util.Objects.requireNonNull;

import com.google.common.collect.ImmutableList;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioInviteId;
import org.larpconnect.tayt.common.id.UserId;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Thin JDBC I/O operations executing schema-qualified {@code @AdminDatabase} ({@code tayt_admin})
 * Studio invite persistence, newest-first cursor pagination, idempotent revocation, and non-PII
 * preflight inspection.
 */
final class StudioInviteAdminQueries {
  static final String EXISTS_INSTANCE_ADMIN_SQL =
      """
      SELECT 1
      FROM tayt_admin.instance_admins
      WHERE user_id = :actorUserId
      LIMIT 1
      """;
  static final String INSERT_STUDIO_INVITE_SQL =
      """
      INSERT INTO tayt_admin.studio_invites (
          id,
          token_sha256,
          created_by_user_id,
          created_at,
          expires_at
      ) VALUES (
          :id,
          :tokenSha256,
          :createdByUserId,
          :createdAt,
          :expiresAt
      )
      """;
  static final String INSERT_EMAIL_RESTRICTION_SQL =
      """
      INSERT INTO tayt_admin.studio_invite_email_restrictions (invite_id, email)
      VALUES (:inviteId, :email)
      """;
  static final String INSERT_LABEL_SQL =
      """
      INSERT INTO tayt_admin.studio_invite_labels (invite_id, label)
      VALUES (:inviteId, :label)
      """;
  private static final String INVITE_SELECT_PROJECTION =
      """
      SELECT
          i.id,
          i.created_at,
          i.expires_at,
          er.email AS restricted_email,
          l.label,
          red.redeemed_at,
          rev.revoked_at,
          s.public_id AS redeemed_studio_public_id,
          s.alias AS redeemed_studio_alias
      FROM tayt_admin.studio_invites i
      LEFT JOIN tayt_admin.studio_invite_email_restrictions er ON er.invite_id = i.id
      LEFT JOIN tayt_admin.studio_invite_labels l ON l.invite_id = i.id
      LEFT JOIN tayt_admin.studio_invite_redemptions red ON red.invite_id = i.id
      LEFT JOIN tayt_user.studios s ON s.id = red.studio_id
      LEFT JOIN tayt_admin.studio_invite_revocations rev ON rev.invite_id = i.id
      """;
  static final String LIST_INVITES_FIRST_PAGE_SQL =
      INVITE_SELECT_PROJECTION
          + """
          ORDER BY i.created_at DESC, i.id DESC
          LIMIT :limit
          """;
  static final String LIST_INVITES_AFTER_CURSOR_SQL =
      INVITE_SELECT_PROJECTION
          + """
          WHERE (i.created_at, i.id) < (:cursorCreatedAt, :cursorInviteId)
          ORDER BY i.created_at DESC, i.id DESC
          LIMIT :limit
          """;
  static final String FIND_INVITE_BY_ID_SQL =
      INVITE_SELECT_PROJECTION
          + """
          WHERE i.id = :inviteId
          """;
  static final String LOCK_INVITE_BY_ID_SQL =
      """
      SELECT id, created_at
      FROM tayt_admin.studio_invites
      WHERE id = :inviteId
      FOR NO KEY UPDATE
      """;
  static final String EXISTS_REDEMPTION_SQL =
      """
      SELECT 1
      FROM tayt_admin.studio_invite_redemptions
      WHERE invite_id = :inviteId
      LIMIT 1
      """;
  static final String INSERT_REVOCATION_IDEMPOTENT_SQL =
      """
      INSERT INTO tayt_admin.studio_invite_revocations (
          invite_id,
          revoked_by_user_id,
          revoked_at
      ) VALUES (
          :inviteId,
          :revokedByUserId,
          :revokedAt
      )
      ON CONFLICT (invite_id) DO NOTHING
      """;
  static final String FIND_INVITE_INSPECTION_SQL =
      """
      SELECT
          i.expires_at,
          EXISTS (
              SELECT 1
              FROM tayt_admin.studio_invite_redemptions red
              WHERE red.invite_id = i.id
          ) AS redeemed,
          EXISTS (
              SELECT 1
              FROM tayt_admin.studio_invite_revocations rev
              WHERE rev.invite_id = i.id
          ) AS revoked,
          EXISTS (
              SELECT 1
              FROM tayt_admin.studio_invite_email_restrictions r
              WHERE r.invite_id = i.id
          ) AS email_restricted,
          EXISTS (
              SELECT 1
              FROM tayt_admin.studio_invite_email_restrictions r
              JOIN tayt_user.user_emails e ON e.email = r.email
              JOIN tayt_user.user_email_verifications v ON v.user_email_id = e.id
              WHERE r.invite_id = i.id
                AND e.user_id = :callerUserId
          ) AS verified_email_matches
      FROM tayt_admin.studio_invites i
      WHERE i.token_sha256 = :tokenSha256
      """;

  private final JdbcClient adminJdbcClient;

  private StudioInviteAdminQueries(JdbcClient adminJdbcClient) {
    this.adminJdbcClient = adminJdbcClient;
  }

  static StudioInviteAdminQueries create(JdbcClient adminJdbcClient) {
    return new StudioInviteAdminQueries(adminJdbcClient);
  }

  boolean existsInstanceAdmin(UserId actorUserId) {
    return adminJdbcClient
        .sql(EXISTS_INSTANCE_ADMIN_SQL)
        .param("actorUserId", actorUserId.value())
        .query(Integer.class)
        .optional()
        .isPresent();
  }

  void insertInvite(CreateStudioInviteCommand command) {
    adminJdbcClient
        .sql(INSERT_STUDIO_INVITE_SQL)
        .param("id", command.inviteId().value())
        .param("tokenSha256", command.tokenHashBytes())
        .param("createdByUserId", command.createdByUserId().value())
        .param("createdAt", StudioDatabaseSupport.toUtcOffsetDateTime(command.createTime()))
        .param("expiresAt", StudioDatabaseSupport.toUtcOffsetDateTime(command.expireTime()))
        .update();
  }

  void insertEmailRestriction(StudioInviteId inviteId, String normalizedEmail) {
    adminJdbcClient
        .sql(INSERT_EMAIL_RESTRICTION_SQL)
        .param("inviteId", inviteId.value())
        .param("email", normalizedEmail)
        .update();
  }

  void insertLabel(StudioInviteId inviteId, String label) {
    adminJdbcClient
        .sql(INSERT_LABEL_SQL)
        .param("inviteId", inviteId.value())
        .param("label", label)
        .update();
  }

  ImmutableList<StudioInviteRecord> listInvites(
      Optional<StudioInvitePageCursor> cursor, int limit, Instant now) {
    if (cursor.isEmpty()) {
      return ImmutableList.copyOf(
          adminJdbcClient
              .sql(LIST_INVITES_FIRST_PAGE_SQL)
              .param("limit", limit)
              .query((rs, rowNum) -> mapInviteRow(rs, now))
              .list());
    }
    var pageCursor = cursor.orElseThrow();
    return ImmutableList.copyOf(
        adminJdbcClient
            .sql(LIST_INVITES_AFTER_CURSOR_SQL)
            .param(
                "cursorCreatedAt",
                StudioDatabaseSupport.toUtcOffsetDateTime(pageCursor.createTime()))
            .param("cursorInviteId", pageCursor.inviteId().value())
            .param("limit", limit)
            .query((rs, rowNum) -> mapInviteRow(rs, now))
            .list());
  }

  Optional<Instant> lockInviteById(StudioInviteId inviteId) {
    return adminJdbcClient
        .sql(LOCK_INVITE_BY_ID_SQL)
        .param("inviteId", inviteId.value())
        .query(StudioInviteAdminQueries::mapLockedInviteCreateTime)
        .optional();
  }

  boolean existsRedemption(StudioInviteId inviteId) {
    return adminJdbcClient
        .sql(EXISTS_REDEMPTION_SQL)
        .param("inviteId", inviteId.value())
        .query(Integer.class)
        .optional()
        .isPresent();
  }

  void insertRevocationIdempotent(
      StudioInviteId inviteId, UserId revokedByUserId, Instant revokedAt) {
    adminJdbcClient
        .sql(INSERT_REVOCATION_IDEMPOTENT_SQL)
        .param("inviteId", inviteId.value())
        .param("revokedByUserId", revokedByUserId.value())
        .param("revokedAt", StudioDatabaseSupport.toUtcOffsetDateTime(revokedAt))
        .update();
  }

  Optional<StudioInviteRecord> findInviteById(StudioInviteId inviteId, Instant now) {
    return adminJdbcClient
        .sql(FIND_INVITE_BY_ID_SQL)
        .param("inviteId", inviteId.value())
        .query((rs, rowNum) -> mapInviteRow(rs, now))
        .optional();
  }

  Optional<StudioInviteDatabaseSupport.InviteInspectionRow> findInviteInspection(
      UserId callerUserId, String tokenHashBase64Url) {
    return adminJdbcClient
        .sql(FIND_INVITE_INSPECTION_SQL)
        .param("callerUserId", callerUserId.value())
        .param("tokenSha256", TokenDigests.decodeBase64Url(tokenHashBase64Url))
        .query(StudioInviteAdminQueries::mapInviteInspectionRow)
        .optional();
  }

  private static Instant mapLockedInviteCreateTime(ResultSet rs, int rowNum) throws SQLException {
    requireNonNull(rs.getObject("id", UUID.class), "studio_invites.id must not be null");
    return requireNonNull(
            rs.getObject("created_at", OffsetDateTime.class),
            "studio_invites.created_at must not be null")
        .toInstant();
  }

  private static StudioInviteRecord mapInviteRow(ResultSet rs, Instant now) throws SQLException {
    var id =
        new StudioInviteId(
            requireNonNull(rs.getObject("id", UUID.class), "studio_invites.id must not be null"));
    var createTime =
        requireNonNull(
                rs.getObject("created_at", OffsetDateTime.class),
                "studio_invites.created_at must not be null")
            .toInstant();
    var expireTime =
        requireNonNull(
                rs.getObject("expires_at", OffsetDateTime.class),
                "studio_invites.expires_at must not be null")
            .toInstant();
    var restrictedEmail = Optional.ofNullable(rs.getString("restricted_email"));
    var label = Optional.ofNullable(rs.getString("label"));
    var redeemTime =
        Optional.ofNullable(rs.getObject("redeemed_at", OffsetDateTime.class))
            .map(OffsetDateTime::toInstant);
    var revokeTime =
        Optional.ofNullable(rs.getObject("revoked_at", OffsetDateTime.class))
            .map(OffsetDateTime::toInstant);
    var redeemedStudioPublicId =
        Optional.ofNullable(rs.getObject("redeemed_studio_public_id", UUID.class))
            .map(PublicStudioId::new);
    var redeemedStudioAlias =
        Optional.ofNullable(rs.getString("redeemed_studio_alias")).map(StudioAlias::parse);
    var state =
        StudioInviteDatabaseSupport.computeState(
            redeemTime.isPresent(), revokeTime.isPresent(), expireTime, now);
    return new StudioInviteRecord(
        id,
        state,
        createTime,
        expireTime,
        restrictedEmail,
        label,
        redeemTime,
        revokeTime,
        redeemedStudioPublicId,
        redeemedStudioAlias);
  }

  private static StudioInviteDatabaseSupport.InviteInspectionRow mapInviteInspectionRow(
      ResultSet rs, int rowNum) throws SQLException {
    var expireTime =
        requireNonNull(
                rs.getObject("expires_at", OffsetDateTime.class),
                "studio_invites.expires_at must not be null")
            .toInstant();
    return new StudioInviteDatabaseSupport.InviteInspectionRow(
        expireTime,
        rs.getBoolean("redeemed"),
        rs.getBoolean("revoked"),
        rs.getBoolean("email_restricted"),
        rs.getBoolean("verified_email_matches"));
  }
}
