package org.larpconnect.tayt.common.text;

/** Detection helpers for ASCII C0, DEL, and C1 control characters in text values. */
public final class ControlCharacters {
  private static final int FIRST_PRINTABLE_ASCII = 0x20;
  private static final int ASCII_DEL = 0x7F;
  private static final int LAST_C1_CONTROL = 0x9F;

  private ControlCharacters() {}

  /**
   * Returns {@code true} if {@code value} contains any ASCII C0 ({@code U+0000..U+001F}), DEL
   * ({@code U+007F}), or C1 ({@code U+0080..U+009F}) control character.
   */
  public static boolean containsControlChar(String value) {
    return value
        .chars()
        .anyMatch(ch -> ch < FIRST_PRINTABLE_ASCII || (ch >= ASCII_DEL && ch <= LAST_C1_CONTROL));
  }
}
