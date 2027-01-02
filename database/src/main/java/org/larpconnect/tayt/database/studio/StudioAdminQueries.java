package org.larpconnect.tayt.database.studio;

import static java.util.Objects.requireNonNull;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioId;
import org.larpconnect.tayt.common.id.StudioInviteId;
import org.larpconnect.tayt.common.id.UserId;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Thin JDBC I/O operations executing schema-qualified {@code @AdminDatabase} ({@code tayt_admin})
 * row locks, eligibility checks, verified email lookups, cross-table alias reservations, and Studio
 * inserts.
 */
final class StudioAdminQueries {
  static final String LOCK_ACTOR_USER_SQL =
      """
      SELECT id
      FROM tayt_user.users
      WHERE id = :actorUserId
      FOR NO KEY UPDATE
      """;
  static final String FIND_ACTOR_ELIGIBILITY_SQL =
      """
      SELECT
          EXISTS (
              SELECT 1
              FROM tayt_admin.instance_admins
              WHERE user_id = :actorUserId
          ) AS instance_admin,
          EXISTS (
              SELECT 1
              FROM tayt_admin.user_onboarding_completions
              WHERE user_id = :actorUserId
          ) AS onboarding_completed
      """;
  static final String COUNT_OWNED_STUDIOS_SQL =
      """
      SELECT COUNT(*)
      FROM tayt_user.studio_admins
      WHERE user_id = :userId
      """;
  static final String FIND_VERIFIED_USER_BY_EMAIL_SQL =
      """
      SELECT e.user_id
      FROM tayt_user.user_emails e
      JOIN tayt_user.user_email_verifications v ON v.user_email_id = e.id
      WHERE e.email = :email
      """;
  static final String INSERT_RESERVED_STUDIO_ALIAS_SQL =
      """
      INSERT INTO tayt_admin.reserved_studio_aliases (alias)
      VALUES (:alias)
      """;
  static final String INSERT_STUDIO_SQL =
      """
      INSERT INTO tayt_user.studios (
          id,
          public_id,
          display_name,
          alias,
          created_at,
          updated_at
      ) VALUES (
          :id,
          :publicId,
          :displayName,
          :alias,
          :createdAt,
          :updatedAt
      )
      """;
  static final String INSERT_STUDIO_DESCRIPTION_SQL =
      """
      INSERT INTO tayt_user.studio_descriptions (studio_id, description, updated_at)
      VALUES (:studioId, :description, :updatedAt)
      """;
  static final String INSERT_STUDIO_ADMIN_SQL =
      """
      INSERT INTO tayt_user.studio_admins (studio_id, user_id, granted_at)
      VALUES (:studioId, :userId, :grantedAt)
      """;
  static final String LOCK_STUDIO_INVITE_BY_TOKEN_SQL =
      """
      SELECT id, created_at, expires_at
      FROM tayt_admin.studio_invites
      WHERE token_sha256 = :tokenSha256
      FOR NO KEY UPDATE
      """;
  static final String FIND_INVITE_REDEMPTION_STATE_SQL =
      """
      SELECT
          EXISTS (
              SELECT 1
              FROM tayt_admin.studio_invite_redemptions red
              WHERE red.invite_id = :inviteId
          ) AS redeemed,
          EXISTS (
              SELECT 1
              FROM tayt_admin.studio_invite_revocations rev
              WHERE rev.invite_id = :inviteId
          ) AS revoked,
          EXISTS (
              SELECT 1
              FROM tayt_admin.studio_invite_email_restrictions r
              WHERE r.invite_id = :inviteId
          ) AS email_restricted,
          EXISTS (
              SELECT 1
              FROM tayt_admin.studio_invite_email_restrictions r
              JOIN tayt_user.user_emails e ON e.email = r.email
              JOIN tayt_user.user_email_verifications v ON v.user_email_id = e.id
              WHERE r.invite_id = :inviteId
                AND e.user_id = :actorUserId
          ) AS verified_email_matches
      """;
  static final String INSERT_STUDIO_INVITE_REDEMPTION_SQL =
      """
      INSERT INTO tayt_admin.studio_invite_redemptions (
          invite_id,
          studio_id,
          redeemed_by_user_id,
          redeemed_at
      ) VALUES (
          :inviteId,
          :studioId,
          :redeemedByUserId,
          :redeemedAt
      )
      """;

  private final JdbcClient adminJdbcClient;

  private StudioAdminQueries(JdbcClient adminJdbcClient) {
    this.adminJdbcClient = adminJdbcClient;
  }

  static StudioAdminQueries create(JdbcClient adminJdbcClient) {
    return new StudioAdminQueries(adminJdbcClient);
  }

  boolean lockActorUser(UserId actorUserId) {
    return adminJdbcClient
        .sql(LOCK_ACTOR_USER_SQL)
        .param("actorUserId", actorUserId.value())
        .query(StudioAdminQueries::mapLockedUserId)
        .optional()
        .isPresent();
  }

  StudioDatabaseSupport.ActorEligibility findActorEligibility(UserId actorUserId) {
    return adminJdbcClient
        .sql(FIND_ACTOR_ELIGIBILITY_SQL)
        .param("actorUserId", actorUserId.value())
        .query(StudioAdminQueries::mapActorEligibilityRow)
        .single();
  }

