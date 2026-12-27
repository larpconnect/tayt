package org.larpconnect.tayt.server.profile;

import static java.util.Objects.requireNonNull;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import com.google.common.collect.ImmutableList;
import java.time.Clock;
import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.api.profile.GetPronounPresetResult;
import org.larpconnect.tayt.api.profile.ListPronounPresetsResult;
import org.larpconnect.tayt.api.profile.PronounPresetPageRequest;
import org.larpconnect.tayt.api.profile.PronounPresetService;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.EntityId;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.user.PronounPresetRecord;
import org.larpconnect.tayt.database.user.PronounPresetRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.resilience.annotation.ConcurrencyLimit;

/**
 * Default {@link PronounPresetService} serving concurrency-bounded, authenticated reads of curated
 * {@code tayt_admin.pronoun_presets} rows backed by a bounded Caffeine cache ({@code maximumSize =
 * 1}, {@code expireAfterWrite = 15m}).
 */
public final class DefaultPronounPresetService implements PronounPresetService {
  static final Duration PRESET_CACHE_TTL = Duration.ofMinutes(15);

  private static final String CACHE_KEY = "all";
  private static final long MAX_PRESET_CACHE_ENTRIES = 1L;
  private static final String AUTH_REQUIRED_DETAIL = "Authentication is required";

  private final Logger logger = LoggerFactory.getLogger(DefaultPronounPresetService.class);
  private final AdminAuthRepository adminAuthRepository;
  private final PronounPresetRepository pronounPresetRepository;
  private final Clock clock;
  private final Cache<String, ImmutableList<PronounPresetRecord>> presetCache;

  private DefaultPronounPresetService(
      AdminAuthRepository adminAuthRepository,
      PronounPresetRepository pronounPresetRepository,
      Clock clock,
      Cache<String, ImmutableList<PronounPresetRecord>> presetCache) {
    this.adminAuthRepository = adminAuthRepository;
    this.pronounPresetRepository = pronounPresetRepository;
    this.clock = clock;
    this.presetCache = presetCache;
  }

  /**
   * Creates a new {@link DefaultPronounPresetService} backed by a bounded Caffeine cache using
   * Caffeine's monotonic system {@link Ticker}.
   *
   * @param adminAuthRepository {@code tayt_admin} session lookup repository
   * @param pronounPresetRepository {@code tayt_user} read-only pronoun preset repository
   * @param clock UTC clock for session expiry evaluation
   * @return configured {@link PronounPresetService}
   */
  public static PronounPresetService create(
      AdminAuthRepository adminAuthRepository,
      PronounPresetRepository pronounPresetRepository,
      Clock clock) {
    return create(adminAuthRepository, pronounPresetRepository, clock, Ticker.systemTicker());
  }

  static DefaultPronounPresetService create(
      AdminAuthRepository adminAuthRepository,
      PronounPresetRepository pronounPresetRepository,
      Clock clock,
      Ticker ticker) {
    var cache = buildPresetCache(ticker);
    return createWithCache(adminAuthRepository, pronounPresetRepository, clock, cache);
  }

  private static DefaultPronounPresetService createWithCache(
      AdminAuthRepository adminAuthRepository,
      PronounPresetRepository pronounPresetRepository,
      Clock clock,
      Cache<String, ImmutableList<PronounPresetRecord>> presetCache) {
    return new DefaultPronounPresetService(
        adminAuthRepository, pronounPresetRepository, clock, presetCache);
  }

  private static Cache<String, ImmutableList<PronounPresetRecord>> buildPresetCache(Ticker ticker) {
    return Caffeine.newBuilder()
        .maximumSize(MAX_PRESET_CACHE_ENTRIES)
        .expireAfterWrite(PRESET_CACHE_TTL)
        .ticker(ticker)
        .build();
  }

