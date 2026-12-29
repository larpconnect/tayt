package org.larpconnect.tayt.database.studio;

import com.google.common.collect.ImmutableSet;
import java.time.Instant;
import org.larpconnect.tayt.common.id.UserId;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Thin JDBC I/O operations executing schema-qualified {@code tayt_admin.instance_admins} additive
 * reconciliation writes over the {@code tayt_admin} {@link JdbcClient}.
 */
final class InstanceAdminQueries {
  static final String RECONCILE_BOOTSTRAP_EMAILS_SQL =
      """
      INSERT INTO tayt_admin.instance_admins (user_id, granted_at)
      SELECT e.user_id, :grantedAt
      FROM tayt_user.user_emails e
      JOIN tayt_user.user_email_verifications v ON v.user_email_id = e.id
      WHERE e.email IN (:emails)
      ON CONFLICT (user_id) DO NOTHING
      """;
  static final String INSERT_INSTANCE_ADMIN_IF_VERIFIED_EMAIL_MATCHES_SQL =
      """
      INSERT INTO tayt_admin.instance_admins (user_id, granted_at)
      SELECT e.user_id, :grantedAt
      FROM tayt_user.user_emails e
      JOIN tayt_user.user_email_verifications v ON v.user_email_id = e.id
      WHERE e.user_id = :userId
        AND e.email = :email
      ON CONFLICT (user_id) DO NOTHING
      """;

  private final JdbcClient adminJdbcClient;

  private InstanceAdminQueries(JdbcClient adminJdbcClient) {
    this.adminJdbcClient = adminJdbcClient;
  }

  static InstanceAdminQueries create(JdbcClient adminJdbcClient) {
    return new InstanceAdminQueries(adminJdbcClient);
  }

  int reconcileBootstrapEmails(ImmutableSet<String> normalizedEmails, Instant grantedAt) {
    return adminJdbcClient
        .sql(RECONCILE_BOOTSTRAP_EMAILS_SQL)
        .param("emails", normalizedEmails)
        .param("grantedAt", StudioDatabaseSupport.toUtcOffsetDateTime(grantedAt))
        .update();
  }

  boolean insertInstanceAdminIfVerifiedEmailMatches(
      UserId userId, String normalizedEmail, Instant grantedAt) {
    var inserted =
        adminJdbcClient
            .sql(INSERT_INSTANCE_ADMIN_IF_VERIFIED_EMAIL_MATCHES_SQL)
            .param("userId", userId.value())
            .param("email", normalizedEmail)
            .param("grantedAt", StudioDatabaseSupport.toUtcOffsetDateTime(grantedAt))
            .update();
    return inserted > 0;
  }
}
