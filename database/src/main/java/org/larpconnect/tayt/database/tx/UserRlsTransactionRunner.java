package org.larpconnect.tayt.database.tx;

import java.util.function.Supplier;
import org.larpconnect.tayt.common.id.UserId;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Explicit transaction runner bound to the {@code tayt_user} userland connection pool that scopes
 * PostgreSQL Row-Level Security via transaction-local {@code set_config('tayt.current_user_id', ?,
 * true)}.
 */
public interface UserRlsTransactionRunner {
  /**
   * Creates the default {@link UserRlsTransactionRunner} backed by userland {@link
   * TransactionOperations} and {@link JdbcClient}.
   *
   * @param transactionOperations userland {@link TransactionOperations}
   * @param userJdbcClient userland {@link JdbcClient} sharing the same {@code DataSource}
   * @return configured {@link UserRlsTransactionRunner}
   */
  static UserRlsTransactionRunner create(
      TransactionOperations transactionOperations, JdbcClient userJdbcClient) {
    return DefaultUserRlsTransactionRunner.create(transactionOperations, userJdbcClient);
  }

  /**
   * Executes {@code action} inside an explicit {@code tayt_user} transaction after binding {@code
   * tayt.current_user_id} transaction-locally to {@code userId}.
   *
   * @param userId internal UUIDv7 identifier of the authenticated User
   * @param action userland unit of work returning a non-null result
   * @param <T> result type
   * @return non-null result produced by {@code action}
   */
  <T> T executeAsUser(UserId userId, Supplier<T> action);

  /**
   * Executes {@code action} inside an explicit {@code tayt_user} transaction after binding {@code
   * tayt.current_user_id} transaction-locally to {@code userId}.
   *
   * @param userId internal UUIDv7 identifier of the authenticated User
   * @param action userland unit of work to execute atomically
   */
  void executeAsUserWithoutResult(UserId userId, Runnable action);
}
