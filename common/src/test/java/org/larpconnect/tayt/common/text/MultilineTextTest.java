package org.larpconnect.tayt.common.text;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

final class MultilineTextTest {
  private static final int PROFILE_BACKGROUND_MAX_LENGTH = 2000;

  @ParameterizedTest
  @MethodSource("lineEndingCases")
  void normalizeLineEndings_variousLineEndings_normalizesToLineFeed(String raw, String expected) {
    assertThat(MultilineText.normalizeLineEndings(raw)).isEqualTo(expected);
  }

  private static Stream<Arguments> lineEndingCases() {
    return Stream.of(
        Arguments.of("", ""),
        Arguments.of("Single line bio.", "Single line bio."),
        Arguments.of("Line one\nLine two", "Line one\nLine two"),
        Arguments.of("Line one\r\nLine two", "Line one\nLine two"),
        Arguments.of("Line one\rLine two", "Line one\nLine two"),
        Arguments.of("Para one\r\n\r\nPara two", "Para one\n\nPara two"),
        Arguments.of("Para one\r\rPara two", "Para one\n\nPara two"),
        Arguments.of("Para one\n\rPara two", "Para one\n\nPara two"),
        Arguments.of("Para one\r\r\nPara two", "Para one\n\nPara two"),
        Arguments.of("\r\nline1\rline2\nline3\r\n", "\nline1\nline2\nline3\n"),
        Arguments.of("café\r\n日本語\r🎉", "café\n日本語\n🎉"));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        " ",
        "~",
        "\n",
        "Parlor & Nordic larp.\nHappy to NPC.",
        "Paragraph one.\n\nParagraph two.",
        "\u00A0",
        "café\n日本語\n🎉"
      })
  void containsDisallowedControlChar_cleanMultilineText_returnsFalse(String value) {
    assertThat(MultilineText.containsDisallowedControlChar(value)).isFalse();
  }

  @Test
  void containsDisallowedControlChar_allPrintableAsciiAndNewline_returnsFalse() {
    var allowed = new StringBuilder().append('\n');
    for (var ch = 0x20; ch <= 0x7E; ch++) {
      allowed.append((char) ch);
    }

    assertThat(MultilineText.containsDisallowedControlChar(allowed.toString())).isFalse();
  }

  @Test
  void containsDisallowedControlChar_everyC0DelAndC1ControlChar_allowsOnlyNewline() {
    IntStream.rangeClosed(0x00, 0x1F)
        .forEach(codePoint ->
            assertThat(
                    MultilineText.containsDisallowedControlChar(String.valueOf((char) codePoint)))
                .as("C0 control U+%04X", codePoint)
                .isEqualTo(codePoint != '\n'));
    IntStream.rangeClosed(0x7F, 0x9F)
        .forEach(codePoint ->
            assertThat(
                    MultilineText.containsDisallowedControlChar(String.valueOf((char) codePoint)))
                .as("DEL/C1 control U+%04X", codePoint)
                .isTrue());
  }

  @Test
  void requireNoDisallowedControlChars_cleanText_returnsInput() {
    var clean = "First paragraph.\n\nSecond paragraph.\u00A0🎉";

    assertThat(MultilineText.requireNoDisallowedControlChars("")).isEmpty();
    assertThat(MultilineText.requireNoDisallowedControlChars(clean)).isEqualTo(clean);
  }

  @Test
  void requireNoDisallowedControlChars_disallowedControlChars_throwsIllegalArgumentException() {
    IntStream.rangeClosed(0x00, 0x1F)
        .filter(codePoint -> codePoint != '\n')
        .forEach(codePoint ->
            assertThatThrownBy(() ->
                    MultilineText.requireNoDisallowedControlChars(
                        "prefix" + (char) codePoint + "suffix"))
                .as("C0 control U+%04X", codePoint)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("control characters"));

    IntStream.rangeClosed(0x7F, 0x9F)
        .forEach(codePoint ->
            assertThatThrownBy(() ->
                    MultilineText.requireNoDisallowedControlChars(String.valueOf((char) codePoint)))
                .as("DEL/C1 control U+%04X", codePoint)
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("control characters"));
  }

  @Test
  void normalizeAndValidate_validMultilineText_normalizesWithoutTrimming() {
    var raw = "  Line one\r\n\r\nLine two\rLine three  \r\n";

    assertThat(MultilineText.normalizeAndValidate(raw))
        .isEqualTo("  Line one\n\nLine two\nLine three  \n");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "\u0000",
        "line1\r\n\u0000line2",
        "line1\r\nline2\t",
        "line1\r\u001F",
        "line1\r\n\u007F",
        "line1\r\n\u0080",
        "line1\r\n\u0085",
        "line1\r\n\u009F"
      })
  void normalizeAndValidate_disallowedControlChar_throwsIllegalArgumentException(String value) {
    assertThatThrownBy(() -> MultilineText.normalizeAndValidate(value))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("control characters");
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "   ", "\n", "\n\n", " \r\n \r \n ", "\u2003"})
  void normalizeOptional_blankInputsWithoutDisallowedControls_returnsEmpty(String value) {
    assertThat(MultilineText.normalizeOptional(value, PROFILE_BACKGROUND_MAX_LENGTH)).isEmpty();
  }

  @Test
  void normalizeOptional_validMultilineInputs_normalizesTrimsAndPreservesParagraphs() {
    var raw = "  Parlor & Nordic larp.\r\n\r\nHappy to NPC.\rLet's play!  \r\n";

    assertThat(MultilineText.normalizeOptional(raw, PROFILE_BACKGROUND_MAX_LENGTH))
        .contains("Parlor & Nordic larp.\n\nHappy to NPC.\nLet's play!");
    assertThat(MultilineText.normalizeOptional(" \u00A0bio\u00A0 ", 20))
        .contains("\u00A0bio\u00A0");
  }

  @Test
  void normalizeOptional_exactMaxLengthAfterNormalizationAndTrim_returnsNormalizedValue() {
    var maxLine = "a".repeat(PROFILE_BACKGROUND_MAX_LENGTH - 2) + "\r\nb";
    var padded = "  " + maxLine + "\r\n";

    var result = MultilineText.normalizeOptional(padded, PROFILE_BACKGROUND_MAX_LENGTH);

    assertThat(result).isPresent();
    assertThat(result.orElseThrow()).hasSize(PROFILE_BACKGROUND_MAX_LENGTH);
    assertThat(result.orElseThrow()).endsWith("\nb");
  }

  @Test
  void normalizeOptional_exceedingMaxLength_throwsIllegalArgumentException() {
    var tooLong = "a".repeat(PROFILE_BACKGROUND_MAX_LENGTH) + "\r\nb";

    assertThatThrownBy(
            () -> MultilineText.normalizeOptional(tooLong, PROFILE_BACKGROUND_MAX_LENGTH))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("Multi-line text must be at most 2000 characters");
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "\t",
        "  \t  ",
        "\u0000",
        " \u0000 ",
        "bio\u0000text",
        "bio\ttext",
        "bio\u001Ftext",
        "bio\u007Ftext",
        "bio\u0080text",
        "bio\u0085text",
        "bio\u009Ftext"
      })
  void normalizeOptional_disallowedControlCharsBeforeTrim_throwsIllegalArgumentException(
      String value) {
    assertThatThrownBy(() -> MultilineText.normalizeOptional(value, PROFILE_BACKGROUND_MAX_LENGTH))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("control characters");
  }

  @ParameterizedTest
  @ValueSource(ints = {0, -1, Integer.MIN_VALUE})
  void normalizeOptional_nonPositiveMaxLength_throwsIllegalArgumentException(int maxLength) {
    assertThatThrownBy(() -> MultilineText.normalizeOptional("Valid bio", maxLength))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("maxLength must be at least 1, got " + maxLength);
  }

  @ParameterizedTest
  @MethodSource("disallowedUnicodeCodePoints")
  void containsDisallowedControlChar_unicodeBidiAndSeparatorChars_returnsTrue(int codePoint) {
    var ch = (char) codePoint;

    assertThat(MultilineText.containsDisallowedControlChar(String.valueOf(ch)))
        .as("standalone U+%04X", codePoint)
        .isTrue();
    assertThat(MultilineText.containsDisallowedControlChar("line1\n" + ch + "line2"))
        .as("embedded U+%04X", codePoint)
        .isTrue();
  }

  @ParameterizedTest
  @MethodSource("adjacentAllowedUnicodeCodePoints")
  void containsDisallowedControlChar_adjacentAllowedUnicodeChars_returnsFalse(int codePoint) {
    var ch = (char) codePoint;

    assertThat(MultilineText.containsDisallowedControlChar("line1\n" + ch + "line2"))
        .as("allowed U+%04X", codePoint)
        .isFalse();
  }

  @ParameterizedTest
  @MethodSource("disallowedUnicodeCodePoints")
  void requireNoDisallowedControlChars_unicodeBidiAndSeparatorChars_throwsIllegalArgumentException(
      int codePoint) {
    var input = "prefix" + (char) codePoint + "suffix";

    assertThatThrownBy(() -> MultilineText.requireNoDisallowedControlChars(input))
        .as("U+%04X", codePoint)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("control characters");
  }

  @ParameterizedTest
  @MethodSource("disallowedUnicodeCodePoints")
  void normalizeAndValidate_unicodeBidiAndSeparatorChars_throwsIllegalArgumentException(
      int codePoint) {
    var input = "line1\r\n" + (char) codePoint + "line2";

    assertThatThrownBy(() -> MultilineText.normalizeAndValidate(input))
        .as("U+%04X", codePoint)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("control characters");
  }

  @ParameterizedTest
  @MethodSource("disallowedUnicodeCodePoints")
  void normalizeOptional_unicodeBidiAndSeparatorCharsBeforeTrim_throwsIllegalArgumentException(
      int codePoint) {
    var ch = (char) codePoint;
    var padded = " " + ch + " ";
    var embedded = "bio\r\n" + ch + "text";

    assertThatThrownBy(() -> MultilineText.normalizeOptional(padded, PROFILE_BACKGROUND_MAX_LENGTH))
        .as("whitespace-padded U+%04X", codePoint)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("control characters");
    assertThatThrownBy(
            () -> MultilineText.normalizeOptional(embedded, PROFILE_BACKGROUND_MAX_LENGTH))
        .as("embedded U+%04X", codePoint)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("control characters");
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
