package org.larpconnect.tayt.database.user;

import static java.util.Objects.requireNonNull;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.UserId;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Thin JDBC I/O operations executing explicitly schema-qualified {@code tayt_user.*} profile reads,
 * {@code 1:0..1} projection mutations, and {@code tayt_admin.user_onboarding_completions} reads
 * over a supplied {@link JdbcClient} ({@code tayt_user} under RLS or {@code tayt_admin}).
 */
final class UserProfileQueries {
  static final String FIND_PROFILE_BY_ID_SQL =
      """
      SELECT
          u.id,
          u.public_id,
          p.display_name,
          pr.pronouns,
          bg.background,
          GREATEST(
              p.updated_at,
              COALESCE(pr.updated_at, p.updated_at),
              COALESCE(bg.updated_at, p.updated_at)
          ) AS update_time
      FROM tayt_user.users u
      JOIN tayt_user.user_profiles p ON p.user_id = u.id
      LEFT JOIN tayt_user.user_profile_pronouns pr ON pr.user_id = u.id
      LEFT JOIN tayt_user.user_profile_backgrounds bg ON bg.user_id = u.id
      WHERE u.id = :userId
      """;
  static final String FIND_ONBOARDING_COMPLETED_AT_SQL =
      """
      SELECT completed_at
      FROM tayt_admin.user_onboarding_completions
      WHERE user_id = :userId
      """;
  static final String UPDATE_PROFILE_DISPLAY_NAME_SQL =
      """
      UPDATE tayt_user.user_profiles
      SET display_name = :displayName, updated_at = :updatedAt
      WHERE user_id = :userId
      """;
  static final String TOUCH_PROFILE_UPDATED_AT_SQL =
      """
      UPDATE tayt_user.user_profiles
      SET updated_at = :updatedAt
      WHERE user_id = :userId
      """;
  static final String UPSERT_PROFILE_PRONOUNS_SQL =
      """
      INSERT INTO tayt_user.user_profile_pronouns (user_id, pronouns, updated_at)
      VALUES (:userId, :pronouns, :updatedAt)
      ON CONFLICT (user_id) DO UPDATE
      SET pronouns = EXCLUDED.pronouns, updated_at = EXCLUDED.updated_at
      """;
  static final String DELETE_PROFILE_PRONOUNS_SQL =
      """
      DELETE FROM tayt_user.user_profile_pronouns
      WHERE user_id = :userId
      """;
  static final String UPSERT_PROFILE_BACKGROUND_SQL =
      """
      INSERT INTO tayt_user.user_profile_backgrounds (user_id, background, updated_at)
      VALUES (:userId, :background, :updatedAt)
      ON CONFLICT (user_id) DO UPDATE
      SET background = EXCLUDED.background, updated_at = EXCLUDED.updated_at
      """;
  static final String DELETE_PROFILE_BACKGROUND_SQL =
      """
      DELETE FROM tayt_user.user_profile_backgrounds
      WHERE user_id = :userId
      """;

  private final JdbcClient jdbcClient;

  private UserProfileQueries(JdbcClient jdbcClient) {
    this.jdbcClient = jdbcClient;
  }

  static UserProfileQueries create(JdbcClient jdbcClient) {
    return new UserProfileQueries(jdbcClient);
  }

  Optional<UserProfileRecord> findProfileById(UserId userId) {
    return jdbcClient
        .sql(FIND_PROFILE_BY_ID_SQL)
        .param("userId", userId.value())
        .query(UserProfileQueries::mapProfileRow)
        .optional();
  }

  Optional<Instant> findOnboardingCompletedAt(UserId userId) {
    return jdbcClient
        .sql(FIND_ONBOARDING_COMPLETED_AT_SQL)
        .param("userId", userId.value())
        .query(UserProfileQueries::mapCompletedAtRow)
        .optional();
  }

  int updateDisplayName(UserId userId, String displayName, Instant updatedAt) {
    return jdbcClient
        .sql(UPDATE_PROFILE_DISPLAY_NAME_SQL)
        .param("userId", userId.value())
        .param("displayName", displayName)
        .param("updatedAt", UserDatabaseSupport.toUtcOffsetDateTime(updatedAt))
        .update();
  }

  int touchProfileUpdatedAt(UserId userId, Instant updatedAt) {
    return jdbcClient
        .sql(TOUCH_PROFILE_UPDATED_AT_SQL)
        .param("userId", userId.value())
        .param("updatedAt", UserDatabaseSupport.toUtcOffsetDateTime(updatedAt))
        .update();
  }

  void upsertPronouns(UserId userId, String pronouns, Instant updatedAt) {
    jdbcClient
        .sql(UPSERT_PROFILE_PRONOUNS_SQL)
        .param("userId", userId.value())
        .param("pronouns", pronouns)
        .param("updatedAt", UserDatabaseSupport.toUtcOffsetDateTime(updatedAt))
        .update();
  }

  void deletePronouns(UserId userId) {
    jdbcClient.sql(DELETE_PROFILE_PRONOUNS_SQL).param("userId", userId.value()).update();
  }

  void upsertBackground(UserId userId, String background, Instant updatedAt) {
    jdbcClient
        .sql(UPSERT_PROFILE_BACKGROUND_SQL)
        .param("userId", userId.value())
        .param("background", background)
        .param("updatedAt", UserDatabaseSupport.toUtcOffsetDateTime(updatedAt))
        .update();
  }

  void deleteBackground(UserId userId) {
    jdbcClient.sql(DELETE_PROFILE_BACKGROUND_SQL).param("userId", userId.value()).update();
  }

  private static Instant mapCompletedAtRow(ResultSet rs, int rowNum) throws SQLException {
    return requireNonNull(
            rs.getObject("completed_at", OffsetDateTime.class),
            "user_onboarding_completions.completed_at must not be null")
        .toInstant();
  }

  private static UserProfileRecord mapProfileRow(ResultSet rs, int rowNum) throws SQLException {
    var id = requireNonNull(rs.getObject("id", UUID.class), "users.id must not be null");
    var publicId =
        requireNonNull(rs.getObject("public_id", UUID.class), "users.public_id must not be null");
    var displayName =
        requireNonNull(rs.getString("display_name"), "user_profiles.display_name must not be null");
    var pronouns = Optional.ofNullable(rs.getString("pronouns"));
    var background = Optional.ofNullable(rs.getString("background"));
    var updateTime =
        requireNonNull(
                rs.getObject("update_time", OffsetDateTime.class),
                "profile update_time must not be null")
            .toInstant();
    return new UserProfileRecord(
        new UserId(id), new PublicUserId(publicId), displayName, pronouns, background, updateTime);
  }
}
