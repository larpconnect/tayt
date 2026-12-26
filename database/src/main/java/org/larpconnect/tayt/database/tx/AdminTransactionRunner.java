package org.larpconnect.tayt.database.tx;

import java.util.function.Supplier;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Explicit transaction runner bound to the {@code tayt_admin} administration connection pool.
 *
 * <p>Executes administrative and atomic multi-table provisioning units of work inside a single
 * explicit {@link TransactionOperations} boundary without relying on {@code @Transactional} proxy
 * magic.
 */
public interface AdminTransactionRunner {
  /**
   * Creates the default {@link AdminTransactionRunner} backed by {@code transactionOperations}.
   *
   * @param transactionOperations admin-pool {@link TransactionOperations}
   * @return configured {@link AdminTransactionRunner}
   */
  static AdminTransactionRunner create(TransactionOperations transactionOperations) {
    return DefaultAdminTransactionRunner.create(transactionOperations);
  }

  /**
   * Executes {@code action} inside an explicit {@code tayt_admin} transaction and returns its
   * non-null result.
   *
   * @param action unit of work returning a non-null result
   * @param <T> result type
   * @return non-null result produced by {@code action}
   */
  <T> T execute(Supplier<T> action);

  /**
   * Executes {@code action} inside an explicit {@code tayt_admin} transaction without returning a
   * value.
   *
   * @param action unit of work to execute atomically
   */
  void executeWithoutResult(Runnable action);
}
