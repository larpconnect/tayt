package org.larpconnect.tayt.common.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.security.SecureRandom;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

final class OpaqueTokenGeneratorTest {
  @Test
  void systemGenerator_defaultByteLength_produces43CharUnpaddedBase64UrlTokensValidForPkce() {
    var generator = OpaqueTokenGenerator.system();

    var first = generator.nextToken();
    var second = generator.nextToken();

    assertThat(first).hasSize(43).doesNotContain("=").matches("^[A-Za-z0-9_-]{43}$");
    assertThat(second).hasSize(43).isNotEqualTo(first);
    assertThat(TokenDigests.decodeBase64Url(first))
        .hasSize(OpaqueTokenGenerator.DEFAULT_TOKEN_BYTES);
    assertThat(TokenDigests.pkceS256Challenge(first)).hasSize(43).doesNotContain("=");
  }

  @Test
  void nextToken_customSecureRandom_encodesDeterministicBytesAsBase64Url() {
    var bytes = new byte[] {(byte) 0xfb, (byte) 0xff, (byte) 0xfe, 0x01};
    var generator = OpaqueTokenGenerator.create(new FixedBytesSecureRandom(bytes));

    var token = generator.nextToken(4);

    assertThat(token).isEqualTo("-__-AQ");
    assertThat(TokenDigests.decodeBase64Url(token)).containsExactly(bytes);
  }

  @ParameterizedTest
  @ValueSource(ints = {0, -1, -32})
  void nextToken_nonPositiveByteLength_throwsIllegalArgumentException(int invalidLength) {
    var generator = OpaqueTokenGenerator.system();

    assertThatThrownBy(() -> generator.nextToken(invalidLength))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("positive");
  }

  private static final class FixedBytesSecureRandom extends SecureRandom {
    private static final long serialVersionUID = 1L;
    private final byte[] source;

    private FixedBytesSecureRandom(byte[] source) {
      this.source = source.clone();
    }

    @Override
    public void nextBytes(byte[] bytes) {
      System.arraycopy(source, 0, bytes, 0, bytes.length);
    }
  }
}
