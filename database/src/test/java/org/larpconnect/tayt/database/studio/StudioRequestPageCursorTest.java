package org.larpconnect.tayt.database.studio;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableList;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Base64;
import java.util.Locale;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioRequestId;

final class StudioRequestPageCursorTest {
  private static final StudioRequestId REQUEST_ID_1 =
      StudioRequestId.parse("01960b6a-7e20-7c10-8000-000000000101");
  private static final StudioRequestId REQUEST_ID_2 =
      StudioRequestId.parse("01960b6a-7e20-7c10-8000-000000000102");
  private static final PublicStudioId STUDIO_PUBLIC_ID =
      PublicStudioId.parse("550e8400-e29b-41d4-a716-446655440101");
  private static final PublicUserId USER_PUBLIC_ID =
      PublicUserId.parse("550e8400-e29b-41d4-a716-446655440102");
  private static final StudioAlias ALIAS_1 = StudioAlias.parse("lantern-guild");
  private static final StudioAlias ALIAS_2 = StudioAlias.parse("raven-collective");
  private static final Instant CREATED_AT = Instant.parse("2026-12-30T10:15:30.123456Z");

  @Test
  void encodeAndDecodeForFilter_allModesAndStatuses_roundTripsAndRejectsFilterMismatch() {
    var filters =
        ImmutableList.<Optional<StudioRequestStatus>>of(
            Optional.empty(),
            Optional.of(StudioRequestStatus.PENDING),
            Optional.of(StudioRequestStatus.APPROVED),
            Optional.of(StudioRequestStatus.REJECTED),
            Optional.of(StudioRequestStatus.CANCELLED));

    for (var mine : ImmutableList.of(true, false)) {
      for (var filter : filters) {
        var token = StudioRequestPageCursor.encode(mine, filter, CREATED_AT, REQUEST_ID_1);
        assertThat(StudioRequestPageCursor.decodeForFilter(token, mine, filter))
            .contains(new StudioRequestPageCursor(mine, filter, CREATED_AT, REQUEST_ID_1));
        assertThat(StudioRequestPageCursor.decodeForFilter(token, !mine, filter)).isEmpty();
        for (var otherFilter : filters) {
          if (!otherFilter.equals(filter)) {
            assertThat(StudioRequestPageCursor.decodeForFilter(token, mine, otherFilter)).isEmpty();
          }
        }
      }
    }
  }

  @Test
  void decodeForFilter_malformedEnvelopeOrDelimiterTokens_returnsEmpty() {
    var invalidTokens =
        ImmutableList.of(
            "",
            "a".repeat(StudioRequestPageCursor.MAX_PAGE_TOKEN_LENGTH + 1),
            "abc\ndef",
            "not!valid!base64",
            encodeRaw("v2|true|ALL|" + CREATED_AT + "|" + REQUEST_ID_1.value()),
            encodeRaw("v1|true|ALL|" + CREATED_AT),
            encodeRaw("v1|yes|ALL|" + CREATED_AT + "|" + REQUEST_ID_1.value()),
            encodeRaw("v1|true|UNKNOWN|" + CREATED_AT + "|" + REQUEST_ID_1.value()),
            encodeRaw("v1|true|ALL||" + REQUEST_ID_1.value()),
            encodeRaw("v1|true|ALL|" + CREATED_AT + "|"));

    for (var token : invalidTokens) {
      assertThat(StudioRequestPageCursor.decodeForFilter(token, true, Optional.empty())).isEmpty();
    }
  }

  @Test
  void decodeForFilter_nonCanonicalTimestampOrUuidTokens_returnsEmpty() {
    var padded =
        Base64.getUrlEncoder()
            .encodeToString(
                ("v1|true|PENDING|" + CREATED_AT + "|" + REQUEST_ID_1.value())
                    .getBytes(StandardCharsets.UTF_8));
    var uppercaseUuid =
        encodeRaw(
            "v1|true|ALL|"
                + CREATED_AT
                + "|"
                + REQUEST_ID_1.value().toString().toUpperCase(Locale.ROOT));
    var uuidV4Token = encodeRaw("v1|true|ALL|" + CREATED_AT + "|" + STUDIO_PUBLIC_ID.value());
    var nonCanonicalInstant =
        encodeRaw("v1|true|ALL|2026-12-30T10:15:30.123456000Z|" + REQUEST_ID_1.value());
    var badTimestamp = encodeRaw("v1|true|ALL|not-a-timestamp|" + REQUEST_ID_1.value());

    assertThat(StudioRequestPageCursor.decodeForFilter(badTimestamp, true, Optional.empty()))
        .isEmpty();
    assertThat(StudioRequestPageCursor.decodeForFilter(uuidV4Token, true, Optional.empty()))
        .isEmpty();
    assertThat(
            StudioRequestPageCursor.decodeForFilter(
                padded, true, Optional.of(StudioRequestStatus.PENDING)))
        .isEmpty();
    assertThat(StudioRequestPageCursor.decodeForFilter(uppercaseUuid, true, Optional.empty()))
        .isEmpty();
    assertThat(StudioRequestPageCursor.decodeForFilter(nonCanonicalInstant, true, Optional.empty()))
        .isEmpty();
  }

