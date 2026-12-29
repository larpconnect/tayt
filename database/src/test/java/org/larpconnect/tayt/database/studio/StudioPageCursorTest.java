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
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioId;

final class StudioPageCursorTest {
  private static final StudioId STUDIO_ID_1 =
      StudioId.parse("01960b6a-7e20-7c10-8000-000000000041");
  private static final StudioId STUDIO_ID_2 =
      StudioId.parse("01960b6a-7e20-7c10-8000-000000000042");
  private static final PublicStudioId PUBLIC_ID_1 =
      PublicStudioId.parse("550e8400-e29b-41d4-a716-446655440041");
  private static final PublicStudioId PUBLIC_ID_2 =
      PublicStudioId.parse("550e8400-e29b-41d4-a716-446655440042");
  private static final Instant CREATED_AT_1 = Instant.parse("2026-12-28T15:30:00.123456Z");
  private static final Instant CREATED_AT_2 = Instant.parse("2026-12-28T16:00:00Z");

  @Test
  void encodeAndDecode_validTimestampAndPublicId_roundTripsWithoutInternalUuidV7() {
    var encoded = StudioPageCursor.encode(CREATED_AT_1, PUBLIC_ID_1);
    var decodedBytes = Base64.getUrlDecoder().decode(encoded);
    var decodedPayload = new String(decodedBytes, StandardCharsets.UTF_8);

    assertThat(decodedPayload)
        .contains(CREATED_AT_1.toString())
        .contains(PUBLIC_ID_1.value().toString())
        .doesNotContain(STUDIO_ID_1.value().toString());
    assertThat(StudioPageCursor.decode(encoded))
        .contains(new StudioPageCursor(CREATED_AT_1, PUBLIC_ID_1));
  }

  @Test
  void decode_malformedNonCanonicalOrUuidV7Tokens_returnsEmpty() {
    var padded =
        Base64.getUrlEncoder()
            .encodeToString(
                ("v1|" + CREATED_AT_1 + "|" + PUBLIC_ID_1.value())
                    .getBytes(StandardCharsets.UTF_8));
    var uppercaseUuid =
        encodeRaw(
            "v1|" + CREATED_AT_1 + "|" + PUBLIC_ID_1.value().toString().toUpperCase(Locale.ROOT));
    var uuidV7Token = encodeRaw("v1|" + CREATED_AT_1 + "|" + STUDIO_ID_1.value());
    var nonCanonicalInstant = encodeRaw("v1|2026-12-28T15:30:00.123456000Z|" + PUBLIC_ID_1.value());

    assertThat(StudioPageCursor.decode("")).isEmpty();
    assertThat(StudioPageCursor.decode("a".repeat(StudioPageCursor.MAX_PAGE_TOKEN_LENGTH + 1)))
        .isEmpty();
    assertThat(StudioPageCursor.decode("abc\ndef")).isEmpty();
    assertThat(StudioPageCursor.decode("not!valid!base64")).isEmpty();
    assertThat(StudioPageCursor.decode(encodeRaw("v2|" + CREATED_AT_1 + "|" + PUBLIC_ID_1.value())))
        .isEmpty();
    assertThat(StudioPageCursor.decode(encodeRaw("v1|missing-separator"))).isEmpty();
    assertThat(StudioPageCursor.decode(encodeRaw("v1||" + PUBLIC_ID_1.value()))).isEmpty();
    assertThat(StudioPageCursor.decode(encodeRaw("v1|" + CREATED_AT_1 + "|"))).isEmpty();
    assertThat(StudioPageCursor.decode(encodeRaw("v1|not-a-timestamp|" + PUBLIC_ID_1.value())))
        .isEmpty();
    assertThat(StudioPageCursor.decode(uuidV7Token)).isEmpty();
    assertThat(StudioPageCursor.decode(padded)).isEmpty();
    assertThat(StudioPageCursor.decode(uppercaseUuid)).isEmpty();
    assertThat(StudioPageCursor.decode(nonCanonicalInstant)).isEmpty();
  }

  @Test
  void buildPage_extraExactAndEmptyRowCounts_slicesAndEmitsCursorWhenMoreExist() {
    var first =
        new StudioRecord(
            STUDIO_ID_1,
            PUBLIC_ID_1,
            StudioAlias.parse("emerald-troupe"),
            "Emerald Troupe",
            Optional.empty(),
            true,
            CREATED_AT_1,
            CREATED_AT_1);
    var second =
        new StudioRecord(
            STUDIO_ID_2,
            PUBLIC_ID_2,
            StudioAlias.parse("raven-collective"),
            "Raven Collective",
            Optional.of("Parlor larps."),
            false,
            CREATED_AT_2,
            CREATED_AT_2);

    var hasMore = StudioPageCursor.buildPage(ImmutableList.of(first, second), 1);
    var exact = StudioPageCursor.buildPage(ImmutableList.of(first, second), 2);
    var empty = StudioPageCursor.buildPage(ImmutableList.of(), 20);

    assertThat(hasMore.studios()).containsExactly(first);
    assertThat(hasMore.nextPageToken())
        .contains(StudioPageCursor.encode(CREATED_AT_1, PUBLIC_ID_1));
    assertThat(exact.studios()).containsExactly(first, second);
    assertThat(exact.nextPageToken()).isEmpty();
    assertThat(empty.studios()).isEmpty();
    assertThat(empty.nextPageToken()).isEmpty();
  }

  private static String encodeRaw(String payload) {
    return Base64.getUrlEncoder()
        .withoutPadding()
        .encodeToString(payload.getBytes(StandardCharsets.UTF_8));
  }
}
