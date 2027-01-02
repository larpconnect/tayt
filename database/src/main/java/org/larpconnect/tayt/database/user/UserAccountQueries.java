package org.larpconnect.tayt.database.user;

import static java.util.Objects.requireNonNull;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;
import java.util.UUID;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.UserId;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Thin JDBC I/O operations executing explicitly schema-qualified {@code tayt_user.*} reads under
 * active PostgreSQL Row-Level Security.
 */
final class UserAccountQueries {
  static final String FIND_ACCOUNT_BY_ID_SQL =
      """
      SELECT
          u.id,
          u.public_id,
          p.display_name,
          e.email,
          (c.completed_at IS NOT NULL) AS onboarding_completed,
          (ia.user_id IS NOT NULL) AS instance_admin,
          (
              SELECT COUNT(*)
              FROM tayt_user.studio_admins sa
              WHERE sa.user_id = u.id
          ) AS owned_studio_count,
          (
              SELECT COUNT(*)
              FROM tayt_admin.studio_request_open_aliases oa
              JOIN tayt_admin.studio_requests sr ON sr.id = oa.request_id
              WHERE sr.requested_by_user_id = u.id
          ) AS open_request_count
      FROM tayt_user.users u
      JOIN tayt_user.user_profiles p ON p.user_id = u.id
      JOIN tayt_user.user_primary_emails pe ON pe.user_id = u.id
      JOIN tayt_user.user_emails e ON e.id = pe.user_email_id AND e.user_id = u.id
      JOIN tayt_user.user_email_verifications v ON v.user_email_id = e.id
      LEFT JOIN tayt_admin.user_onboarding_completions c ON c.user_id = u.id
      LEFT JOIN tayt_admin.instance_admins ia ON ia.user_id = u.id
      WHERE u.id = :userId
      """;

  private final JdbcClient userJdbcClient;

  private UserAccountQueries(JdbcClient userJdbcClient) {
    this.userJdbcClient = userJdbcClient;
  }

  static UserAccountQueries create(JdbcClient userJdbcClient) {
    return new UserAccountQueries(userJdbcClient);
  }

  Optional<UserAccountSnapshot> findAccountById(UserId userId) {
    return userJdbcClient
        .sql(FIND_ACCOUNT_BY_ID_SQL)
        .param("userId", userId.value())
        .query(UserAccountQueries::mapAccountSnapshotRow)
        .optional();
  }

  private static UserAccountSnapshot mapAccountSnapshotRow(ResultSet rs, int rowNum)
      throws SQLException {
    var id = requireNonNull(rs.getObject("id", UUID.class), "users.id must not be null");
    var publicId =
        requireNonNull(rs.getObject("public_id", UUID.class), "users.public_id must not be null");
    var displayName =
        requireNonNull(rs.getString("display_name"), "user_profiles.display_name must not be null");
    var email = requireNonNull(rs.getString("email"), "user_emails.email must not be null");
    var onboardingCompleted = rs.getBoolean("onboarding_completed");
    var instanceAdmin = rs.getBoolean("instance_admin");
    var ownedStudioCount = rs.getInt("owned_studio_count");
    var openRequestCount = rs.getInt("open_request_count");
    return new UserAccountSnapshot(
        new UserId(id),
        new PublicUserId(publicId),
        displayName,
        email,
        onboardingCompleted,
        instanceAdmin,
        ownedStudioCount,
        openRequestCount);
  }
}
