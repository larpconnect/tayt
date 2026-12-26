package org.larpconnect.tayt.database.user;

import java.util.Optional;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.tx.UserRlsTransactionRunner;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Default {@link UserAccountRepository} executing explicitly schema-qualified {@code tayt_user.*}
 * queries inside {@link UserRlsTransactionRunner#executeAsUser}.
 */
final class DefaultUserAccountRepository implements UserAccountRepository {
  private final UserAccountQueries queries;
  private final UserRlsTransactionRunner userRlsTransactionRunner;

  private DefaultUserAccountRepository(
      UserAccountQueries queries, UserRlsTransactionRunner userRlsTransactionRunner) {
    this.queries = queries;
    this.userRlsTransactionRunner = userRlsTransactionRunner;
  }

  static DefaultUserAccountRepository create(
      JdbcClient userJdbcClient, UserRlsTransactionRunner userRlsTransactionRunner) {
    return createWithQueries(UserAccountQueries.create(userJdbcClient), userRlsTransactionRunner);
  }

  private static DefaultUserAccountRepository createWithQueries(
      UserAccountQueries queries, UserRlsTransactionRunner userRlsTransactionRunner) {
    return new DefaultUserAccountRepository(queries, userRlsTransactionRunner);
  }

  @Override
  public Optional<UserAccountSnapshot> findAccountById(UserId userId) {
    return userRlsTransactionRunner.executeAsUser(userId, () -> queries.findAccountById(userId));
  }
}
