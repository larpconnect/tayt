package org.larpconnect.tayt.common.text;

import com.google.errorprone.annotations.Immutable;
import java.util.Locale;
import java.util.function.Predicate;

/**
 * Normalization and basic structural validation helpers for email addresses shared across modules.
 */
@Immutable
public final class BasicEmails {
  /** Maximum permitted length of a basic email address (RFC 5321 path limit). */
  public static final int MAX_LENGTH = 254;

  private BasicEmails() {}

  /**
   * Normalizes a raw email address by stripping leading and trailing Unicode whitespace and folding
   * case using {@link Locale#ROOT}.
   */
  public static String normalize(String raw) {
    return raw.strip().toLowerCase(Locale.ROOT);
  }

  /**
   * Returns {@code true} if {@code email} is non-empty, at most {@value #MAX_LENGTH} characters
   * long, contains no control characters or Unicode whitespace/space characters, has exactly one
   * {@code @} separating a non-empty local part from a domain, and has a domain containing at least
   * one dot with no leading, trailing, or consecutive dots.
   */
  public static boolean isValid(String email) {
    return validateStructureThen(email, BasicEmails::hasAllowedCharacters);
  }

  private static boolean validateStructureThen(String email, Predicate<String> characterCheck) {
    if (email.isEmpty() || email.length() > MAX_LENGTH) {
      return false;
    }
    var atIndex = email.indexOf('@');
    if (atIndex <= 0 || atIndex != email.lastIndexOf('@')) {
      return false;
    }
    var domain = email.substring(atIndex + 1);
    var dotIndex = domain.indexOf('.');
    if (dotIndex <= 0 || domain.endsWith(".") || domain.contains("..")) {
      return false;
    }
    return characterCheck.test(email);
  }

  private static boolean hasAllowedCharacters(String email) {
    return isCleanEmailText(email, ControlCharacters.containsControlChar(email));
  }

  private static boolean isCleanEmailText(String email, boolean containsControlChar) {
    if (containsControlChar) {
      return false;
    }
    return email
        .codePoints()
        .noneMatch(cp -> Character.isWhitespace(cp) || Character.isSpaceChar(cp));
  }
}
