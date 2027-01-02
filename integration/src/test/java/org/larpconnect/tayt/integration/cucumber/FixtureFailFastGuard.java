package org.larpconnect.tayt.integration.cucumber;

import com.google.errorprone.annotations.concurrent.GuardedBy;
import java.util.concurrent.locks.ReentrantLock;
import org.jspecify.annotations.Nullable;

final class FixtureFailFastGuard {

  private final String failureSummary;
  private final ReentrantLock lock = new ReentrantLock();

  @GuardedBy("lock")
  private @Nullable Throwable recordedFailure;

  private FixtureFailFastGuard(String failureSummary) {
    this.failureSummary = failureSummary;
  }

  static FixtureFailFastGuard create(String failureSummary) {
    return new FixtureFailFastGuard(failureSummary);
  }

  void throwIfFailed() {
    @Nullable Throwable failure = currentFailure();
    if (failure != null) {
      throw new IllegalStateException(failureSummary, failure);
    }
  }

  boolean isFailed() {
    return currentFailure() != null;
  }

  void recordFailure(Throwable failure) {
    lock.lock();
    try {
      if (recordedFailure == null) {
        recordedFailure = failure;
      }
    } finally {
      lock.unlock();
    }
  }

  void reset() {
    lock.lock();
    try {
      recordedFailure = null;
    } finally {
      lock.unlock();
    }
  }

  private @Nullable Throwable currentFailure() {
    lock.lock();
    try {
      return recordedFailure;
    } finally {
      lock.unlock();
    }
  }
}
