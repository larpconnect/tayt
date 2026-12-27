package org.larpconnect.tayt.server.profile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.github.benmanes.caffeine.cache.Ticker;
import com.google.common.collect.ImmutableList;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.api.profile.GetPronounPresetResult;
import org.larpconnect.tayt.api.profile.ListPronounPresetsResult;
import org.larpconnect.tayt.api.profile.PronounPresetPageRequest;
import org.larpconnect.tayt.api.profile.PronounPresetResponse;
import org.larpconnect.tayt.common.id.EntityId;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.user.PronounPresetRecord;
import org.larpconnect.tayt.database.user.PronounPresetRepository;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;

@ExtendWith(MockitoExtension.class)
final class PronounPresetServiceTest {
  private final UuidGenerator uuidGenerator = UuidGenerator.system();
  @Mock private PronounPresetRepository pronounPresetRepository;

  @Test
  void listAndFetch_withinCacheTtl_reusesCachedPresetsAcrossPaginationAndSingleFetches() {
    var ticker = new FakeTicker();
    var principal = samplePrincipal();
    var presets = samplePresets();
    when(pronounPresetRepository.listAll()).thenReturn(presets);
    var service = DefaultPronounPresetService.create(pronounPresetRepository, ticker);

    var page1 =
        (ListPronounPresetsResult.Success)
            service.listPronounPresets(principal, new PronounPresetPageRequest(3, 0));
    var page2 =
        (ListPronounPresetsResult.Success)
            service.listPronounPresets(principal, new PronounPresetPageRequest(3, 3));
    var page3 =
        (ListPronounPresetsResult.Success)
            service.listPronounPresets(principal, new PronounPresetPageRequest(3, 6));
    var singleFound = service.fetchPronounPreset(principal, presets.get(4).id());
    var singleMissing = service.fetchPronounPreset(principal, uuidGenerator.nextEntityId());
    var badOffset = service.listPronounPresets(principal, new PronounPresetPageRequest(3, 99));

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
    when(pronounPresetRepository.listAll()).thenReturn(firstBatch).thenReturn(refreshedBatch);
    var ticker = new FakeTicker();
    var principal = samplePrincipal();
    var service = DefaultPronounPresetService.create(pronounPresetRepository, ticker);

    var before =
        (ListPronounPresetsResult.Success)
            service.listPronounPresets(principal, new PronounPresetPageRequest(50, 0));
    ticker.advance(DefaultPronounPresetService.PRESET_CACHE_TTL.plusSeconds(1));
    var after =
        (ListPronounPresetsResult.Success)
            service.listPronounPresets(principal, new PronounPresetPageRequest(50, 0));

    assertThat(before.response().pronounPresets()).hasSize(8);
    assertThat(after.response().pronounPresets())
        .extracting(PronounPresetResponse::displayName)
        .containsExactly("they/them");
    verify(pronounPresetRepository, times(2)).listAll();
  }

  @Test
  void listPronounPresets_repositoryFailure_propagatesWithoutCachingFailure() {
    var principal = samplePrincipal();
    when(pronounPresetRepository.listAll())
        .thenThrow(new DataAccessResourceFailureException("db unreachable"))
        .thenReturn(samplePresets());
    var service = DefaultPronounPresetService.create(pronounPresetRepository, new FakeTicker());

    assertThatThrownBy(
            () -> service.listPronounPresets(principal, new PronounPresetPageRequest(50, 0)))
        .isInstanceOf(DataAccessResourceFailureException.class);
    var recovered = service.listPronounPresets(principal, new PronounPresetPageRequest(50, 0));
    assertThat(recovered).isInstanceOf(ListPronounPresetsResult.Success.class);
    verify(pronounPresetRepository, times(2)).listAll();
  }

  private TaytAuthenticatedPrincipal samplePrincipal() {
    return new TaytAuthenticatedPrincipal(
        uuidGenerator.nextUserId(), uuidGenerator.nextPublicUserId());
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

  private static final class FakeTicker implements Ticker {
    private final AtomicLong elapsedNanos = new AtomicLong();

    private void advance(Duration delta) {
      elapsedNanos.addAndGet(delta.toNanos());
    }

    @Override
    public long read() {
      return elapsedNanos.get();
    }
  }
}
