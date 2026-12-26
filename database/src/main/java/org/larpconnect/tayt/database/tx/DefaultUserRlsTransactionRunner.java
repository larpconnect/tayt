package org.larpconnect.tayt.database.tx;

import static java.util.Objects.requireNonNull;

import java.util.function.Supplier;
import org.larpconnect.tayt.common.id.UserId;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Default {@link UserRlsTransactionRunner} setting transaction-local {@code tayt.current_user_id}
 * via PostgreSQL {@code set_config(..., true)} as the first statement inside each userland
 * transaction.
 */
final class DefaultUserRlsTransactionRunner implements UserRlsTransactionRunner {
  static final String SET_LOCAL_USER_ID_SQL = "SELECT set_config('tayt.current_user_id', ?, true)";

  private final TransactionOperations transactionOperations;
  private final JdbcClient userJdbcClient;

  private DefaultUserRlsTransactionRunner(
      TransactionOperations transactionOperations, JdbcClient userJdbcClient) {
    this.transactionOperations = transactionOperations;
    this.userJdbcClient = userJdbcClient;
  }

  static DefaultUserRlsTransactionRunner create(
      TransactionOperations transactionOperations, JdbcClient userJdbcClient) {
    return new DefaultUserRlsTransactionRunner(transactionOperations, userJdbcClient);
  }

  @Override
  public <T> T executeAsUser(UserId userId, Supplier<T> action) {
    return runInTransaction(() -> runAsUser(userId, action));
  }

  @Override
  public void executeAsUserWithoutResult(UserId userId, Runnable action) {
    runWithoutResultInTransaction(() -> runAsUserWithoutResult(userId, action));
  }

  private <T> T runAsUser(UserId userId, Supplier<T> action) {
    bindCurrentUser(userId);
    return action.get();
  }

  private void runAsUserWithoutResult(UserId userId, Runnable action) {
    bindCurrentUser(userId);
    action.run();
  }

  private <T> T runInTransaction(Supplier<T> callback) {
    var result = transactionOperations.execute(status -> callback.get());
    return requireNonNull(result, "User RLS transaction callback returned null");
  }

  private void runWithoutResultInTransaction(Runnable callback) {
    transactionOperations.executeWithoutResult(status -> callback.run());
  }

  private void bindCurrentUser(UserId userId) {
    userJdbcClient
        .sql(SET_LOCAL_USER_ID_SQL)
        .param(userId.value().toString())
        .query(String.class)
        .single();
  }
}
