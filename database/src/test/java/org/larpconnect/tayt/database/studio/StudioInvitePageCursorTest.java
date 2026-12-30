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
import org.larpconnect.tayt.common.id.StudioInviteId;

final class StudioInvitePageCursorTest {
  private static final StudioInviteId INVITE_ID_1 =
      StudioInviteId.parse("01960b6a-7e20-7c10-8000-000000000071");
  private static final StudioInviteId INVITE_ID_2 =
      StudioInviteId.parse("01960b6a-7e20-7c10-8000-000000000072");
  private static final PublicStudioId STUDIO_PUBLIC_ID =
      PublicStudioId.parse("550e8400-e29b-41d4-a716-446655440071");
  private static final Instant CREATED_AT = Instant.parse("2026-12-28T15:30:00.123456Z");
  private static final Instant EXPIRES_AT = Instant.parse("2027-01-04T15:30:00.123456Z");

  @Test
  void encodeAndDecode_validTimestampAndInviteId_roundTrips() {
    var encoded = StudioInvitePageCursor.encode(CREATED_AT, INVITE_ID_1);
    var decodedPayload = new String(Base64.getUrlDecoder().decode(encoded), StandardCharsets.UTF_8);

    assertThat(decodedPayload).isEqualTo("v1|" + CREATED_AT + "|" + INVITE_ID_1.value());
    assertThat(StudioInvitePageCursor.decode(encoded))
        .contains(new StudioInvitePageCursor(CREATED_AT, INVITE_ID_1));
  }

  @Test
  void decode_malformedNonCanonicalOrExtraDelimiterTokens_returnsEmpty() {
    var padded =
        Base64.getUrlEncoder()
            .encodeToString(
                ("v1|" + CREATED_AT + "|" + INVITE_ID_1.value()).getBytes(StandardCharsets.UTF_8));
    var uppercaseUuid =
        encodeRaw(
            "v1|" + CREATED_AT + "|" + INVITE_ID_1.value().toString().toUpperCase(Locale.ROOT));
    var uuidV4Token = encodeRaw("v1|" + CREATED_AT + "|" + STUDIO_PUBLIC_ID.value());
    var nonCanonicalInstant = encodeRaw("v1|2026-12-28T15:30:00.123456000Z|" + INVITE_ID_1.value());

    assertThat(StudioInvitePageCursor.decode("")).isEmpty();
    assertThat(
            StudioInvitePageCursor.decode(
                "a".repeat(StudioInvitePageCursor.MAX_PAGE_TOKEN_LENGTH + 1)))
        .isEmpty();
    assertThat(StudioInvitePageCursor.decode("abc\ndef")).isEmpty();
    assertThat(StudioInvitePageCursor.decode("not!valid!base64")).isEmpty();
    assertThat(
            StudioInvitePageCursor.decode(
                encodeRaw("v2|" + CREATED_AT + "|" + INVITE_ID_1.value())))
        .isEmpty();
    assertThat(StudioInvitePageCursor.decode(encodeRaw("v1|missing-separator"))).isEmpty();
    assertThat(StudioInvitePageCursor.decode(encodeRaw("v1||" + INVITE_ID_1.value()))).isEmpty();
    assertThat(StudioInvitePageCursor.decode(encodeRaw("v1|" + CREATED_AT + "|"))).isEmpty();
    assertThat(
            StudioInvitePageCursor.decode(
                encodeRaw("v1|" + CREATED_AT + "|" + INVITE_ID_1.value() + "|extra")))
        .isEmpty();
    assertThat(
            StudioInvitePageCursor.decode(encodeRaw("v1|not-a-timestamp|" + INVITE_ID_1.value())))
        .isEmpty();
    assertThat(StudioInvitePageCursor.decode(uuidV4Token)).isEmpty();
    assertThat(StudioInvitePageCursor.decode(padded)).isEmpty();
    assertThat(StudioInvitePageCursor.decode(uppercaseUuid)).isEmpty();
    assertThat(StudioInvitePageCursor.decode(nonCanonicalInstant)).isEmpty();
  }

  @Test
  void decode_outOfRangeAndBoundaryInstants_rejectsUnsafeAndAcceptsSafeBounds() {
    var minInstant = Instant.parse("0001-01-01T00:00:00Z");
    var maxInstant = Instant.parse("9999-12-31T23:59:59.999999Z");
    assertThat(
            StudioInvitePageCursor.decode(StudioInvitePageCursor.encode(minInstant, INVITE_ID_1)))
        .contains(new StudioInvitePageCursor(minInstant, INVITE_ID_1));
    assertThat(
            StudioInvitePageCursor.decode(StudioInvitePageCursor.encode(maxInstant, INVITE_ID_1)))
        .contains(new StudioInvitePageCursor(maxInstant, INVITE_ID_1));

    var outOfRangeTimestamps =
        ImmutableList.of(
            "+1000000000-12-31T23:59:59Z",
            "+300000-01-01T00:00:00Z",
            "-100000-01-01T00:00:00Z",
            "0000-12-31T23:59:59Z",
            "+10000-01-01T00:00:00Z");
    for (var timestamp : outOfRangeTimestamps) {
      var token = StudioInvitePageCursor.encode(Instant.parse(timestamp), INVITE_ID_1);
      assertThat(StudioInvitePageCursor.decode(token)).as("out-of-range %s", timestamp).isEmpty();
    }
  }

  @Test
  void buildPage_extraExactAndEmptyRowCounts_slicesAndEmitsCursorWhenMoreExist() {
    var first = activeRecord(INVITE_ID_1, CREATED_AT);
    var second = activeRecord(INVITE_ID_2, CREATED_AT.minusSeconds(10));

    var hasMore = StudioInvitePageCursor.buildPage(ImmutableList.of(first, second), 1);
    var exact = StudioInvitePageCursor.buildPage(ImmutableList.of(first, second), 2);
    var empty = StudioInvitePageCursor.buildPage(ImmutableList.of(), 20);

    assertThat(hasMore.invites()).containsExactly(first);
    assertThat(hasMore.nextPageToken())
        .contains(StudioInvitePageCursor.encode(CREATED_AT, INVITE_ID_1));
    assertThat(exact.invites()).containsExactly(first, second);
    assertThat(exact.nextPageToken()).isEmpty();
    assertThat(empty.invites()).isEmpty();
    assertThat(empty.nextPageToken()).isEmpty();
  }

  private static StudioInviteRecord activeRecord(StudioInviteId id, Instant createdAt) {
    return new StudioInviteRecord(
        id,
        StudioInviteState.ACTIVE,
        createdAt,
        EXPIRES_AT,
        Optional.empty(),
        Optional.empty(),
        Optional.empty(),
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
