package org.larpconnect.tayt.database.health;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github.benmanes.caffeine.cache.Ticker;
import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

final class CachingDatabaseProbeTest {
  @Test
  void parseCacheTtl_blankValidAndNegative_handledProperly() {
    assertThat(DatabaseProbe.parseCacheTtl(" ")).isEqualTo(DatabaseProbe.DEFAULT_CACHE_TTL);
    assertThat(DatabaseProbe.parseCacheTtl("PT2S")).isEqualTo(Duration.ofSeconds(2));
    assertThat(DatabaseProbe.parseCacheTtl("PT0S")).isEqualTo(Duration.ZERO);
    assertThatThrownBy(() -> DatabaseProbe.parseCacheTtl("PT-1S"))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> DatabaseProbe.createCaching(() -> true, Duration.ofSeconds(-1)))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void isAvailable_withinAndPastTtl_cachesSuccessAndFailureUntilExpired() {
    var ticker = new MutableTicker();
    var calls = new AtomicInteger();
    var nextResult = new AtomicBoolean(true);
    var probe =
        CachingDatabaseProbe.create(
            () -> {
              calls.incrementAndGet();
              return nextResult.get();
            },
            Duration.ofSeconds(1),
            ticker);

    assertThat(probe.isAvailable()).isTrue();
    nextResult.set(false);
    ticker.advance(Duration.ofMillis(999));
    assertThat(probe.isAvailable()).isTrue();
    assertThat(calls.get()).isEqualTo(1);

    ticker.advance(Duration.ofMillis(1));
    assertThat(probe.isAvailable()).isFalse();
    assertThat(calls.get()).isEqualTo(2);

    nextResult.set(true);
    ticker.advance(Duration.ofMillis(500));
    assertThat(probe.isAvailable()).isFalse();
    assertThat(calls.get()).isEqualTo(2);

    ticker.advance(Duration.ofMillis(500));
    assertThat(probe.isAvailable()).isTrue();
    assertThat(calls.get()).isEqualTo(3);
  }

  @Test
  void isAvailable_zeroTtl_returnsDelegateDirectlyWithoutCaching() {
    var calls = new AtomicInteger();
    DatabaseProbe delegate = () -> calls.incrementAndGet() == 1;
    var probe = DatabaseProbe.createCaching(delegate, Duration.ZERO);

    assertThat(probe).isSameAs(delegate);
    assertThat(probe.isAvailable()).isTrue();
    assertThat(probe.isAvailable()).isFalse();
    assertThat(calls.get()).isEqualTo(2);
  }

  @Test
  void isAvailable_concurrentCallers_coalesceIntoSingleFlightProbe() throws Exception {
    var entered = new CountDownLatch(1);
    var followersAttached = new CountDownLatch(2);
    var release = new CountDownLatch(1);
    var calls = new AtomicInteger();
    var probe =
        CachingDatabaseProbe.create(
            () -> {
              calls.incrementAndGet();
              entered.countDown();
              awaitLatch(release);
              return true;
            },
            Duration.ofSeconds(1),
            new MutableTicker(),
            followersAttached::countDown);

    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      final var leader = executor.submit(probe::isAvailable);
      assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
      final var follower1 = executor.submit(probe::isAvailable);
      final var follower2 = executor.submit(probe::isAvailable);
      assertThat(followersAttached.await(5, TimeUnit.SECONDS)).isTrue();
      release.countDown();

      assertThat(leader.get(5, TimeUnit.SECONDS)).isTrue();
      assertThat(follower1.get(5, TimeUnit.SECONDS)).isTrue();
      assertThat(follower2.get(5, TimeUnit.SECONDS)).isTrue();
      assertThat(calls.get()).isEqualTo(1);
    }
  }

  @Test
  void isAvailable_interruptedFollower_restoresInterruptFlagAndDoesNotPoisonCache()
      throws Exception {
    var entered = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var calls = new AtomicInteger();
    var probe =
        CachingDatabaseProbe.create(
            () -> {
              calls.incrementAndGet();
              entered.countDown();
              awaitLatch(release);
              return true;
            },
            Duration.ofSeconds(1),
            new MutableTicker());

    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      final var leader = executor.submit(probe::isAvailable);
      assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();

      var followerInterruptedAfter = new AtomicBoolean(false);
      final var interruptedFollower =
          executor.submit(() -> {
            Thread.currentThread().interrupt();
            var available = probe.isAvailable();
            followerInterruptedAfter.set(Thread.currentThread().isInterrupted());
            return available;
          });

      assertThat(interruptedFollower.get(5, TimeUnit.SECONDS)).isFalse();
      assertThat(followerInterruptedAfter).isTrue();

      release.countDown();
      assertThat(leader.get(5, TimeUnit.SECONDS)).isTrue();
      assertThat(probe.isAvailable()).isTrue();
      assertThat(calls.get()).isEqualTo(1);
    }
  }

  @Test
  void isAvailable_unexpectedRuntimeException_propagatesToAllWaitersWithoutCachingFalse()
      throws Exception {
    var entered = new CountDownLatch(1);
    var followerAttached = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    var calls = new AtomicInteger();
    var shouldFail = new AtomicBoolean(true);
    var probe =
        CachingDatabaseProbe.create(
            () -> {
              calls.incrementAndGet();
              if (shouldFail.get()) {
                entered.countDown();
                awaitLatch(release);
                throw new IllegalStateException("unexpected probe failure");
              }
              return true;
            },
            Duration.ofSeconds(1),
            new MutableTicker(),
            followerAttached::countDown);

    try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
      final var leader = executor.submit(probe::isAvailable);
      assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
      final var follower = executor.submit(probe::isAvailable);
      assertThat(followerAttached.await(5, TimeUnit.SECONDS)).isTrue();
      release.countDown();

      assertThatThrownBy(() -> leader.get(5, TimeUnit.SECONDS))
          .isInstanceOf(ExecutionException.class)
          .hasCauseInstanceOf(IllegalStateException.class)
          .hasMessageContaining("unexpected probe failure");
      assertThatThrownBy(() -> follower.get(5, TimeUnit.SECONDS))
          .isInstanceOf(ExecutionException.class)
          .hasCauseInstanceOf(IllegalStateException.class)
          .hasMessageContaining("unexpected probe failure");
    }

    shouldFail.set(false);
    assertThat(probe.isAvailable()).isTrue();
    assertThat(calls.get()).isEqualTo(2);
  }

  @Test
  void unwrapExecutionFailure_runtimeErrorAndCheckedCauses_unwrapsOrWrapsAppropriately() {
    var runtime = new IllegalArgumentException("bad probe arg");
    assertThat(CachingDatabaseProbe.unwrapExecutionFailure(new ExecutionException(runtime)))
        .isSameAs(runtime);

    var error = new AssertionError("fatal probe error");
    assertThatThrownBy(
            () -> CachingDatabaseProbe.unwrapExecutionFailure(new ExecutionException(error)))
        .isSameAs(error);

    var checked = new IOException("io problem");
    assertThat(CachingDatabaseProbe.unwrapExecutionFailure(new ExecutionException(checked)))
        .isInstanceOf(IllegalStateException.class)
        .hasCause(checked);
  }

  private static void awaitLatch(CountDownLatch latch) {
    try {
      assertThat(latch.await(5, TimeUnit.SECONDS)).isTrue();
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
    }
  }

  private static final class MutableTicker implements Ticker {
    private final AtomicLong nanos = new AtomicLong();

    void advance(Duration duration) {
      nanos.addAndGet(duration.toNanos());
    }

    @Override
    public long read() {
      return nanos.get();
    }
  }
}
