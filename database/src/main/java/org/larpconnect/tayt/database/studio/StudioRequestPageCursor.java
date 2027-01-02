package org.larpconnect.tayt.database.studio;

import com.google.common.base.Splitter;
import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.Optional;
import org.larpconnect.tayt.common.id.StudioRequestId;
import org.larpconnect.tayt.common.text.ControlCharacters;

/**
 * Filter-bound keyset pagination cursor encoding {@code (mine, state, created_at, id)} as an
 * unpadded Base64URL token for newest-first ({@code created_at DESC, id DESC}) Studio request
 * listing.
 *
 * @param mine whether the token was minted for {@code mine=true} own-row listing ({@code true}) or
 *     Instance Admin moderation queue listing ({@code false})
 * @param statusFilter optional {@link StudioRequestStatus} filter bound to the query
 * @param createTime submission timestamp of the boundary request ({@code
 *     tayt_admin.studio_requests.created_at})
 * @param requestId RFC 9562 UUIDv7 identifier of the boundary request ({@code
 *     tayt_admin.studio_requests.id})
 */
@Immutable
record StudioRequestPageCursor(
    boolean mine,
    Optional<StudioRequestStatus> statusFilter,
    Instant createTime,
    StudioRequestId requestId) {
  static final int MAX_PAGE_TOKEN_LENGTH = 256;
  private static final String CURSOR_VERSION = "v1";
  private static final String ALL_STATUS_TOKEN = "ALL";
  private static final char DELIMITER = '|';
  private static final Splitter PAYLOAD_SPLITTER = Splitter.on(DELIMITER);
  private static final Base64.Encoder TOKEN_ENCODER = Base64.getUrlEncoder().withoutPadding();
  private static final Base64.Decoder TOKEN_DECODER = Base64.getUrlDecoder();

  static String encode(
      boolean mine,
      Optional<StudioRequestStatus> statusFilter,
      Instant createTime,
      StudioRequestId requestId) {
    var statusToken = statusToken(statusFilter);
    var payload =
        CURSOR_VERSION
            + DELIMITER
            + mine
            + DELIMITER
            + statusToken
            + DELIMITER
            + createTime
            + DELIMITER
            + requestId.value();
    return TOKEN_ENCODER.encodeToString(payload.getBytes(StandardCharsets.UTF_8));
  }

  static Optional<StudioRequestPageCursor> decodeForFilter(
      String rawToken, boolean expectedMine, Optional<StudioRequestStatus> expectedStatusFilter) {
    if (rawToken.isEmpty()
        || rawToken.length() > MAX_PAGE_TOKEN_LENGTH
        || ControlCharacters.containsControlChar(rawToken)) {
      return Optional.empty();
    }
    return decodeBase64(rawToken)
        .flatMap(
            decoded -> parseDecodedPayload(rawToken, decoded, expectedMine, expectedStatusFilter));
  }

  static StudioRequestOwnPageResult.Page buildOwnPage(
      ImmutableList<StudioRequestRecord> fetchedRows,
      int pageSize,
      Optional<StudioRequestStatus> statusFilter) {
    if (fetchedRows.size() <= pageSize) {
      return new StudioRequestOwnPageResult.Page(fetchedRows, Optional.empty());
    }
    var pageRows = fetchedRows.subList(0, pageSize);
    var last = pageRows.getLast();
    var nextToken = encode(true, statusFilter, last.createTime(), last.id());
    return new StudioRequestOwnPageResult.Page(pageRows, Optional.of(nextToken));
  }

  static StudioRequestAdminPageResult.Page buildAdminPage(
      ImmutableList<AdminStudioRequestRecord> fetchedRows,
      int pageSize,
      Optional<StudioRequestStatus> statusFilter) {
    if (fetchedRows.size() <= pageSize) {
      return new StudioRequestAdminPageResult.Page(fetchedRows, Optional.empty());
    }
    var pageRows = fetchedRows.subList(0, pageSize);
    var last = pageRows.getLast();
    var nextToken = encode(false, statusFilter, last.createTime(), last.id());
    return new StudioRequestAdminPageResult.Page(pageRows, Optional.of(nextToken));
  }

  private static Optional<String> decodeBase64(String rawToken) {
    try {
      var decodedBytes = TOKEN_DECODER.decode(rawToken);
      return Optional.of(new String(decodedBytes, StandardCharsets.UTF_8));
    } catch (IllegalArgumentException ex) {
      return Optional.empty();
    }
  }

  private static Optional<StudioRequestPageCursor> parseDecodedPayload(
      String originalToken,
      String decoded,
      boolean expectedMine,
      Optional<StudioRequestStatus> expectedStatusFilter) {
    var parts = PAYLOAD_SPLITTER.splitToList(decoded);
    if (parts.size() != 5
        || !CURSOR_VERSION.equals(parts.get(0))
        || !Boolean.toString(expectedMine).equals(parts.get(1))
        || !statusToken(expectedStatusFilter).equals(parts.get(2))) {
      return Optional.empty();
    }
    return parseBoundaryAndVerifyCanonical(
        originalToken, expectedMine, expectedStatusFilter, parts.get(3), parts.get(4));
  }

  private static String statusToken(Optional<StudioRequestStatus> statusFilter) {
    return statusFilter.map(StudioRequestStatus::name).orElse(ALL_STATUS_TOKEN);
  }

  private static Optional<StudioRequestPageCursor> parseBoundaryAndVerifyCanonical(
      String originalToken,
      boolean expectedMine,
      Optional<StudioRequestStatus> expectedStatusFilter,
      String timestampPart,
      String requestIdPart) {
    if (timestampPart.isEmpty() || requestIdPart.isEmpty()) {
      return Optional.empty();
    }
    try {
      var createTime = Instant.parse(timestampPart);
      var requestId = StudioRequestId.parse(requestIdPart);
      if (!StudioDatabaseSupport.isWithinCursorBounds(createTime)
          || !encode(expectedMine, expectedStatusFilter, createTime, requestId)
              .equals(originalToken)) {
        return Optional.empty();
      }
      return Optional.of(
          new StudioRequestPageCursor(expectedMine, expectedStatusFilter, createTime, requestId));
    } catch (DateTimeParseException | IllegalArgumentException ex) {
      return Optional.empty();
    }
  }
}
