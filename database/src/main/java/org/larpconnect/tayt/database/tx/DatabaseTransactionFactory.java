package org.larpconnect.tayt.database.tx;

import com.google.errorprone.annotations.Immutable;
import javax.sql.DataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Pure factory creating {@link JdbcTransactionManager} and {@link TransactionTemplate} instances
 * bound to explicit database connection pools.
 */
@Immutable
public final class DatabaseTransactionFactory {
  private DatabaseTransactionFactory() {}

  /**
   * Creates a {@link JdbcTransactionManager} bound strictly to {@code dataSource}.
   *
   * @param dataSource target JDBC {@link DataSource}
   * @return configured {@link JdbcTransactionManager}
   */
  public static JdbcTransactionManager createTransactionManager(DataSource dataSource) {
    return new JdbcTransactionManager(dataSource);
  }

  /**
   * Creates a {@link TransactionTemplate} bound strictly to {@code transactionManager}.
   *
   * @param transactionManager target {@link PlatformTransactionManager}
   * @return configured {@link TransactionTemplate}
   */
  public static TransactionTemplate createTransactionTemplate(
      PlatformTransactionManager transactionManager) {
    return new TransactionTemplate(transactionManager);
  }
}
