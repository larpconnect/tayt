package org.larpconnect.tayt.database.studio;

import com.google.common.base.Splitter;
import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.Optional;
import org.larpconnect.tayt.common.id.StudioInviteId;
import org.larpconnect.tayt.common.text.ControlCharacters;

/**
 * Keyset pagination cursor encoding {@code (created_at, id)} as an unpadded Base64URL token for
 * newest-first administrative Studio invite listing.
 *
 * @param createTime creation timestamp of the boundary invite ({@code
 *     tayt_admin.studio_invites.created_at})
 * @param inviteId RFC 9562 UUIDv7 identifier of the boundary invite ({@code
 *     tayt_admin.studio_invites.id})
 */
@Immutable
record StudioInvitePageCursor(Instant createTime, StudioInviteId inviteId) {
  static final int MAX_PAGE_TOKEN_LENGTH = 256;
  private static final String CURSOR_VERSION = "v1";
  private static final char DELIMITER = '|';
  private static final Splitter PAYLOAD_SPLITTER = Splitter.on(DELIMITER);
  private static final Base64.Encoder TOKEN_ENCODER = Base64.getUrlEncoder().withoutPadding();
  private static final Base64.Decoder TOKEN_DECODER = Base64.getUrlDecoder();

  static String encode(Instant createTime, StudioInviteId inviteId) {
    var payload = CURSOR_VERSION + DELIMITER + createTime + DELIMITER + inviteId.value();
    return TOKEN_ENCODER.encodeToString(payload.getBytes(StandardCharsets.UTF_8));
  }

  static Optional<StudioInvitePageCursor> decode(String rawToken) {
    if (rawToken.isEmpty()
        || rawToken.length() > MAX_PAGE_TOKEN_LENGTH
        || ControlCharacters.containsControlChar(rawToken)) {
      return Optional.empty();
    }
    return decodeBase64(rawToken).flatMap(decoded -> parseDecodedPayload(rawToken, decoded));
  }

  static StudioInvitePageResult.Page buildPage(
      ImmutableList<StudioInviteRecord> fetchedRows, int pageSize) {
    if (fetchedRows.size() <= pageSize) {
      return new StudioInvitePageResult.Page(fetchedRows, Optional.empty());
    }
    var pageRows = fetchedRows.subList(0, pageSize);
    var last = pageRows.getLast();
    var nextToken = encode(last.createTime(), last.id());
    return new StudioInvitePageResult.Page(pageRows, Optional.of(nextToken));
  }

  private static Optional<String> decodeBase64(String rawToken) {
    try {
      var decodedBytes = TOKEN_DECODER.decode(rawToken);
      return Optional.of(new String(decodedBytes, StandardCharsets.UTF_8));
    } catch (IllegalArgumentException ex) {
      return Optional.empty();
    }
  }

  private static Optional<StudioInvitePageCursor> parseDecodedPayload(
      String originalToken, String decoded) {
    var parts = PAYLOAD_SPLITTER.splitToList(decoded);
    if (parts.size() != 3 || !CURSOR_VERSION.equals(parts.get(0))) {
      return Optional.empty();
    }
    var timestampPart = parts.get(1);
    var inviteIdPart = parts.get(2);
    if (timestampPart.isEmpty() || inviteIdPart.isEmpty()) {
      return Optional.empty();
    }
    return parsePartsAndVerifyCanonical(originalToken, timestampPart, inviteIdPart);
  }

  private static Optional<StudioInvitePageCursor> parsePartsAndVerifyCanonical(
      String originalToken, String timestampPart, String inviteIdPart) {
    try {
      var createTime = Instant.parse(timestampPart);
      var inviteId = StudioInviteId.parse(inviteIdPart);
      if (!StudioDatabaseSupport.isWithinCursorBounds(createTime)
          || !encode(createTime, inviteId).equals(originalToken)) {
        return Optional.empty();
      }
      return Optional.of(new StudioInvitePageCursor(createTime, inviteId));
    } catch (DateTimeParseException | IllegalArgumentException ex) {
      return Optional.empty();
    }
  }
}