  /**
   * Lists curated pronoun presets in deterministic {@code sort_order} using AIP-158 pagination for
   * an authenticated caller.
   *
   * <p>The default concurrency limit ({@code 3}) is intentionally bounded below the 5-connection
   * {@code tayt_admin} HikariCP pool so authenticated preset reads (which verify sessions on {@code
   * tayt_admin}) cannot starve OIDC logins, callbacks, logouts, or readiness probes. Pair this
   * server-side bulkhead with per-client edge rate limiting before alpha/beta release.
   */
  @Override
  @ConcurrencyLimit(
      limitString = "${tayt.profile.presets.max-concurrency:3}",
      policy = ConcurrencyLimit.ThrottlePolicy.REJECT)
  public ListPronounPresetsResult listPronounPresets(
      @Nullable String rawSessionToken, PronounPresetPageRequest pageRequest) {
    return ProfileFlowSupport.routeSessionToken(
        rawSessionToken,
        this::unauthorizedListMissingSession,
        token -> lookupSessionForList(token, pageRequest));
  }

  /**
   * Retrieves a single curated pronoun preset by its RFC 9562 UUIDv7 identifier for an
   * authenticated caller.
   *
   * <p>The default concurrency limit ({@code 3}) is intentionally bounded below the 5-connection
   * {@code tayt_admin} HikariCP pool so authenticated preset reads (which verify sessions on {@code
   * tayt_admin}) cannot starve OIDC logins, callbacks, logouts, or readiness probes. Pair this
   * server-side bulkhead with per-client edge rate limiting before alpha/beta release.
   */
  @Override
  @ConcurrencyLimit(
      limitString = "${tayt.profile.presets.max-concurrency:3}",
      policy = ConcurrencyLimit.ThrottlePolicy.REJECT)
  public GetPronounPresetResult fetchPronounPreset(
      @Nullable String rawSessionToken, EntityId pronounPresetId) {
    return ProfileFlowSupport.routeSessionToken(
        rawSessionToken,
        this::unauthorizedFetchMissingSession,
        token -> lookupSessionForFetch(token, pronounPresetId));
  }

  private ListPronounPresetsResult lookupSessionForList(
      String rawSessionToken, PronounPresetPageRequest pageRequest) {
    var tokenHash = TokenDigests.sha256(rawSessionToken);
    var session = adminAuthRepository.findActiveSession(tokenHash, clock.instant());
    return ProfileFlowSupport.routeOptional(
        session, ignored -> paginatePresets(pageRequest), this::unauthorizedListInvalidSession);
  }

  private GetPronounPresetResult lookupSessionForFetch(
      String rawSessionToken, EntityId pronounPresetId) {
    var tokenHash = TokenDigests.sha256(rawSessionToken);
    var session = adminAuthRepository.findActiveSession(tokenHash, clock.instant());
    return ProfileFlowSupport.routeOptional(
        session, ignored -> findPresetById(pronounPresetId), this::unauthorizedFetchInvalidSession);
  }

  private ListPronounPresetsResult paginatePresets(PronounPresetPageRequest pageRequest) {
    return ProfileFlowSupport.paginatePronounPresets(loadCachedPresets(), pageRequest);
  }

  private GetPronounPresetResult findPresetById(EntityId pronounPresetId) {
    return ProfileFlowSupport.findPronounPreset(loadCachedPresets(), pronounPresetId);
  }

  private ImmutableList<PronounPresetRecord> loadCachedPresets() {
    return requireNonNull(presetCache.get(CACHE_KEY, this::fetchAllPresets));
  }

  private ImmutableList<PronounPresetRecord> fetchAllPresets(String ignoredKey) {
    return pronounPresetRepository.listAll();
  }

  private ListPronounPresetsResult unauthorizedListMissingSession() {
    logger.warn("event=profile.pronoun_presets.list.unauthorized reason=missing_session");
    return new ListPronounPresetsResult.Unauthorized(AUTH_REQUIRED_DETAIL, false);
  }

  private ListPronounPresetsResult unauthorizedListInvalidSession() {
    logger.warn("event=profile.pronoun_presets.list.unauthorized reason=invalid_session");
    return new ListPronounPresetsResult.Unauthorized(AUTH_REQUIRED_DETAIL, true);
  }

  private GetPronounPresetResult unauthorizedFetchMissingSession() {
    logger.warn("event=profile.pronoun_presets.get.unauthorized reason=missing_session");
    return new GetPronounPresetResult.Unauthorized(AUTH_REQUIRED_DETAIL, false);
  }

  private GetPronounPresetResult unauthorizedFetchInvalidSession() {
    logger.warn("event=profile.pronoun_presets.get.unauthorized reason=invalid_session");
    return new GetPronounPresetResult.Unauthorized(AUTH_REQUIRED_DETAIL, true);
  }
}