  @Test
  void decodeForFilter_boundaryAndOutOfRangeInstants_enforcesSafeBounds() {
    var minInstant = Instant.parse("0001-01-01T00:00:00Z");
    var maxInstant = Instant.parse("9999-12-31T23:59:59.999999Z");
    assertThat(
            StudioRequestPageCursor.decodeForFilter(
                StudioRequestPageCursor.encode(false, Optional.empty(), minInstant, REQUEST_ID_1),
                false,
                Optional.empty()))
        .contains(new StudioRequestPageCursor(false, Optional.empty(), minInstant, REQUEST_ID_1));
    assertThat(
            StudioRequestPageCursor.decodeForFilter(
                StudioRequestPageCursor.encode(false, Optional.empty(), maxInstant, REQUEST_ID_1),
                false,
                Optional.empty()))
        .contains(new StudioRequestPageCursor(false, Optional.empty(), maxInstant, REQUEST_ID_1));

    for (var outOfRange : ImmutableList.of("0000-12-31T23:59:59Z", "+10000-01-01T00:00:00Z")) {
      var token =
          StudioRequestPageCursor.encode(
              true, Optional.empty(), Instant.parse(outOfRange), REQUEST_ID_1);
      assertThat(StudioRequestPageCursor.decodeForFilter(token, true, Optional.empty())).isEmpty();
    }
  }

  @Test
  void buildOwnPageAndBuildAdminPage_extraExactAndEmptyRows_emitsFilterBoundCursorWhenMoreExist() {
    var own1 = pendingRecord(REQUEST_ID_1, ALIAS_1, CREATED_AT);
    var own2 = pendingRecord(REQUEST_ID_2, ALIAS_2, CREATED_AT.minusSeconds(5));
    var pendingFilter = Optional.of(StudioRequestStatus.PENDING);

    var ownMore =
        StudioRequestPageCursor.buildOwnPage(ImmutableList.of(own1, own2), 1, pendingFilter);
    var ownExact =
        StudioRequestPageCursor.buildOwnPage(ImmutableList.of(own1, own2), 2, pendingFilter);

    assertThat(ownMore.requests()).containsExactly(own1);
    assertThat(ownMore.nextPageToken())
        .contains(StudioRequestPageCursor.encode(true, pendingFilter, CREATED_AT, REQUEST_ID_1));
    assertThat(ownExact.requests()).containsExactly(own1, own2);
    assertThat(ownExact.nextPageToken()).isEmpty();

    var admin1 = adminPendingRecord(own1);
    var admin2 = adminPendingRecord(own2);
    var adminMore =
        StudioRequestPageCursor.buildAdminPage(ImmutableList.of(admin1, admin2), 1, pendingFilter);
    var adminEmpty =
        StudioRequestPageCursor.buildAdminPage(ImmutableList.of(), 20, Optional.empty());

    assertThat(adminMore.requests()).containsExactly(admin1);
    assertThat(adminMore.nextPageToken())
        .contains(StudioRequestPageCursor.encode(false, pendingFilter, CREATED_AT, REQUEST_ID_1));
    assertThat(adminEmpty.requests()).isEmpty();
    assertThat(adminEmpty.nextPageToken()).isEmpty();
  }

  private static StudioRequestRecord pendingRecord(
      StudioRequestId id, StudioAlias alias, Instant createdAt) {
    return new StudioRequestRecord(
        id,
        StudioRequestStatus.PENDING,
        "Lantern Guild",
        alias,
        Optional.empty(),
        Optional.empty(),
        createdAt,
        Optional.empty(),
        Optional.empty(),
        Optional.empty(),
        Optional.empty(),
        Optional.empty(),
        Optional.empty());
  }

  private static AdminStudioRequestRecord adminPendingRecord(StudioRequestRecord core) {
    return new AdminStudioRequestRecord(
        core,
        USER_PUBLIC_ID,
        "Ada Lovelace",
        "ada@example.org",
        Optional.empty(),
        Optional.empty(),
        Optional.empty());
  }

  private static String encodeRaw(String payload) {
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(payload.getBytes(StandardCharsets.UTF_8));
  }
}
