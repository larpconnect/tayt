package org.larpconnect.tayt.server.profile;

import static java.util.Objects.requireNonNull;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import com.google.common.collect.ImmutableList;
import java.time.Duration;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.api.profile.GetPronounPresetResult;
import org.larpconnect.tayt.api.profile.ListPronounPresetsResult;
import org.larpconnect.tayt.api.profile.PronounPresetPageRequest;
import org.larpconnect.tayt.api.profile.PronounPresetService;
import org.larpconnect.tayt.common.id.EntityId;
import org.larpconnect.tayt.database.user.PronounPresetRecord;
import org.larpconnect.tayt.database.user.PronounPresetRepository;
import org.springframework.resilience.annotation.ConcurrencyLimit;

/**
 * Default {@link PronounPresetService} serving concurrency-bounded, authenticated reads of curated
 * {@code tayt_admin.pronoun_presets} rows backed by a bounded Caffeine cache ({@code maximumSize =
 * 1}, {@code expireAfterWrite = 15m}) with zero {@code AdminAuthRepository} dependency.
 */
public final class DefaultPronounPresetService implements PronounPresetService {
  static final Duration PRESET_CACHE_TTL = Duration.ofMinutes(15);

  private static final String CACHE_KEY = "all";
  private static final long MAX_PRESET_CACHE_ENTRIES = 1L;

  private final PronounPresetRepository pronounPresetRepository;
  private final Cache<String, ImmutableList<PronounPresetRecord>> presetCache;

  private DefaultPronounPresetService(
      PronounPresetRepository pronounPresetRepository,
      Cache<String, ImmutableList<PronounPresetRecord>> presetCache) {
    this.pronounPresetRepository = pronounPresetRepository;
    this.presetCache = presetCache;
  }

  /**
   * Creates a new {@link DefaultPronounPresetService} backed by a bounded Caffeine cache using
   * Caffeine's monotonic system {@link Ticker}.
   *
   * @param pronounPresetRepository {@code tayt_user} read-only pronoun preset repository
   * @return configured {@link PronounPresetService}
   */
  public static PronounPresetService create(PronounPresetRepository pronounPresetRepository) {
    return create(pronounPresetRepository, Ticker.systemTicker());
  }

  static DefaultPronounPresetService create(
      PronounPresetRepository pronounPresetRepository, Ticker ticker) {
    var cache = buildPresetCache(ticker);
    return createWithCache(pronounPresetRepository, cache);
  }

  private static DefaultPronounPresetService createWithCache(
      PronounPresetRepository pronounPresetRepository,
      Cache<String, ImmutableList<PronounPresetRecord>> presetCache) {
    return new DefaultPronounPresetService(pronounPresetRepository, presetCache);
  }

  private static Cache<String, ImmutableList<PronounPresetRecord>> buildPresetCache(Ticker ticker) {
    return Caffeine.newBuilder()
        .maximumSize(MAX_PRESET_CACHE_ENTRIES)
        .expireAfterWrite(PRESET_CACHE_TTL)
        .ticker(ticker)
        .build();
  }

  @Override
  @ConcurrencyLimit(
      limitString = "${tayt.profile.presets.max-concurrency:3}",
      policy = ConcurrencyLimit.ThrottlePolicy.REJECT)
  public ListPronounPresetsResult listPronounPresets(
      TaytAuthenticatedPrincipal principal, PronounPresetPageRequest pageRequest) {
    return ProfileFlowSupport.paginatePronounPresets(loadCachedPresets(), pageRequest);
  }

  @Override
  @ConcurrencyLimit(
      limitString = "${tayt.profile.presets.max-concurrency:3}",
      policy = ConcurrencyLimit.ThrottlePolicy.REJECT)
  public GetPronounPresetResult fetchPronounPreset(
      TaytAuthenticatedPrincipal principal, EntityId pronounPresetId) {
    return ProfileFlowSupport.findPronounPreset(loadCachedPresets(), pronounPresetId);
  }

  private ImmutableList<PronounPresetRecord> loadCachedPresets() {
    return requireNonNull(presetCache.get(CACHE_KEY, this::fetchAllPresets));
  }

  private ImmutableList<PronounPresetRecord> fetchAllPresets(String ignoredKey) {
    return pronounPresetRepository.listAll();
  }
}
