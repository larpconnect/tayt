package org.larpconnect.tayt.common.crypto;

import java.security.SecureRandom;

/** Generates cryptographically random Base64URL (unpadded) opaque tokens. */
public interface OpaqueTokenGenerator {
  /** Default byte length (256 bits) yielding 43-character unpadded Base64URL tokens. */
  int DEFAULT_TOKEN_BYTES = 32;

  /** Generates a 256-bit random token encoded as unpadded Base64URL. */
  String nextToken();

  /**
   * Generates a random token of {@code byteLength} random bytes encoded as unpadded Base64URL.
   *
   * @throws IllegalArgumentException if {@code byteLength} is not strictly positive
   */
  String nextToken(int byteLength);

  /** Creates an {@link OpaqueTokenGenerator} backed by a default {@link SecureRandom}. */
  static OpaqueTokenGenerator system() {
    return DefaultOpaqueTokenGenerator.system();
  }

  /** Creates an {@link OpaqueTokenGenerator} backed by the given {@link SecureRandom}. */
  static OpaqueTokenGenerator create(SecureRandom secureRandom) {
    return DefaultOpaqueTokenGenerator.create(secureRandom);
  }
}
