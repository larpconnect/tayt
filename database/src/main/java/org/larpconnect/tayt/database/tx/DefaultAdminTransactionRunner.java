package org.larpconnect.tayt.database.tx;

import static java.util.Objects.requireNonNull;

import java.util.function.Supplier;
import org.springframework.transaction.support.TransactionOperations;

/** Default {@link AdminTransactionRunner} delegating to {@link TransactionOperations}. */
final class DefaultAdminTransactionRunner implements AdminTransactionRunner {
  private final TransactionOperations transactionOperations;

  private DefaultAdminTransactionRunner(TransactionOperations transactionOperations) {
    this.transactionOperations = transactionOperations;
  }

  static DefaultAdminTransactionRunner create(TransactionOperations transactionOperations) {
    return new DefaultAdminTransactionRunner(transactionOperations);
  }

  @Override
  public <T> T execute(Supplier<T> action) {
    var result = transactionOperations.execute(status -> action.get());
    return requireNonNull(result, "Admin transaction callback returned null");
  }

  @Override
  public void executeWithoutResult(Runnable action) {
    transactionOperations.executeWithoutResult(status -> action.run());
  }
}
