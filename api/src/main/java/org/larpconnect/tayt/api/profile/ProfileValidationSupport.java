package org.larpconnect.tayt.api.profile;

import java.net.URI;
import java.util.regex.Pattern;
import org.larpconnect.tayt.api.auth.AuthProblemResponse;
import org.larpconnect.tayt.common.text.ControlCharacters;
import org.larpconnect.tayt.common.text.MultilineText;

/** Pure validation helpers shared across {@code org.larpconnect.tayt.api.profile} DTOs and APIs. */
final class ProfileValidationSupport {
  static final int MAX_DISPLAY_NAME_LENGTH = 200;
  static final int MAX_PRONOUNS_LENGTH = 100;
  static final int MAX_BACKGROUND_LENGTH = 2000;
  static final int MAX_UPDATE_MASK_LENGTH = 256;
  static final int MAX_PAGE_TOKEN_LENGTH = 256;

  static final URI PROFILE_FALLBACK_INSTANCE = URI.create("/api/v1/users/profile");
  static final URI ONBOARDING_FALLBACK_INSTANCE = URI.create("/api/v1/users:completeOnboarding");
  static final URI PRONOUN_PRESETS_INSTANCE = URI.create("/api/v1/pronounPresets");

  private static final String UUID_V4_REGEX =
      "[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}";
  private static final String UUID_V7_REGEX =
      "[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}";

  private static final Pattern UUID_V4_PATTERN = Pattern.compile("^" + UUID_V4_REGEX + "$");
  private static final Pattern UUID_V7_PATTERN = Pattern.compile("^" + UUID_V7_REGEX + "$");
  private static final Pattern PROFILE_NAME_PATTERN =
      Pattern.compile("^users/" + UUID_V4_REGEX + "/profile$");
  private static final Pattern PRONOUN_PRESET_NAME_PATTERN =
      Pattern.compile("^pronounPresets/" + UUID_V7_REGEX + "$");

  private ProfileValidationSupport() {}

  static boolean isCanonicalUuidV4(String raw) {
    return UUID_V4_PATTERN.matcher(raw).matches();
  }

  static boolean isCanonicalUuidV7(String raw) {
    return UUID_V7_PATTERN.matcher(raw).matches();
  }

  static boolean isCanonicalProfileName(String name) {
    return PROFILE_NAME_PATTERN.matcher(name).matches();
  }

  static boolean isCanonicalPronounPresetName(String name) {
    return PRONOUN_PRESET_NAME_PATTERN.matcher(name).matches();
  }

  static void requireSingleLineText(String fieldName, String value, int maxLength) {
    if (value.isBlank()
        || value.length() > maxLength
        || ControlCharacters.containsControlChar(value)) {
      throw new IllegalArgumentException(
          fieldName
              + " must be non-blank, at most "
              + maxLength
              + " chars, without control characters");
    }
  }

  static void requireMultilineBackground(String value) {
    if (value.isBlank()
        || value.length() > MAX_BACKGROUND_LENGTH
        || MultilineText.containsDisallowedControlChar(value)) {
      throw new IllegalArgumentException(
          "background must be non-blank, at most "
              + MAX_BACKGROUND_LENGTH
              + " chars, without disallowed control characters");
    }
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

  static URI safeProfileInstance(String rawUser) {
    if ("me".equals(rawUser) || isCanonicalUuidV4(rawUser)) {
      return URI.create("/api/v1/users/" + rawUser + "/profile");
    }
    return PROFILE_FALLBACK_INSTANCE;
  }

  static URI safeOnboardingInstance(String rawUser) {
    if ("me".equals(rawUser) || isCanonicalUuidV4(rawUser)) {
      return URI.create("/api/v1/users/" + rawUser + ":completeOnboarding");
    }
    return ONBOARDING_FALLBACK_INSTANCE;
  }

  static URI safePronounPresetInstance(String rawPresetId) {
    if (isCanonicalUuidV7(rawPresetId)) {
      return URI.create("/api/v1/pronounPresets/" + rawPresetId);
    }
    return PRONOUN_PRESETS_INSTANCE;
  }
}
