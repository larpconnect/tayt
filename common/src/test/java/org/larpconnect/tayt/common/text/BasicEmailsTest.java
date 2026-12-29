package org.larpconnect.tayt.common.text;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

final class BasicEmailsTest {
  @Test
  void maxLength_constantDefinition_equals254() {
    assertThat(BasicEmails.MAX_LENGTH).isEqualTo(254);
  }

  @ParameterizedTest
  @MethodSource("normalizationCases")
  void normalize_whitespaceAndMixedCaseInputs_stripsAndLowercasesWithRootLocale(
      String raw, String expected) {
    assertThat(BasicEmails.normalize(raw)).isEqualTo(expected);
  }

  private static Stream<Arguments> normalizationCases() {
    return Stream.of(
        Arguments.of("alice@example.com", "alice@example.com"),
        Arguments.of("  Alice@Example.COM  ", "alice@example.com"),
        Arguments.of("\t\nAlice.Smith+Tag@Sub.Example.ORG\r\n", "alice.smith+tag@sub.example.org"),
        Arguments.of("\u2003Admin@Example.ORG\u2003", "admin@example.org"),
        Arguments.of("I@EXAMPLE.COM", "i@example.com"),
        Arguments.of("", ""),
        Arguments.of("   \u2003\t\n  ", ""));
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "a@b.c",
        "alice@example.com",
        "alice.smith+tag@sub.example.co.uk",
        "user_1-2@domain-1.example.org",
        "MixedCase@Example.COM",
        "ops@a.b.c.example"
      })
  void isValid_wellFormedEmails_returnsTrue(String email) {
    assertThat(BasicEmails.isValid(email)).isTrue();
  }

  @Test
  void isValid_lengthBoundaries_accepts254AndRejects255() {
    var domain = "@example.com";
    var exactMax = "a".repeat(BasicEmails.MAX_LENGTH - domain.length()) + domain;
    var overMax = "a".repeat(BasicEmails.MAX_LENGTH - domain.length() + 1) + domain;

    assertThat(exactMax).hasSize(BasicEmails.MAX_LENGTH);
    assertThat(overMax).hasSize(BasicEmails.MAX_LENGTH + 1);
    assertThat(BasicEmails.isValid(exactMax)).isTrue();
    assertThat(BasicEmails.isValid(overMax)).isFalse();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "plainaddress",
        "@example.com",
        "user@",
        "a@b@example.com",
        "@@",
        "user@@example.com"
      })
  void isValid_emptyOrMalformedAtSign_returnsFalse(String email) {
    assertThat(BasicEmails.isValid(email)).isFalse();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "user@localhost",
        "user@.example.com",
        "user@example.com.",
        "user@example..com",
        "user@.",
        "user@..",
        "user@a..b.example.com"
      })
  void isValid_invalidDomainDotPlacement_returnsFalse(String email) {
    assertThat(BasicEmails.isValid(email)).isFalse();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        " user@example.com",
        "user@example.com ",
        "user name@example.com",
        "user@exa mple.com",
        "\u2003user@example.com",
        "user\u2003@example.com",
        "user@example.com\u2003",
        "user\u3000@example.com"
      })
  void isValid_asciiAndUnicodeWhitespaceChars_returnsFalse(String email) {
    assertThat(BasicEmails.isValid(email)).isFalse();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "\u00A0user@example.com",
        "user\u00A0@example.com",
        "user@exa\u00A0mple.com",
        "user@example.com\u00A0",
        "user\u2007@example.com",
        "user\u202F@example.com"
      })
  void isValid_unicodeNonBreakingSpaceChars_returnsFalse(String email) {
    assertThat(BasicEmails.isValid(email)).isFalse();
  }

  @Test
  void isValid_normalizedEmailWithNonBreakingSpaces_returnsFalse() {
    var normalized = BasicEmails.normalize("\u00A0Alice@Example.COM\u00A0");

    assertThat(normalized).isEqualTo("\u00A0alice@example.com\u00A0");
    assertThat(BasicEmails.isValid(normalized)).isFalse();
  }

  @ParameterizedTest
  @MethodSource("disallowedControlCodePoints")
  void isValid_embeddedControlBidiAndSeparatorChars_returnsFalse(int codePoint) {
    var ch = (char) codePoint;

    assertThat(BasicEmails.isValid("user" + ch + "@example.com"))
        .as("local part with U+%04X", codePoint)
        .isFalse();
    assertThat(BasicEmails.isValid("user@exa" + ch + "mple.com"))
        .as("domain part with U+%04X", codePoint)
        .isFalse();
  }

  private static IntStream disallowedControlCodePoints() {
    return Stream.of(
            IntStream.of(
                0x0000, 0x0009, 0x000A, 0x000D, 0x001F, 0x007F, 0x0080, 0x0085, 0x009F, 0x061C,
                0x200E, 0x200F, 0x2028, 0x2029),
            IntStream.rangeClosed(0x202A, 0x202E),
            IntStream.rangeClosed(0x2066, 0x2069))
        .flatMapToInt(stream -> stream);
  }
}
