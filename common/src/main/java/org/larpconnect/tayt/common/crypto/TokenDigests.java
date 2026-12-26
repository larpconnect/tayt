package org.larpconnect.tayt.common.crypto;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.regex.Pattern;

/** SHA-256 hashing, unpadded Base64URL encoding, and RFC 7636 PKCE {@code S256} helpers. */
public final class TokenDigests {
  private static final String SHA_256 = "SHA-256";
  private static final Base64.Encoder BASE64_URL_ENCODER = Base64.getUrlEncoder().withoutPadding();
  private static final Base64.Decoder BASE64_URL_DECODER = Base64.getUrlDecoder();
  private static final Pattern PKCE_VERIFIER_PATTERN =
      Pattern.compile("^[A-Za-z0-9\\-._~]{43,128}$");

  private TokenDigests() {}

  /** Computes the 32-byte SHA-256 digest of the UTF-8 representation of {@code value}. */
  public static byte[] sha256(String value) {
    return sha256(utf8Bytes(value));
  }

  /** Computes the 32-byte SHA-256 digest of {@code value}. */
  public static byte[] sha256(byte[] value) {
    return digest(SHA_256, value);
  }

  /** Computes the SHA-256 digest of {@code value} encoded as unpadded Base64URL. */
  public static String sha256Base64Url(String value) {
    return encodeBase64Url(sha256(value));
  }

  /** Encodes {@code value} using RFC 4648 Base64URL without padding characters. */
  public static String encodeBase64Url(byte[] value) {
    return BASE64_URL_ENCODER.encodeToString(value);
  }

  /** Decodes a Base64URL-encoded string into raw bytes. */
  public static byte[] decodeBase64Url(String encoded) {
    return BASE64_URL_DECODER.decode(encoded);
  }

  /**
   * Computes the RFC 7636 PKCE {@code S256} code challenge for {@code codeVerifier}.
   *
   * @throws IllegalArgumentException if {@code codeVerifier} does not satisfy RFC 7636 syntax
   */
  public static String pkceS256Challenge(String codeVerifier) {
    return sha256Base64Url(validatePkceCodeVerifier(codeVerifier));
  }

  /** Compares two byte arrays in constant time. */
  public static boolean constantTimeEquals(byte[] left, byte[] right) {
    return MessageDigest.isEqual(left, right);
  }

  /** Compares the UTF-8 representations of two strings in constant time. */
  public static boolean constantTimeEquals(String left, String right) {
    return constantTimeEquals(utf8Bytes(left), utf8Bytes(right));
  }

  private static byte[] utf8Bytes(String value) {
    return value.getBytes(StandardCharsets.UTF_8);
  }

  static byte[] digest(String algorithm, byte[] input) {
    try {
      return MessageDigest.getInstance(algorithm).digest(input);
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException(
          "Required JCA digest algorithm unavailable: " + algorithm, ex);
    }
  }

  static String validatePkceCodeVerifier(String codeVerifier) {
    if (!PKCE_VERIFIER_PATTERN.matcher(codeVerifier).matches()) {
      throw new IllegalArgumentException(
          "PKCE code verifier must be 43 to 128 unreserved RFC 7636 characters");
    }
    return codeVerifier;
  }
}
