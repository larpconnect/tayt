package org.larpconnect.tayt.server.auth;

import com.github.benmanes.caffeine.cache.AsyncCache;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import java.time.Duration;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;

/**
 * Shared Caffeine cache and monotonic {@link Ticker} helpers for OIDC metadata, JWKS decoders, and
 * provider resolution caches.
 */
public final class OidcCacheTickers {
  private static final Executor virtualThreadExecutor = Executors.newVirtualThreadPerTaskExecutor();

  private OidcCacheTickers() {}

  /** Returns Caffeine's monotonic system ticker ({@link System#nanoTime()}) for production use. */
  public static Ticker systemTicker() {
    return Ticker.systemTicker();
  }

  /**
   * Creates a bounded Caffeine {@link AsyncCache} executing shared cache loads on virtual threads
   * outside map bin locks without inheriting an individual caller's trace context.
   */
  public static <K, V> AsyncCache<K, V> createAsyncCache(
      Duration ttl, long maxSize, Ticker ticker) {
    return Caffeine.newBuilder()
        .expireAfterWrite(ttl)
        .maximumSize(maxSize)
        .ticker(ticker)
        .executor(virtualThreadExecutor)
        .buildAsync();
  }

  /** Creates a bounded synchronous Caffeine {@link Cache} for pure in-memory entries. */
  public static <K, V> Cache<K, V> createCache(Duration ttl, long maxSize, Ticker ticker) {
    return Caffeine.newBuilder().expireAfterWrite(ttl).maximumSize(maxSize).ticker(ticker).build();
  }
}
