package org.larpconnect.tayt.database.studio;

import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Base64;
import java.util.Optional;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.text.ControlCharacters;

/**
 * Keyset pagination cursor encoding {@code (created_at, public_id)} as an unpadded Base64URL token
 * without ever exposing internal UUIDv7 {@code studios.id} values.
 *
 * @param createTime creation timestamp of the boundary Studio ({@code
 *     tayt_user.studios.created_at})
 * @param publicId external UUIDv4 public identifier of the boundary Studio ({@code
 *     tayt_user.studios.public_id})
 */
@Immutable
record StudioPageCursor(Instant createTime, PublicStudioId publicId) {
  static final int MAX_PAGE_TOKEN_LENGTH = 256;
  private static final String CURSOR_PREFIX = "v1|";
  private static final char DELIMITER = '|';
  private static final Base64.Encoder TOKEN_ENCODER = Base64.getUrlEncoder().withoutPadding();
  private static final Base64.Decoder TOKEN_DECODER = Base64.getUrlDecoder();

  static String encode(Instant createTime, PublicStudioId publicId) {
    var payload = CURSOR_PREFIX + createTime + DELIMITER + publicId.value();
    return TOKEN_ENCODER.encodeToString(payload.getBytes(StandardCharsets.UTF_8));
  }

  static Optional<StudioPageCursor> decode(String rawToken) {
    if (rawToken.isEmpty()
        || rawToken.length() > MAX_PAGE_TOKEN_LENGTH
        || ControlCharacters.containsControlChar(rawToken)) {
      return Optional.empty();
    }
    return decodeBase64(rawToken).flatMap(decoded -> parseDecodedPayload(rawToken, decoded));
  }

  static StudioPageResult.Page buildPage(ImmutableList<StudioRecord> fetchedRows, int pageSize) {
    if (fetchedRows.size() <= pageSize) {
      return new StudioPageResult.Page(fetchedRows, Optional.empty());
    }
    var pageRows = fetchedRows.subList(0, pageSize);
    var last = pageRows.getLast();
    var nextToken = encode(last.createTime(), last.publicId());
    return new StudioPageResult.Page(pageRows, Optional.of(nextToken));
  }

  private static Optional<String> decodeBase64(String rawToken) {
    try {
      var decodedBytes = TOKEN_DECODER.decode(rawToken);
      return Optional.of(new String(decodedBytes, StandardCharsets.UTF_8));
    } catch (IllegalArgumentException ex) {
      return Optional.empty();
    }
  }

  private static Optional<StudioPageCursor> parseDecodedPayload(
      String originalToken, String decoded) {
    if (!decoded.startsWith(CURSOR_PREFIX)) {
      return Optional.empty();
    }
    var remainder = decoded.substring(CURSOR_PREFIX.length());
    var separatorIndex = remainder.indexOf(DELIMITER);
    if (separatorIndex <= 0 || separatorIndex == remainder.length() - 1) {
      return Optional.empty();
    }
    var timestampPart = remainder.substring(0, separatorIndex);
    var publicIdPart = remainder.substring(separatorIndex + 1);
    return parsePartsAndVerifyCanonical(originalToken, timestampPart, publicIdPart);
  }

  private static Optional<StudioPageCursor> parsePartsAndVerifyCanonical(
      String originalToken, String timestampPart, String publicIdPart) {
    try {
      var createTime = Instant.parse(timestampPart);
      var publicId = PublicStudioId.parse(publicIdPart);
      if (!StudioDatabaseSupport.isWithinCursorBounds(createTime)
          || !encode(createTime, publicId).equals(originalToken)) {
        return Optional.empty();
      }
      return Optional.of(new StudioPageCursor(createTime, publicId));
    } catch (DateTimeParseException | IllegalArgumentException ex) {
      return Optional.empty();
    }
  }
}
