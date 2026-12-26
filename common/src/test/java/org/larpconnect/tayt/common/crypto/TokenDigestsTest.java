package org.larpconnect.tayt.common.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HexFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

final class TokenDigestsTest {
  @Test
  void sha256_knownNistInputs_matchesExpectedTestVectors() {
    var hex = HexFormat.of();

    assertThat(hex.formatHex(TokenDigests.sha256("")))
        .isEqualTo("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855");
    assertThat(hex.formatHex(TokenDigests.sha256("abc")))
        .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    assertThat(TokenDigests.sha256(new byte[0])).hasSize(32);
  }

  @Test
  void encodeAndDecodeBase64Url_arbitraryBytes_roundTripsWithoutPadding() {
    var raw = new byte[] {(byte) 0xff, (byte) 0xef, 0x00, 0x01, 0x02};

    var encoded = TokenDigests.encodeBase64Url(raw);

    assertThat(encoded).doesNotContain("=").doesNotContain("+").doesNotContain("/");
    assertThat(TokenDigests.decodeBase64Url(encoded)).containsExactly(raw);
  }

  @Test
  void pkceS256Challenge_rfc7636Vector_matchesExpectedChallenge() {
    var verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
    var expectedChallenge = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";

    assertThat(TokenDigests.pkceS256Challenge(verifier)).isEqualTo(expectedChallenge);
    assertThat(TokenDigests.sha256Base64Url(verifier)).isEqualTo(expectedChallenge);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "too-short-42-characters-0123456789abcdefgh",
        "invalid+char-0123456789abcdefghijklmnopqrstuvwxyz",
        "invalid/char-0123456789abcdefghijklmnopqrstuvwxyz",
        "invalid=char-0123456789abcdefghijklmnopqrstuvwxyz",
        "invalid space0123456789abcdefghijklmnopqrstuvwxyz"
      })
  void pkceS256Challenge_invalidVerifier_throwsIllegalArgumentException(String invalidVerifier) {
    assertThatThrownBy(() -> TokenDigests.pkceS256Challenge(invalidVerifier))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("RFC 7636");
  }

  @Test
  void pkceS256Challenge_boundaryLengths_accepts128CharsAndRejects129Chars() {
    var maxVerifier = "a".repeat(128);
    var tooLongVerifier = "a".repeat(129);

    assertThat(TokenDigests.pkceS256Challenge(maxVerifier)).hasSize(43);
    assertThatThrownBy(() -> TokenDigests.pkceS256Challenge(tooLongVerifier))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void constantTimeEquals_matchingAndDifferentInputs_returnsExpectedResult() {
    assertThat(TokenDigests.constantTimeEquals("alpha", "alpha")).isTrue();
    assertThat(TokenDigests.constantTimeEquals("alpha", "beta")).isFalse();
    assertThat(TokenDigests.constantTimeEquals(new byte[] {1, 2}, new byte[] {1, 2})).isTrue();
    assertThat(TokenDigests.constantTimeEquals(new byte[] {1, 2}, new byte[] {1, 3})).isFalse();
  }

  @Test
  void digest_unavailableAlgorithm_throwsIllegalStateException() {
    assertThatThrownBy(() -> TokenDigests.digest("NO-SUCH-ALGORITHM", new byte[0]))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("NO-SUCH-ALGORITHM");
  }
}
