package org.larpconnect.tayt.server.auth;

import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.text.ControlCharacters;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * Pure logic operation validating decoded OIDC ID-token identity claims ({@code nonce}, {@code
 * sub}, {@code email}, strict boolean {@code email_verified = true}), enforcing max lengths and
 * control-character hygiene, and deriving a bounded non-blank display name.
 */
final class OidcClaimsValidator {
  static final int MAX_SUBJECT_LENGTH = 255;
  static final int MAX_EMAIL_LENGTH = 254;
  static final int MAX_DISPLAY_NAME_LENGTH = 200;

  private static final String NONCE_CLAIM = "nonce";
  private static final String EMAIL_CLAIM = "email";
  private static final String EMAIL_VERIFIED_CLAIM = "email_verified";
  private static final String NAME_CLAIM = "name";
  private static final String GIVEN_NAME_CLAIM = "given_name";

  private OidcClaimsValidator() {}

  /**
   * Validates {@code jwt} identity claims against {@code expectedNonce} and maps them to a {@link
   * VerifiedOidcIdentity}.
   */
  static IdTokenVerificationResult validateAndExtract(Jwt jwt, String expectedNonce) {
    if (!matchesNonce(jwt.getClaimAsString(NONCE_CLAIM), expectedNonce)) {
      return new IdTokenVerificationResult.Rejected(
          "ID token nonce did not match expected authentication request");
    }
    var subject = safeBoundedClaim(jwt.getSubject(), MAX_SUBJECT_LENGTH);
    if (subject == null) {
      return new IdTokenVerificationResult.Rejected("ID token is missing valid subject claim");
    }
    var email = normalizeVerifiedEmail(jwt);
    if (email == null) {
      return new IdTokenVerificationResult.Rejected(
          "ID token must include a verified email address");
    }
    var displayName =
        deriveDisplayName(
            jwt.getClaimAsString(NAME_CLAIM), jwt.getClaimAsString(GIVEN_NAME_CLAIM), email);
    return new IdTokenVerificationResult.Verified(
        new VerifiedOidcIdentity(subject, email, displayName));
  }

  static boolean matchesNonce(@Nullable String actualNonce, String expectedNonce) {
    if (actualNonce == null || actualNonce.isBlank() || expectedNonce.isBlank()) {
      return false;
    }
    return TokenDigests.constantTimeEquals(actualNonce, expectedNonce);
  }

  static @Nullable String normalizeVerifiedEmail(Jwt jwt) {
    if (!Boolean.TRUE.equals(jwt.getClaims().get(EMAIL_VERIFIED_CLAIM))) {
      return null;
    }
    var rawEmail = safeBoundedClaim(jwt.getClaimAsString(EMAIL_CLAIM), MAX_EMAIL_LENGTH);
    if (rawEmail == null || !isValidBasicEmail(rawEmail)) {
      return null;
    }
    return rawEmail.toLowerCase(Locale.ROOT);
  }

  static String deriveDisplayName(
      @Nullable String nameClaim, @Nullable String givenNameClaim, String normalizedEmail) {
    var name = safeDisplayNameClaim(nameClaim);
    if (name != null) {
      return name;
    }
    var givenName = safeDisplayNameClaim(givenNameClaim);
    if (givenName != null) {
      return givenName;
    }
    return capLength(deriveDisplayNameFromEmail(normalizedEmail), MAX_DISPLAY_NAME_LENGTH);
  }

  private static String deriveDisplayNameFromEmail(String normalizedEmail) {
    var atIndex = normalizedEmail.indexOf('@');
    if (atIndex > 0) {
      var localPart = normalizedEmail.substring(0, atIndex).trim();
      if (!localPart.isEmpty()) {
        return localPart;
      }
    }
    return normalizedEmail;
  }

  private static @Nullable String safeDisplayNameClaim(@Nullable String value) {
    var trimmed = trimToNull(value);
    if (trimmed == null || ControlCharacters.containsControlChar(trimmed)) {
      return null;
    }
    return capLength(trimmed, MAX_DISPLAY_NAME_LENGTH);
  }

  private static @Nullable String safeBoundedClaim(@Nullable String value, int maxLength) {
    var trimmed = trimToNull(value);
    if (trimmed == null
        || trimmed.length() > maxLength
        || ControlCharacters.containsControlChar(trimmed)) {
      return null;
    }
    return trimmed;
  }

  private static String capLength(String value, int maxLength) {
    if (value.length() <= maxLength) {
      return value;
    }
    var end = Character.isHighSurrogate(value.charAt(maxLength - 1)) ? maxLength - 1 : maxLength;
    return value.substring(0, end);
  }

  private static boolean isValidBasicEmail(String email) {
    if (containsWhitespace(email)) {
      return false;
    }
    var atIndex = email.indexOf('@');
    if (atIndex <= 0 || atIndex != email.lastIndexOf('@')) {
      return false;
    }
    return isValidDomain(email.substring(atIndex + 1));
  }

  private static boolean containsWhitespace(String value) {
    return value.chars().anyMatch(Character::isWhitespace);
  }

  private static boolean isValidDomain(String domain) {
    var dotIndex = domain.indexOf('.');
    return dotIndex > 0 && !domain.endsWith(".") && !domain.contains("..");
  }

  private static @Nullable String trimToNull(@Nullable String value) {
    if (value == null) {
      return null;
    }
    var trimmed = value.trim();
    return trimmed.isEmpty() ? null : trimmed;
  }
}
