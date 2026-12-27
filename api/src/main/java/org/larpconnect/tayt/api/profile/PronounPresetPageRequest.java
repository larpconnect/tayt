package org.larpconnect.tayt.api.profile;

import com.google.errorprone.annotations.Immutable;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.OptionalInt;

/**
 * Validated AIP-158 pagination request parameters for {@code GET /api/v1/pronounPresets}, together
 * with opaque URL-safe Base64 offset token encoding/decoding.
 *
 * @param pageSize effective page size in the inclusive range {@code 1..100}
 * @param offset non-negative zero-based starting item offset
 */
@Immutable
public record PronounPresetPageRequest(int pageSize, int offset) {
  /** Default AIP-132 page size when {@code pageSize} is omitted or {@code 0}. */
  public static final int DEFAULT_PAGE_SIZE = 50;

  /** Maximum AIP-132 page size; larger caller values are coerced down to this cap. */
  public static final int MAX_PAGE_SIZE = 100;

  private static final String TOKEN_PREFIX = "offset:";
  private static final Base64.Encoder TOKEN_ENCODER = Base64.getUrlEncoder().withoutPadding();
  private static final Base64.Decoder TOKEN_DECODER = Base64.getUrlDecoder();

  /** Validates page size bounds and non-negative offset. */
  public PronounPresetPageRequest {
    if (pageSize < 1 || pageSize > MAX_PAGE_SIZE) {
      throw new IllegalArgumentException(
          "pageSize must be between 1 and " + MAX_PAGE_SIZE + ": " + pageSize);
    }
    if (offset < 0) {
      throw new IllegalArgumentException("offset must not be negative: " + offset);
    }
  }

  /**
   * Encodes a strictly positive zero-based {@code nextOffset} into an opaque AIP-158 {@code
   * nextPageToken} string.
   */
  public static String encodePageToken(int nextOffset) {
    if (nextOffset <= 0) {
      throw new IllegalArgumentException("nextOffset must be positive: " + nextOffset);
    }
    var raw = TOKEN_PREFIX + nextOffset;
    return TOKEN_ENCODER.encodeToString(raw.getBytes(StandardCharsets.UTF_8));
  }

  static OptionalInt decodePageToken(String token) {
    if (token.isEmpty() || token.length() > ProfileValidationSupport.MAX_PAGE_TOKEN_LENGTH) {
      return OptionalInt.empty();
    }
    final byte[] decodedBytes;
    try {
      decodedBytes = TOKEN_DECODER.decode(token);
    } catch (IllegalArgumentException ex) {
      return OptionalInt.empty();
    }
    return parseDecodedToken(token, new String(decodedBytes, StandardCharsets.UTF_8));
  }

  private static OptionalInt parseDecodedToken(String originalToken, String decoded) {
    if (!decoded.startsWith(TOKEN_PREFIX)) {
      return OptionalInt.empty();
    }
    var digits = decoded.substring(TOKEN_PREFIX.length());
    final int parsed;
    try {
      parsed = Integer.parseInt(digits);
    } catch (NumberFormatException ex) {
      return OptionalInt.empty();
    }
    if (parsed <= 0 || !encodePageToken(parsed).equals(originalToken)) {
      return OptionalInt.empty();
    }
    return OptionalInt.of(parsed);
  }
}
