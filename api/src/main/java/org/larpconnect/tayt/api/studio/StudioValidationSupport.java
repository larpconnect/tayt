package org.larpconnect.tayt.api.studio;

import static com.google.common.base.Preconditions.checkArgument;

import java.net.URI;
import java.util.Base64;
import java.util.regex.Pattern;
import org.larpconnect.tayt.api.auth.AuthProblemResponse;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioInviteId;
import org.larpconnect.tayt.common.text.BasicEmails;
import org.larpconnect.tayt.common.text.ControlCharacters;
import org.larpconnect.tayt.common.text.MultilineText;

/** Pure validation helpers shared across {@code org.larpconnect.tayt.api.studio} DTOs and APIs. */
public final class StudioValidationSupport {
  static final int MAX_DISPLAY_NAME_LENGTH = 120;
  static final int MAX_DESCRIPTION_LENGTH = 2000;
  static final int MAX_PAGE_TOKEN_LENGTH = 256;
  static final int MAX_INVITE_LABEL_LENGTH = 255;
  static final int INVITE_TOKEN_LENGTH = 43;
  static final int MAX_INSPECT_INVITE_TOKEN_LENGTH = 128;

  static final URI STUDIOS_INSTANCE = URI.create(StudioController.STUDIOS_PATH);
  static final URI STUDIO_INVITES_INSTANCE = URI.create(StudioInviteController.STUDIO_INVITES_PATH);
  static final URI INSPECT_STUDIO_INVITE_INSTANCE =
      URI.create(StudioInviteController.INSPECT_STUDIO_INVITE_PATH);

  private static final String UUID_V4_REGEX =
      "[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}";
  private static final String UUID_V7_REGEX =
      "[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}";
  private static final Pattern UUID_V4_PATTERN = Pattern.compile("^" + UUID_V4_REGEX + "$");
  private static final Pattern UUID_V7_PATTERN = Pattern.compile("^" + UUID_V7_REGEX + "$");
  private static final Pattern STUDIO_NAME_PATTERN =
      Pattern.compile("^studios/" + UUID_V4_REGEX + "$");
  private static final Pattern STUDIO_INVITE_NAME_PATTERN =
      Pattern.compile("^studioInvites/" + UUID_V7_REGEX + "$");
  private static final Pattern INVITE_TOKEN_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{43}$");

  private StudioValidationSupport() {}

  static boolean isCanonicalUuidV4(String raw) {
    return UUID_V4_PATTERN.matcher(raw).matches();
  }

  static boolean isCanonicalUuidV7(String raw) {
    return UUID_V7_PATTERN.matcher(raw).matches();
  }

  static boolean isCanonicalStudioName(String name) {
    return STUDIO_NAME_PATTERN.matcher(name).matches();
  }

  static boolean isCanonicalStudioInviteName(String name) {
    return STUDIO_INVITE_NAME_PATTERN.matcher(name).matches();
  }

  /**
   * Returns {@code true} iff {@code token} is a canonical 43-character unpadded Base64URL encoding
   * of 32 bytes (rejecting non-canonical trailing padding bits).
   */
  public static boolean isCanonicalRawInviteToken(String token) {
    if (!INVITE_TOKEN_PATTERN.matcher(token).matches()) {
      return false;
    }
    try {
      var decoded = Base64.getUrlDecoder().decode(token);
      return Base64.getUrlEncoder().withoutPadding().encodeToString(decoded).equals(token);
    } catch (IllegalArgumentException ex) {
      return false;
    }
  }

  static boolean isValidInspectInviteToken(String token) {
    return !token.isBlank()
        && token.length() <= MAX_INSPECT_INVITE_TOKEN_LENGTH
        && !ControlCharacters.containsControlChar(token);
  }

  static void requireDisplayName(String value) {
    checkArgument(
        !value.isBlank()
            && value.equals(value.strip())
            && value.length() <= MAX_DISPLAY_NAME_LENGTH
            && !ControlCharacters.containsControlChar(value),
        "displayName must be trimmed, non-blank, at most %s chars, without control characters",
        MAX_DISPLAY_NAME_LENGTH);
  }

  static void requireMultilineDescription(String value) {
    checkArgument(
        !value.isBlank()
            && value.length() <= MAX_DESCRIPTION_LENGTH
            && !MultilineText.containsDisallowedControlChar(value),
        "description must be non-blank, at most %s chars, without disallowed control characters",
        MAX_DESCRIPTION_LENGTH);
  }

  static void requireNormalizedEmail(String email) {
    checkArgument(
        email.equals(BasicEmails.normalize(email)) && BasicEmails.isValid(email),
        "Email must be a valid normalized email address");
  }

  static void requireInviteToken(String token) {
    checkArgument(
        isCanonicalRawInviteToken(token),
        "inviteToken must be a canonical %s-character unpadded Base64URL token",
        INVITE_TOKEN_LENGTH);
  }

  static void requireInspectInviteToken(String token) {
    checkArgument(
        isValidInspectInviteToken(token),
        "inviteToken must be non-blank, at most %s chars, without control characters",
        MAX_INSPECT_INVITE_TOKEN_LENGTH);
  }

  static void requireInviteLabel(String label) {
    checkArgument(
        !label.isBlank()
            && label.equals(label.strip())
            && label.length() <= MAX_INVITE_LABEL_LENGTH
            && !ControlCharacters.containsControlChar(label),
        "label must be trimmed, non-blank, at most %s chars, without control characters",
        MAX_INVITE_LABEL_LENGTH);
  }

  static void requireOpaquePageToken(String token) {
    checkArgument(
        isValidOpaquePageToken(token),
        "pageToken must be non-empty, at most %s chars, without whitespace or control characters",
        MAX_PAGE_TOKEN_LENGTH);
  }

  static boolean isValidOpaquePageToken(String token) {
    return !token.isEmpty()
        && token.length() <= MAX_PAGE_TOKEN_LENGTH
        && !ControlCharacters.containsControlChar(token)
        && !containsWhitespace(token);
  }

  static void requireSafeProblemDetail(String detail) {
    checkArgument(
        !detail.isBlank()
            && detail.length() <= AuthProblemResponse.MAX_DETAIL_LENGTH
            && !ControlCharacters.containsControlChar(detail),
        "Problem detail must be non-blank, at most %s chars, without control characters",
        AuthProblemResponse.MAX_DETAIL_LENGTH);
  }

  static URI safeStudioInstance(String rawStudio) {
    if (isCanonicalUuidV4(rawStudio) || StudioAlias.isValid(rawStudio)) {
      return URI.create(StudioController.STUDIOS_PATH + "/" + rawStudio);
    }
    return STUDIOS_INSTANCE;
  }

  static URI revokeInviteInstance(StudioInviteId studioInviteId) {
    return URI.create(
        StudioInviteController.STUDIO_INVITES_PATH + "/" + studioInviteId.value() + ":revoke");
  }

  private static boolean containsWhitespace(String value) {
    return value
        .codePoints()
        .anyMatch(cp -> Character.isWhitespace(cp) || Character.isSpaceChar(cp));
  }
}
