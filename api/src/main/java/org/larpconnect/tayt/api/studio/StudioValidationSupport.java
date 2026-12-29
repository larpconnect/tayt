package org.larpconnect.tayt.api.studio;

import java.net.URI;
import java.util.regex.Pattern;
import org.larpconnect.tayt.api.auth.AuthProblemResponse;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.text.BasicEmails;
import org.larpconnect.tayt.common.text.ControlCharacters;
import org.larpconnect.tayt.common.text.MultilineText;

/** Pure validation helpers shared across {@code org.larpconnect.tayt.api.studio} DTOs and APIs. */
final class StudioValidationSupport {
  static final int MAX_DISPLAY_NAME_LENGTH = 120;
  static final int MAX_DESCRIPTION_LENGTH = 2000;
  static final int MAX_PAGE_TOKEN_LENGTH = 256;

  static final URI STUDIOS_INSTANCE = URI.create(StudioController.STUDIOS_PATH);

  private static final String UUID_V4_REGEX =
      "[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}";
  private static final Pattern UUID_V4_PATTERN = Pattern.compile("^" + UUID_V4_REGEX + "$");
  private static final Pattern STUDIO_NAME_PATTERN =
      Pattern.compile("^studios/" + UUID_V4_REGEX + "$");

  private StudioValidationSupport() {}

  static boolean isCanonicalUuidV4(String raw) {
    return UUID_V4_PATTERN.matcher(raw).matches();
  }

  static boolean isCanonicalStudioName(String name) {
    return STUDIO_NAME_PATTERN.matcher(name).matches();
  }

  static void requireDisplayName(String value) {
    if (value.isBlank()
        || !value.equals(value.strip())
        || value.length() > MAX_DISPLAY_NAME_LENGTH
        || ControlCharacters.containsControlChar(value)) {
      throw new IllegalArgumentException(
          "displayName must be trimmed, non-blank, at most "
              + MAX_DISPLAY_NAME_LENGTH
              + " chars, without control characters");
    }
  }

  static void requireMultilineDescription(String value) {
    if (value.isBlank()
        || value.length() > MAX_DESCRIPTION_LENGTH
        || MultilineText.containsDisallowedControlChar(value)) {
      throw new IllegalArgumentException(
          "description must be non-blank, at most "
              + MAX_DESCRIPTION_LENGTH
              + " chars, without disallowed control characters");
    }
  }

  static void requireNormalizedEmail(String email) {
    if (!email.equals(BasicEmails.normalize(email)) || !BasicEmails.isValid(email)) {
      throw new IllegalArgumentException("ownerEmail must be a valid normalized email address");
    }
  }

  static void requireOpaquePageToken(String token) {
    if (!isValidOpaquePageToken(token)) {
      throw new IllegalArgumentException(
          "pageToken must be non-empty, at most "
              + MAX_PAGE_TOKEN_LENGTH
              + " chars, without whitespace or control characters");
    }
  }

  static boolean isValidOpaquePageToken(String token) {
    return !token.isEmpty()
        && token.length() <= MAX_PAGE_TOKEN_LENGTH
        && !ControlCharacters.containsControlChar(token)
        && !containsWhitespace(token);
  }

  static void requireSafeProblemDetail(String detail) {
    if (detail.isBlank()
        || detail.length() > AuthProblemResponse.MAX_DETAIL_LENGTH
        || ControlCharacters.containsControlChar(detail)) {
      throw new IllegalArgumentException(
          "Problem detail must be non-blank, at most "
              + AuthProblemResponse.MAX_DETAIL_LENGTH
              + " chars, without control characters");
    }
  }

  static URI safeStudioInstance(String rawStudio) {
    if (isCanonicalUuidV4(rawStudio) || StudioAlias.isValid(rawStudio)) {
      return URI.create(StudioController.STUDIOS_PATH + "/" + rawStudio);
    }
    return STUDIOS_INSTANCE;
  }

  private static boolean containsWhitespace(String value) {
    return value
        .codePoints()
        .anyMatch(cp -> Character.isWhitespace(cp) || Character.isSpaceChar(cp));
  }
}
