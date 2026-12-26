package org.larpconnect.tayt.database.health;

import com.github.benmanes.caffeine.cache.AsyncCache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Single-flight, short-TTL caching {@link DatabaseProbe} decorator backed by a bounded Caffeine
 * {@link AsyncCache} with a monotonic {@link Ticker}. Concurrent callers share one in-flight probe
 * without holding cache bucket locks across JDBC I/O or pinning virtual threads.
 */
final class CachingDatabaseProbe implements DatabaseProbe {
  private static final String CACHE_KEY = "probe";

  private final Logger logger;
  private final DatabaseProbe delegate;
  private final AsyncCache<String, Boolean> cache;
  private final Runnable onFollowerAwait;

  private CachingDatabaseProbe(
      Logger logger,
      DatabaseProbe delegate,
      AsyncCache<String, Boolean> cache,
      Runnable onFollowerAwait) {
    this.logger = logger;
    this.delegate = delegate;
    this.cache = cache;
    this.onFollowerAwait = onFollowerAwait;
  }

  static DatabaseProbe create(DatabaseProbe delegate, Duration cacheTtl) {
    return create(delegate, cacheTtl, Ticker.systemTicker());
  }

  static DatabaseProbe create(DatabaseProbe delegate, Duration cacheTtl, Ticker ticker) {
    return create(delegate, cacheTtl, ticker, () -> {});
  }

  static DatabaseProbe create(
      DatabaseProbe delegate, Duration cacheTtl, Ticker ticker, Runnable onFollowerAwait) {
    if (cacheTtl.isNegative()) {
      throw new IllegalArgumentException("cacheTtl must not be negative: " + cacheTtl);
    }
    if (cacheTtl.isZero()) {
      return delegate;
    }
    return createWithCache(
        LoggerFactory.getLogger(CachingDatabaseProbe.class),
        delegate,
        buildCache(cacheTtl, ticker),
        onFollowerAwait);
  }

  private static CachingDatabaseProbe createWithCache(
      Logger logger,
      DatabaseProbe delegate,
      AsyncCache<String, Boolean> cache,
      Runnable onFollowerAwait) {
    return new CachingDatabaseProbe(logger, delegate, cache, onFollowerAwait);
  }

  private static AsyncCache<String, Boolean> buildCache(Duration cacheTtl, Ticker ticker) {
    return Caffeine.newBuilder()
        .maximumSize(1)
        .expireAfterWrite(cacheTtl)
        .ticker(ticker)
        .buildAsync();
  }

  @Override
  public boolean isAvailable() {
    var leaderClaimed = newLeaderFlag();
    var future =
        cache.get(CACHE_KEY, (ignoredKey, ignoredExecutor) -> claimLeadership(leaderClaimed));
    return dispatchProbe(
        leaderClaimed.get(), () -> executeAsLeader(future), () -> awaitFuture(future));
  }

  private static AtomicBoolean newLeaderFlag() {
    return new AtomicBoolean();
  }

  private static CompletableFuture<Boolean> claimLeadership(AtomicBoolean leaderClaimed) {
    leaderClaimed.set(true);
    return newProbeFuture();
  }

  private static CompletableFuture<Boolean> newProbeFuture() {
    return new CompletableFuture<>();
  }

  private boolean dispatchProbe(
      boolean isLeader, BooleanSupplier onLeader, BooleanSupplier onFollower) {
    return isLeader ? onLeader.getAsBoolean() : onFollower.getAsBoolean();
  }

  private boolean executeAsLeader(CompletableFuture<Boolean> candidate) {
    try {
      var available = delegate.isAvailable();
      candidate.complete(available);
      return available;
    } catch (RuntimeException | Error failure) {
      candidate.completeExceptionally(failure);
      cache.asMap().remove(CACHE_KEY, candidate);
      throw failure;
    }
  }

  private boolean awaitFuture(CompletableFuture<Boolean> future) {
    onFollowerAwait.run();
    try {
      return Boolean.TRUE.equals(future.get());
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      logger.debug("Interrupted while waiting for in-flight database health probe", ex);
      return false;
    } catch (ExecutionException ex) {
      throw unwrapExecutionFailure(ex);
    }
  }

  static RuntimeException unwrapExecutionFailure(ExecutionException ex) {
    var cause = ex.getCause();
    if (cause instanceof RuntimeException runtimeException) {
      return runtimeException;
    }
    if (cause instanceof Error error) {
      throw error;
    }
    return new IllegalStateException("Unexpected failure in database health probe", cause);
  }
}
