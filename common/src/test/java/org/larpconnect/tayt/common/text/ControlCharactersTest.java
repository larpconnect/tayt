package org.larpconnect.tayt.common.text;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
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
}
