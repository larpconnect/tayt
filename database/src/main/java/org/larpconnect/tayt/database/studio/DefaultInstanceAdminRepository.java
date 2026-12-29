package org.larpconnect.tayt.database.studio;

import com.google.common.collect.ImmutableSet;
import java.time.Instant;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.tx.AdminTransactionRunner;
import org.larpconnect.tayt.database.tx.UserRlsTransactionRunner;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Default {@link InstanceAdminRepository} orchestrating {@code @AdminDatabase} reconciliation
 * writes and {@code @Primary} {@code tayt_user} RLS reads.
 */
final class DefaultInstanceAdminRepository implements InstanceAdminRepository {
  private final InstanceAdminQueries adminQueries;
  private final AdminTransactionRunner adminTransactionRunner;
  private final InstanceAdminReadQueries userQueries;
  private final UserRlsTransactionRunner userRlsTransactionRunner;

  private DefaultInstanceAdminRepository(
      InstanceAdminQueries adminQueries,
      AdminTransactionRunner adminTransactionRunner,
      InstanceAdminReadQueries userQueries,
      UserRlsTransactionRunner userRlsTransactionRunner) {
    this.adminQueries = adminQueries;
    this.adminTransactionRunner = adminTransactionRunner;
    this.userQueries = userQueries;
    this.userRlsTransactionRunner = userRlsTransactionRunner;
  }

  static DefaultInstanceAdminRepository create(
      JdbcClient adminJdbcClient,
      AdminTransactionRunner adminTransactionRunner,
      JdbcClient userJdbcClient,
      UserRlsTransactionRunner userRlsTransactionRunner) {
    return createWithDependencies(
        InstanceAdminQueries.create(adminJdbcClient),
        adminTransactionRunner,
        InstanceAdminReadQueries.create(userJdbcClient),
        userRlsTransactionRunner);
  }

  private static DefaultInstanceAdminRepository createWithDependencies(
      InstanceAdminQueries adminQueries,
      AdminTransactionRunner adminTransactionRunner,
      InstanceAdminReadQueries userQueries,
      UserRlsTransactionRunner userRlsTransactionRunner) {
    return new DefaultInstanceAdminRepository(
        adminQueries, adminTransactionRunner, userQueries, userRlsTransactionRunner);
  }

  @Override
  public int reconcileBootstrapEmails(ImmutableSet<String> bootstrapEmails, Instant grantedAt) {
    var normalizedEmails = StudioDatabaseSupport.normalizeEmails(bootstrapEmails);
    return StudioDatabaseSupport.routeNonEmptyEmails(
        normalizedEmails,
        nonEmpty ->
            adminTransactionRunner.execute(
                () -> adminQueries.reconcileBootstrapEmails(nonEmpty, grantedAt)));
  }

  @Override
  public boolean grantInstanceAdminIfVerifiedEmailMatches(
      UserId userId, String email, Instant grantedAt) {
    var normalizedEmail = StudioDatabaseSupport.normalizeEmail("email", email);
    return adminTransactionRunner.execute(() ->
        adminQueries.insertInstanceAdminIfVerifiedEmailMatches(userId, normalizedEmail, grantedAt));
  }

  @Override
  public boolean isInstanceAdmin(UserId userId) {
    return userRlsTransactionRunner.executeAsUser(
        userId, () -> userQueries.existsInstanceAdmin(userId));
  }
}
