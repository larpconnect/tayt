package org.larpconnect.tayt.database.tx;

import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

/**
 * Lightweight in-memory {@link AbstractPlatformTransactionManager} recording begin, commit, and
 * rollback counts for Layer 1 unit tests without JDBC or Testcontainers.
 */
public final class RecordingTransactionManager extends AbstractPlatformTransactionManager {
  private static final long serialVersionUID = 1L;

  private int beginCount;
  private int commitCount;
  private int rollbackCount;
  private boolean active;

  /** Creates a new recording transaction manager. */
  public RecordingTransactionManager() {}

  @Override
  protected Object doGetTransaction() {
    return new Object();
  }

  @Override
  protected void doBegin(Object transaction, TransactionDefinition definition) {
    beginCount++;
    active = true;
  }

  @Override
  protected void doCommit(DefaultTransactionStatus status) {
    commitCount++;
    active = false;
  }

  @Override
  protected void doRollback(DefaultTransactionStatus status) {
    rollbackCount++;
    active = false;
  }

  /** Returns the total number of started transactions. */
  public int beginCount() {
    return beginCount;
  }

  /** Returns the total number of committed transactions. */
  public int commitCount() {
    return commitCount;
  }

  /** Returns the total number of rolled-back transactions. */
  public int rollbackCount() {
    return rollbackCount;
  }

  /** Returns whether a transaction is currently active. */
  public boolean isActive() {
    return active;
  }
}
