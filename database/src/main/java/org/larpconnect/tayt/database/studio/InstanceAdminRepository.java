package org.larpconnect.tayt.database.studio;

import com.google.common.collect.ImmutableSet;
import java.time.Instant;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.tx.AdminTransactionRunner;
import org.larpconnect.tayt.database.tx.UserRlsTransactionRunner;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Schema-qualified repository reconciling platform {@code tayt_admin.instance_admins} grants on
 * {@code @AdminDatabase} and reading own-row Instance Admin status on {@code @Primary} {@code
 * tayt_user} RLS.
 */
public interface InstanceAdminRepository {
  /**
   * Creates the default {@link InstanceAdminRepository} backed by administration and userland
   * {@link JdbcClient} and transaction runner beans.
   *
   * @param adminJdbcClient {@code tayt_admin} {@link JdbcClient}
   * @param adminTransactionRunner {@code tayt_admin} transaction runner
   * @param userJdbcClient primary {@code tayt_user} {@link JdbcClient}
   * @param userRlsTransactionRunner {@code tayt_user} RLS transaction runner
   * @return configured {@link InstanceAdminRepository}
   */
  static InstanceAdminRepository create(
      JdbcClient adminJdbcClient,
      AdminTransactionRunner adminTransactionRunner,
      JdbcClient userJdbcClient,
      UserRlsTransactionRunner userRlsTransactionRunner) {
    return DefaultInstanceAdminRepository.create(
        adminJdbcClient, adminTransactionRunner, userJdbcClient, userRlsTransactionRunner);
  }

  /**
   * Idempotently grants {@code tayt_admin.instance_admins} inside a single {@code @AdminDatabase}
   * transaction for every verified User whose normalized email matches {@code bootstrapEmails}.
   *
   * <p>Reconciliation executes as a single set-based {@code WHERE e.email IN (:emails)} statement,
   * is strictly additive ({@code ON CONFLICT (user_id) DO NOTHING}), and returns immediately with
   * {@code 0} without opening a database transaction when {@code bootstrapEmails} is empty.
   *
   * @param bootstrapEmails configured bootstrap email addresses (stripped and lowercased)
   * @param grantedAt UTC timestamp applied to newly inserted grants
   * @return number of newly granted Instance Admin rows inserted
   */
  int reconcileBootstrapEmails(ImmutableSet<String> bootstrapEmails, Instant grantedAt);

  /**
   * Idempotently grants {@code tayt_admin.instance_admins} to {@code userId} inside an
   * {@code @AdminDatabase} transaction only when {@code email} matches a verified row in {@code
   * tayt_user.user_emails} joined with {@code tayt_user.user_email_verifications} for {@code
   * userId} ({@code ON CONFLICT (user_id) DO NOTHING}).
   *
   * @param userId internal UUIDv7 identifier of the authenticated User
   * @param email email address that must match a verified {@code tayt_user.user_emails} row owned
   *     by {@code userId}
   * @param grantedAt UTC timestamp applied if a new row is inserted
   * @return {@code true} if a new Instance Admin row was inserted, {@code false} if already present
   *     or if {@code userId} does not own a verified matching email row
   */
  boolean grantInstanceAdminIfVerifiedEmailMatches(UserId userId, String email, Instant grantedAt);

  /**
   * Checks own-row {@code tayt_admin.instance_admins} presence for {@code userId} over the primary
   * {@code tayt_user} pool under transaction-local PostgreSQL Row-Level Security.
   *
   * @param userId internal UUIDv7 identifier of the authenticated User
   * @return {@code true} if {@code userId} holds an Instance Admin grant
   */
  boolean isInstanceAdmin(UserId userId);
}
