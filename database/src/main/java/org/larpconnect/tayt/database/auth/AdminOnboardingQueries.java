package org.larpconnect.tayt.database.auth;

import java.time.Instant;
import org.larpconnect.tayt.common.id.UserId;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Thin JDBC I/O operation persisting {@code tayt_admin.user_onboarding_completions} rows over the
 * {@code tayt_admin} {@link JdbcClient}.
 */
final class AdminOnboardingQueries {
  static final String INSERT_ONBOARDING_COMPLETION_SQL =
      """
      INSERT INTO tayt_admin.user_onboarding_completions (user_id, completed_at)
      VALUES (:userId, :completedAt)
      ON CONFLICT (user_id) DO NOTHING
      """;

  private final JdbcClient adminJdbcClient;

  private AdminOnboardingQueries(JdbcClient adminJdbcClient) {
    this.adminJdbcClient = adminJdbcClient;
  }

  static AdminOnboardingQueries create(JdbcClient adminJdbcClient) {
    return new AdminOnboardingQueries(adminJdbcClient);
  }

  void insertOnboardingCompletionIfAbsent(UserId userId, Instant completedAt) {
    adminJdbcClient
        .sql(INSERT_ONBOARDING_COMPLETION_SQL)
        .param("userId", userId.value())
        .param("completedAt", AuthDatabaseSupport.toUtcOffsetDateTime(completedAt))
        .update();
  }
}
