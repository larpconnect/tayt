package org.larpconnect.tayt.common.crypto;

import java.security.SecureRandom;

/** Default {@link OpaqueTokenGenerator} producing unpadded Base64URL random tokens. */
final class DefaultOpaqueTokenGenerator implements OpaqueTokenGenerator {
  private final SecureRandom secureRandom;

  private DefaultOpaqueTokenGenerator(SecureRandom secureRandom) {
    this.secureRandom = secureRandom;
  }

  static DefaultOpaqueTokenGenerator system() {
    return create(createSecureRandom());
  }

  static DefaultOpaqueTokenGenerator create(SecureRandom secureRandom) {
    return new DefaultOpaqueTokenGenerator(secureRandom);
  }

  private static SecureRandom createSecureRandom() {
    return new SecureRandom();
  }

  @Override
  public String nextToken() {
    return nextToken(DEFAULT_TOKEN_BYTES);
  }

  @Override
  public String nextToken(int byteLength) {
    var validatedLength = validateByteLength(byteLength);
    var bytes = readRandomBytes(validatedLength);
    return TokenDigests.encodeBase64Url(bytes);
  }

  private static int validateByteLength(int byteLength) {
    if (byteLength <= 0) {
      throw new IllegalArgumentException("Token byte length must be positive: " + byteLength);
    }
    return byteLength;
  }

  private byte[] readRandomBytes(int byteLength) {
    var bytes = new byte[byteLength];
    secureRandom.nextBytes(bytes);
    return bytes;
  }
}
