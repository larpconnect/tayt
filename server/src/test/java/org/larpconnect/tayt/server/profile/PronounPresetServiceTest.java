package org.larpconnect.tayt.server.profile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.github.benmanes.caffeine.cache.Ticker;
import com.google.common.collect.ImmutableList;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.larpconnect.tayt.api.profile.GetPronounPresetResult;
import org.larpconnect.tayt.api.profile.ListPronounPresetsResult;
import org.larpconnect.tayt.api.profile.PronounPresetPageRequest;
import org.larpconnect.tayt.api.profile.PronounPresetResponse;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.EntityId;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.auth.UserSessionRecord;
import org.larpconnect.tayt.database.user.PronounPresetRecord;
import org.larpconnect.tayt.database.user.PronounPresetRepository;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;

@ExtendWith(MockitoExtension.class)
final class PronounPresetServiceTest {
  private static final Instant NOW = Instant.parse("2026-12-26T12:00:00Z");
  private static final String SESSION_TOKEN = "preset-session-token";

  private final UuidGenerator uuidGenerator = UuidGenerator.system();
  @Mock private AdminAuthRepository adminAuthRepository;
  @Mock private PronounPresetRepository pronounPresetRepository;

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {"   "})
  void listAndFetch_missingOrBlankSessionToken_returnUnauthorizedWithoutClearingCookie(
      @Nullable String rawToken) {
    var service =
        DefaultPronounPresetService.create(
            adminAuthRepository, pronounPresetRepository, new FakeClockTicker(NOW));

    assertThat(service.listPronounPresets(rawToken, new PronounPresetPageRequest(50, 0)))
        .isEqualTo(new ListPronounPresetsResult.Unauthorized("Authentication is required", false));
    assertThat(service.fetchPronounPreset(rawToken, uuidGenerator.nextEntityId()))
        .isEqualTo(new GetPronounPresetResult.Unauthorized("Authentication is required", false));
    verifyNoInteractions(adminAuthRepository, pronounPresetRepository);
  }

  @Test
  void listAndFetch_invalidOrExpiredSession_returnUnauthorizedWithClearCookie() {
    var clock = new FakeClockTicker(NOW);
    when(adminAuthRepository.findActiveSession(sessionHash(), NOW)).thenReturn(Optional.empty());
    var service = createService(clock);

    assertThat(service.listPronounPresets(SESSION_TOKEN, new PronounPresetPageRequest(50, 0)))
        .isEqualTo(new ListPronounPresetsResult.Unauthorized("Authentication is required", true));
    assertThat(service.fetchPronounPreset(SESSION_TOKEN, uuidGenerator.nextEntityId()))
        .isEqualTo(new GetPronounPresetResult.Unauthorized("Authentication is required", true));
    verifyNoInteractions(pronounPresetRepository);
  }

  @Test
  void listAndFetch_withinCacheTtl_reusesCachedPresetsAcrossPaginationAndSingleFetches() {
    var clock = new FakeClockTicker(NOW);
    var presets = samplePresets();
    stubActiveSession(clock.instant());
    when(pronounPresetRepository.listAll()).thenReturn(presets);
    var service = createService(clock);

    var page1 =
        (ListPronounPresetsResult.Success)
            service.listPronounPresets(SESSION_TOKEN, new PronounPresetPageRequest(3, 0));
    var page2 =
        (ListPronounPresetsResult.Success)
            service.listPronounPresets(SESSION_TOKEN, new PronounPresetPageRequest(3, 3));
    var page3 =
        (ListPronounPresetsResult.Success)
            service.listPronounPresets(SESSION_TOKEN, new PronounPresetPageRequest(3, 6));
    var singleFound = service.fetchPronounPreset(SESSION_TOKEN, presets.get(4).id());
    var singleMissing = service.fetchPronounPreset(SESSION_TOKEN, uuidGenerator.nextEntityId());
    var badOffset = service.listPronounPresets(SESSION_TOKEN, new PronounPresetPageRequest(3, 99));

    assertThat(page1.response().pronounPresets())
        .extracting(PronounPresetResponse::displayName)
        .containsExactly("he/him", "she/her", "they/them");
    assertThat(page1.response().nextPageToken())
        .isEqualTo(PronounPresetPageRequest.encodePageToken(3));
    assertThat(page2.response().pronounPresets())
        .extracting(PronounPresetResponse::displayName)
        .containsExactly("she/they", "he/they", "xe/xem/xyr");
    assertThat(page2.response().nextPageToken())
        .isEqualTo(PronounPresetPageRequest.encodePageToken(6));
    assertThat(page3.response().pronounPresets())
        .extracting(PronounPresetResponse::displayName)
        .containsExactly("ask", "any");
    assertThat(page3.response().nextPageToken()).isEmpty();
    assertThat(singleFound)
        .isEqualTo(
            new GetPronounPresetResult.Found(
                new PronounPresetResponse(
                    PronounPresetResponse.canonicalName(presets.get(4).id()), "he/they")));
    assertThat(singleMissing)
        .isEqualTo(new GetPronounPresetResult.NotFound("Pronoun preset not found"));
    assertThat(badOffset).isEqualTo(new ListPronounPresetsResult.BadRequest("Invalid pageToken"));
    verify(pronounPresetRepository, times(1)).listAll();
  }

  @Test
  void listPronounPresets_afterCacheTtlExpires_refreshesFromRepository() {
    var firstBatch = samplePresets();
    var refreshedBatch =
        ImmutableList.of(new PronounPresetRecord(uuidGenerator.nextEntityId(), "they/them", 1));
    stubActiveSession(NOW);
    var afterExpiry = NOW.plus(DefaultPronounPresetService.PRESET_CACHE_TTL).plusSeconds(1);
    stubActiveSession(afterExpiry);
    when(pronounPresetRepository.listAll()).thenReturn(firstBatch).thenReturn(refreshedBatch);
    var clock = new FakeClockTicker(NOW);
    var service = createService(clock);

    var before =
        (ListPronounPresetsResult.Success)
            service.listPronounPresets(SESSION_TOKEN, new PronounPresetPageRequest(50, 0));
    clock.advance(DefaultPronounPresetService.PRESET_CACHE_TTL.plusSeconds(1));
    var after =
        (ListPronounPresetsResult.Success)
            service.listPronounPresets(SESSION_TOKEN, new PronounPresetPageRequest(50, 0));

    assertThat(before.response().pronounPresets()).hasSize(8);
    assertThat(after.response().pronounPresets())
        .extracting(PronounPresetResponse::displayName)
        .containsExactly("they/them");
    verify(pronounPresetRepository, times(2)).listAll();
  }

  @Test
  void listPronounPresets_repositoryFailure_propagatesWithoutCachingFailure() {
    var clock = new FakeClockTicker(NOW);
    stubActiveSession(NOW);
    when(pronounPresetRepository.listAll())
        .thenThrow(new DataAccessResourceFailureException("db unreachable"))
        .thenReturn(samplePresets());
    var service = createService(clock);

    assertThatThrownBy(
            () -> service.listPronounPresets(SESSION_TOKEN, new PronounPresetPageRequest(50, 0)))
        .isInstanceOf(DataAccessResourceFailureException.class);
    var recovered = service.listPronounPresets(SESSION_TOKEN, new PronounPresetPageRequest(50, 0));
    assertThat(recovered).isInstanceOf(ListPronounPresetsResult.Success.class);
    verify(pronounPresetRepository, times(2)).listAll();
  }

  private DefaultPronounPresetService createService(FakeClockTicker clock) {
    return DefaultPronounPresetService.create(
        adminAuthRepository, pronounPresetRepository, clock, clock);
  }

  private void stubActiveSession(Instant at) {
    var userId = uuidGenerator.nextUserId();
    when(adminAuthRepository.findActiveSession(sessionHash(), at))
        .thenReturn(
            Optional.of(new UserSessionRecord(userId, at.minusSeconds(60), at.plusSeconds(3600))));
  }

  private static byte[] sessionHash() {
    return TokenDigests.sha256(SESSION_TOKEN);
  }

  private ImmutableList<PronounPresetRecord> samplePresets() {
    var labels =
        ImmutableList.of(
            "he/him", "she/her", "they/them", "she/they", "he/they", "xe/xem/xyr", "ask", "any");
    var builder = ImmutableList.<PronounPresetRecord>builder();
    for (int i = 0; i < labels.size(); i++) {
      EntityId id = uuidGenerator.nextEntityId();
      builder.add(new PronounPresetRecord(id, labels.get(i), i + 1));
    }
    return builder.build();
  }

  private static final class FakeClockTicker extends Clock implements Ticker {
    private final AtomicReference<Instant> current;
    private final AtomicLong elapsedNanos = new AtomicLong();

    private FakeClockTicker(Instant initial) {
      this.current = new AtomicReference<>(initial);
    }

    private void advance(Duration delta) {
      current.updateAndGet(instant -> instant.plus(delta));
      elapsedNanos.addAndGet(delta.toNanos());
    }

    @Override
    public long read() {
      return elapsedNanos.get();
    }

    @Override
    public ZoneOffset getZone() {
      return ZoneOffset.UTC;
    }

    @Override
    public Clock withZone(ZoneId zone) {
      return this;
    }

    @Override
    public Instant instant() {
      return current.get();
    }
  }
}