  int countOwnedStudios(UserId userId) {
    return adminJdbcClient
        .sql(COUNT_OWNED_STUDIOS_SQL)
        .param("userId", userId.value())
        .query(Long.class)
        .optional()
        .map(Math::toIntExact)
        .orElse(0);
  }

  Optional<UserId> findVerifiedUserIdByEmail(String normalizedEmail) {
    return adminJdbcClient
        .sql(FIND_VERIFIED_USER_BY_EMAIL_SQL)
        .param("email", normalizedEmail)
        .query(StudioAdminQueries::mapVerifiedUserId)
        .optional();
  }

  void insertReservedStudioAlias(StudioAlias alias) {
    try {
      adminJdbcClient.sql(INSERT_RESERVED_STUDIO_ALIAS_SQL).param("alias", alias.value()).update();
    } catch (DataIntegrityViolationException ex) {
      if (StudioDatabaseSupport.isReservedAliasDuplicateConflict(ex)) {
        throw AliasConflictException.create(ex);
      }
      throw ex;
    }
  }

  void insertStudio(CreateStudioCommand command) {
    var nowUtc = StudioDatabaseSupport.toUtcOffsetDateTime(command.now());
    try {
      adminJdbcClient
          .sql(INSERT_STUDIO_SQL)
          .param("id", command.studioId().value())
          .param("publicId", command.publicStudioId().value())
          .param("displayName", command.displayName())
          .param("alias", command.alias().value())
          .param("createdAt", nowUtc)
          .param("updatedAt", nowUtc)
          .update();
    } catch (DataIntegrityViolationException ex) {
      if (StudioDatabaseSupport.isAliasDuplicateConflict(ex)) {
        throw AliasConflictException.create(ex);
      }
      throw ex;
    }
  }

  void insertStudioDescription(StudioId studioId, String description, Instant updatedAt) {
    adminJdbcClient
        .sql(INSERT_STUDIO_DESCRIPTION_SQL)
        .param("studioId", studioId.value())
        .param("description", description)
        .param("updatedAt", StudioDatabaseSupport.toUtcOffsetDateTime(updatedAt))
        .update();
  }

  void insertStudioAdmin(StudioId studioId, UserId ownerUserId, Instant grantedAt) {
    adminJdbcClient
        .sql(INSERT_STUDIO_ADMIN_SQL)
        .param("studioId", studioId.value())
        .param("userId", ownerUserId.value())
        .param("grantedAt", StudioDatabaseSupport.toUtcOffsetDateTime(grantedAt))
        .update();
  }

  Optional<StudioDatabaseSupport.LockedInvite> lockStudioInviteByTokenHash(
      String tokenHashBase64Url) {
    return adminJdbcClient
        .sql(LOCK_STUDIO_INVITE_BY_TOKEN_SQL)
        .param("tokenSha256", TokenDigests.decodeBase64Url(tokenHashBase64Url))
        .query(StudioAdminQueries::mapLockedInviteRow)
        .optional();
  }

  StudioDatabaseSupport.InviteRedemptionState findInviteRedemptionState(
      StudioInviteId inviteId, UserId actorUserId) {
    return adminJdbcClient
        .sql(FIND_INVITE_REDEMPTION_STATE_SQL)
        .param("inviteId", inviteId.value())
        .param("actorUserId", actorUserId.value())
        .query(StudioAdminQueries::mapInviteRedemptionStateRow)
        .single();
  }

  void insertStudioInviteRedemption(
      StudioInviteId inviteId, StudioId studioId, UserId redeemedByUserId, Instant redeemedAt) {
    adminJdbcClient
        .sql(INSERT_STUDIO_INVITE_REDEMPTION_SQL)
        .param("inviteId", inviteId.value())
        .param("studioId", studioId.value())
        .param("redeemedByUserId", redeemedByUserId.value())
        .param("redeemedAt", StudioDatabaseSupport.toUtcOffsetDateTime(redeemedAt))
        .update();
  }

  private static UUID mapLockedUserId(ResultSet rs, int rowNum) throws SQLException {
    return requireNonNull(rs.getObject("id", UUID.class), "users.id must not be null");
  }

  private static StudioDatabaseSupport.ActorEligibility mapActorEligibilityRow(
      ResultSet rs, int rowNum) throws SQLException {
    return new StudioDatabaseSupport.ActorEligibility(
        rs.getBoolean("instance_admin"), rs.getBoolean("onboarding_completed"));
  }

  private static UserId mapVerifiedUserId(ResultSet rs, int rowNum) throws SQLException {
    var userId =
        requireNonNull(rs.getObject("user_id", UUID.class), "user_emails.user_id must not be null");
    return new UserId(userId);
  }

  private static StudioDatabaseSupport.LockedInvite mapLockedInviteRow(ResultSet rs, int rowNum)
      throws SQLException {
    var inviteId =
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
    return new StudioDatabaseSupport.LockedInvite(inviteId, createTime, expireTime);
  }

  private static StudioDatabaseSupport.InviteRedemptionState mapInviteRedemptionStateRow(
      ResultSet rs, int rowNum) throws SQLException {
    return new StudioDatabaseSupport.InviteRedemptionState(
        rs.getBoolean("redeemed"),
        rs.getBoolean("revoked"),
        rs.getBoolean("email_restricted"),
        rs.getBoolean("verified_email_matches"));
  }
}
