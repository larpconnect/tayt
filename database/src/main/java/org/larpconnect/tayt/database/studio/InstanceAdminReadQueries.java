package org.larpconnect.tayt.database.studio;

import org.larpconnect.tayt.common.id.UserId;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Thin JDBC I/O operation reading own-row {@code tayt_admin.instance_admins} status over the
 * primary {@code tayt_user} {@link JdbcClient} under active PostgreSQL Row-Level Security.
 */
final class InstanceAdminReadQueries {
  static final String EXISTS_INSTANCE_ADMIN_SQL =
      """
      SELECT 1
      FROM tayt_admin.instance_admins
      WHERE user_id = :userId
      LIMIT 1
      """;

  private final JdbcClient userJdbcClient;

  private InstanceAdminReadQueries(JdbcClient userJdbcClient) {
    this.userJdbcClient = userJdbcClient;
  }

  static InstanceAdminReadQueries create(JdbcClient userJdbcClient) {
    return new InstanceAdminReadQueries(userJdbcClient);
  }

  boolean existsInstanceAdmin(UserId userId) {
    return userJdbcClient
        .sql(EXISTS_INSTANCE_ADMIN_SQL)
        .param("userId", userId.value())
        .query(Integer.class)
        .optional()
        .isPresent();
  }
}
