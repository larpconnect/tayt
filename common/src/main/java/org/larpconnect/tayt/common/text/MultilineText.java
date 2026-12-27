package org.larpconnect.tayt.common.text;

import java.util.Optional;

/**
 * Normalization and validation helpers for multi-line text values (such as Profile {@code
 * background} bios) that permit normalized {@code \n} line breaks while rejecting all other ASCII
 * C0, DEL, and C1 control characters, Unicode bidirectional control characters, and Unicode
 * line/paragraph separators.
 */
public final class MultilineText {
  private MultilineText() {}

  /**
   * Normalizes {@code \r\n} and standalone {@code \r} line endings in {@code value} to {@code \n},
   * preserving all other characters verbatim.
   */
  public static String normalizeLineEndings(String value) {
    return value.replace("\r\n", "\n").replace('\r', '\n');
  }

  /**
   * Returns {@code true} if {@code value} contains any disallowed control character as defined by
   * {@link ControlCharacters#containsControlCharExceptNewline(String)} (ASCII C0 other than {@code
   * \n}, DEL, C1, Unicode bidirectional controls, or Unicode line/paragraph separators).
   *
   * <p>Un-normalized {@code \r} ({@code U+000D}) characters are reported as disallowed; call {@link
   * #normalizeLineEndings(String)} first when validating raw input.
   */
  public static boolean containsDisallowedControlChar(String value) {
    return ControlCharacters.containsControlCharExceptNewline(value);
  }

  /**
   * Validates that {@code value} contains no disallowed control, bidirectional control, or
   * line/paragraph separator characters other than {@code \n}, delegating detection to {@link
   * ControlCharacters#containsControlCharExceptNewline(String)}.
   *
   * @throws IllegalArgumentException if {@code value} contains a disallowed character
   */
  public static String requireNoDisallowedControlChars(String value) {
    return requireAllowedControlChars(value, containsDisallowedControlChar(value));
  }

  /**
   * Normalizes {@code \r\n} and {@code \r} line endings in {@code value} to {@code \n} and verifies
   * that no disallowed control, bidirectional control, or line/paragraph separator characters
   * remain.
   *
   * @throws IllegalArgumentException if any disallowed character (ASCII C0 other than {@code \n},
   *     DEL, C1, Unicode bidirectional control, or Unicode line/paragraph separator) is present
   *     after line-ending normalization
   */
  public static String normalizeAndValidate(String value) {
    return requireNoDisallowedControlChars(normalizeLineEndings(value));
  }

  /**
   * Normalizes line endings in {@code value} to {@code \n}, rejects disallowed control,
   * bidirectional control, and line/paragraph separator characters prior to trimming, strips
   * leading and trailing whitespace, and enforces {@code maxLength}.
   *
   * @param value raw multi-line text input
   * @param maxLength maximum allowed character length after trimming (must be at least {@code 1})
   * @return trimmed {@code \n}-normalized text, or {@link Optional#empty()} when blank
   * @throws IllegalArgumentException if {@code maxLength < 1}, if {@code value} contains disallowed
   *     control, bidirectional control, or line/paragraph separator characters, or if the trimmed
   *     text exceeds {@code maxLength}
   */
  public static Optional<String> normalizeOptional(String value, int maxLength) {
    var validatedMaxLength = requirePositiveMaxLength(maxLength);
    var normalized = normalizeAndValidate(value);
    return stripAndBoundOptional(normalized, validatedMaxLength);
  }

  private static String requireAllowedControlChars(String value, boolean hasDisallowedControlChar) {
    if (hasDisallowedControlChar) {
      throw new IllegalArgumentException(
          "Multi-line text must not contain control characters other than '\\n'");
    }
    return value;
  }

  private static int requirePositiveMaxLength(int maxLength) {
    if (maxLength < 1) {
      throw new IllegalArgumentException("maxLength must be at least 1, got " + maxLength);
    }
    return maxLength;
  }

  private static Optional<String> stripAndBoundOptional(String value, int maxLength) {
    var stripped = value.strip();
    if (stripped.isEmpty()) {
      return Optional.empty();
    }
    if (stripped.length() > maxLength) {
      throw new IllegalArgumentException(
          "Multi-line text must be at most " + maxLength + " characters");
    }
    return Optional.of(stripped);
  }
}
