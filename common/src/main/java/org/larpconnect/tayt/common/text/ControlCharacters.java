package org.larpconnect.tayt.common.text;

import com.google.common.base.CharMatcher;

/**
 * Detection helpers for disallowed control, Unicode bidirectional control, and Unicode
 * line/paragraph separator characters in text values.
 */
public final class ControlCharacters {
  private static final char FIRST_C0_CONTROL = 0x0000;
  private static final char LAST_C0_CONTROL = 0x001F;
  private static final char ASCII_DEL = 0x007F;
  private static final char LAST_C1_CONTROL = 0x009F;
  private static final char ARABIC_LETTER_MARK = 0x061C;
  private static final char LEFT_TO_RIGHT_MARK = 0x200E;
  private static final char RIGHT_TO_LEFT_MARK = 0x200F;
  private static final char LINE_SEPARATOR = 0x2028;
  private static final char PARAGRAPH_SEPARATOR = 0x2029;
  private static final char LEFT_TO_RIGHT_EMBEDDING = 0x202A;
  private static final char RIGHT_TO_LEFT_OVERRIDE = 0x202E;
  private static final char LEFT_TO_RIGHT_ISOLATE = 0x2066;
  private static final char POP_DIRECTIONAL_ISOLATE = 0x2069;

  private static final CharMatcher DISALLOWED_CONTROL_CHARS =
      CharMatcher.inRange(FIRST_C0_CONTROL, LAST_C0_CONTROL)
          .or(CharMatcher.inRange(ASCII_DEL, LAST_C1_CONTROL))
          .or(CharMatcher.is(ARABIC_LETTER_MARK))
          .or(CharMatcher.inRange(LEFT_TO_RIGHT_MARK, RIGHT_TO_LEFT_MARK))
          .or(CharMatcher.inRange(LINE_SEPARATOR, PARAGRAPH_SEPARATOR))
          .or(CharMatcher.inRange(LEFT_TO_RIGHT_EMBEDDING, RIGHT_TO_LEFT_OVERRIDE))
          .or(CharMatcher.inRange(LEFT_TO_RIGHT_ISOLATE, POP_DIRECTIONAL_ISOLATE))
          .precomputed();

  private static final CharMatcher DISALLOWED_MULTILINE_CONTROL_CHARS =
      DISALLOWED_CONTROL_CHARS.and(CharMatcher.isNot('\n')).precomputed();

  private ControlCharacters() {}

  /**
   * Returns {@code true} if {@code value} contains any ASCII C0 ({@code U+0000..U+001F}), DEL
   * ({@code U+007F}), or C1 ({@code U+0080..U+009F}) control character, any Unicode bidirectional
   * control character ({@code U+061C}, {@code U+200E..U+200F}, {@code U+202A..U+202E}, {@code
   * U+2066..U+2069}), or any Unicode line/paragraph separator ({@code U+2028}, {@code U+2029}).
   */
  public static boolean containsControlChar(String value) {
    return DISALLOWED_CONTROL_CHARS.matchesAnyOf(value);
  }

  /**
   * Returns {@code true} if {@code value} contains any disallowed control, bidirectional control,
   * or line/paragraph separator character other than line feed ({@code \n}, {@code U+000A}).
   *
   * <p>Specifically rejects ASCII C0 controls other than {@code \n}, DEL ({@code U+007F}), C1
   * controls ({@code U+0080..U+009F}), Unicode bidirectional controls ({@code U+061C}, {@code
   * U+200E..U+200F}, {@code U+202A..U+202E}, {@code U+2066..U+2069}), and Unicode line/paragraph
   * separators ({@code U+2028}, {@code U+2029}).
   */
  public static boolean containsControlCharExceptNewline(String value) {
    return DISALLOWED_MULTILINE_CONTROL_CHARS.matchesAnyOf(value);
  }
}
