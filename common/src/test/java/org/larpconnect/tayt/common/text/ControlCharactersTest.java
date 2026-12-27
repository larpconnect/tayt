package org.larpconnect.tayt.common.text;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

final class ControlCharactersTest {
  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        " ",
        "~",
        "Alice Example",
        "user@example.com",
        "\u00A0",
        "café 日本語",
        "🎉 emoji"
      })
  void containsControlChar_cleanText_returnsFalse(String value) {
    assertThat(ControlCharacters.containsControlChar(value)).isFalse();
  }

  @Test
  void containsControlChar_allPrintableAscii_returnsFalse() {
    var printable = new StringBuilder();
    for (var ch = 0x20; ch <= 0x7E; ch++) {
      printable.append((char) ch);
    }

    assertThat(ControlCharacters.containsControlChar(printable.toString())).isFalse();
  }

  @Test
  void containsControlChar_everyAsciiC0ControlChar_returnsTrue() {
    IntStream.rangeClosed(0x00, 0x1F)
        .forEach(codePoint ->
            assertThat(ControlCharacters.containsControlChar(String.valueOf((char) codePoint)))
                .as("C0 control U+%04X", codePoint)
                .isTrue());
  }

  @Test
  void containsControlChar_asciiDelAndEveryC1ControlChar_returnsTrue() {
    IntStream.rangeClosed(0x7F, 0x9F)
        .forEach(codePoint ->
            assertThat(ControlCharacters.containsControlChar(String.valueOf((char) codePoint)))
                .as("DEL/C1 control U+%04X", codePoint)
                .isTrue());
  }

  @ParameterizedTest
  @MethodSource("disallowedUnicodeCodePoints")
  void containsControlChar_unicodeBidiAndSeparatorChars_returnsTrue(int codePoint) {
    var ch = (char) codePoint;

    assertThat(ControlCharacters.containsControlChar(String.valueOf(ch)))
        .as("standalone U+%04X", codePoint)
        .isTrue();
    assertThat(ControlCharacters.containsControlChar("prefix" + ch + "suffix"))
        .as("embedded U+%04X", codePoint)
        .isTrue();
  }

  @ParameterizedTest
  @MethodSource("adjacentAllowedUnicodeCodePoints")
  void containsControlChar_adjacentAllowedUnicodeChars_returnsFalse(int codePoint) {
    var ch = (char) codePoint;

    assertThat(ControlCharacters.containsControlChar(String.valueOf(ch)))
        .as("standalone allowed U+%04X", codePoint)
        .isFalse();
    assertThat(ControlCharacters.containsControlChar("prefix" + ch + "suffix"))
        .as("embedded allowed U+%04X", codePoint)
        .isFalse();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "\u0000prefix",
        "mid\tdle",
        "line\nbreak",
        "carriage\rreturn",
        "suffix\u001F",
        "del\u007Fchar",
        "c1-start\u0080",
        "c1-nel\u0085text",
        "c1-end\u009F"
      })
  void containsControlChar_embeddedControlCharacters_returnsTrue(String value) {
    assertThat(ControlCharacters.containsControlChar(value)).isTrue();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        " ",
        "~",
        "\n",
        "line1\nline2",
        "paragraph one\n\nparagraph two",
        "\u00A0",
        "café\n日本語",
        "🎉\nemoji"
      })
  void containsControlCharExceptNewline_cleanAndMultilineText_returnsFalse(String value) {
    assertThat(ControlCharacters.containsControlCharExceptNewline(value)).isFalse();
  }

  @Test
  void containsControlCharExceptNewline_allPrintableAsciiAndNewline_returnsFalse() {
    var allowed = new StringBuilder().append('\n');
    for (var ch = 0x20; ch <= 0x7E; ch++) {
      allowed.append((char) ch);
    }

    assertThat(ControlCharacters.containsControlCharExceptNewline(allowed.toString())).isFalse();
  }

  @Test
  void containsControlCharExceptNewline_everyAsciiC0ControlChar_allowsOnlyNewline() {
    IntStream.rangeClosed(0x00, 0x1F)
        .forEach(codePoint -> {
          var expected = codePoint != '\n';
          assertThat(
                  ControlCharacters.containsControlCharExceptNewline(
                      String.valueOf((char) codePoint)))
              .as("C0 control U+%04X", codePoint)
              .isEqualTo(expected);
        });
  }

  @Test
  void containsControlCharExceptNewline_asciiDelAndEveryC1ControlChar_returnsTrue() {
    IntStream.rangeClosed(0x7F, 0x9F)
        .forEach(codePoint ->
            assertThat(
                    ControlCharacters.containsControlCharExceptNewline(
                        String.valueOf((char) codePoint)))
                .as("DEL/C1 control U+%04X", codePoint)
                .isTrue());
  }

  @ParameterizedTest
  @MethodSource("disallowedUnicodeCodePoints")
  void containsControlCharExceptNewline_unicodeBidiAndSeparatorChars_returnsTrue(int codePoint) {
    var ch = (char) codePoint;

    assertThat(ControlCharacters.containsControlCharExceptNewline(String.valueOf(ch)))
        .as("standalone U+%04X", codePoint)
        .isTrue();
    assertThat(ControlCharacters.containsControlCharExceptNewline("line1\n" + ch + "line2"))
        .as("embedded multiline U+%04X", codePoint)
        .isTrue();
  }

  @ParameterizedTest
  @MethodSource("adjacentAllowedUnicodeCodePoints")
  void containsControlCharExceptNewline_adjacentAllowedUnicodeChars_returnsFalse(int codePoint) {
    var ch = (char) codePoint;

    assertThat(ControlCharacters.containsControlCharExceptNewline("line1\n" + ch + "line2"))
        .as("allowed multiline U+%04X", codePoint)
        .isFalse();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "\u0000prefix",
        "mid\tdle",
        "carriage\rreturn",
        "windows\r\nline",
        "suffix\u001F",
        "del\u007Fchar",
        "c1-start\u0080",
        "c1-nel\u0085text",
        "c1-end\u009F"
      })
  void containsControlCharExceptNewline_embeddedDisallowedControlChars_returnsTrue(String value) {
    assertThat(ControlCharacters.containsControlCharExceptNewline(value)).isTrue();
  }

  private static IntStream disallowedUnicodeCodePoints() {
    return Stream.of(
            IntStream.of(0x061C, 0x200E, 0x200F, 0x2028, 0x2029),
            IntStream.rangeClosed(0x202A, 0x202E),
            IntStream.rangeClosed(0x2066, 0x2069))
        .flatMapToInt(stream -> stream);
  }

  private static IntStream adjacentAllowedUnicodeCodePoints() {
    return IntStream.of(0x061B, 0x061D, 0x200D, 0x2010, 0x2027, 0x202F, 0x2065, 0x206A);
  }
}
