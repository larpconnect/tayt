package org.larpconnect.tayt.database.auth;

import com.google.errorprone.annotations.Immutable;
import java.time.Instant;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.EntityId;

/**
 * Immutable request carrying verified OIDC identity attributes and hashed session metadata for
 * atomic TX 2 user resolution/provisioning and session creation.
 *
 * @param providerId internal UUIDv7 OIDC provider identifier
 * @param subject immutable upstream OIDC subject ({@code sub} claim)
 * @param email normalized lowercase verified email address
 * @param displayName non-blank User display name
 * @param sessionTokenHashBase64Url unpadded Base64URL encoding of the 32-byte SHA-256 session token
 *     digest
 * @param createdAt timestamp recorded on newly created rows and the session
 * @param sessionExpiresAt session expiration timestamp strictly after {@code createdAt}
 */
@Immutable
public record OidcProvisionRequest(
    EntityId providerId,
    String subject,
    String email,
    String displayName,
    String sessionTokenHashBase64Url,
    Instant createdAt,
    Instant sessionExpiresAt) {
  /** Normalizes and validates verified OIDC provisioning inputs. */
  public OidcProvisionRequest {
    subject = AuthDatabaseSupport.requireNonBlankTrimmed("subject", subject);
    email = AuthDatabaseSupport.normalizeLowercaseKey("email", email);
    displayName = AuthDatabaseSupport.requireNonBlankTrimmed("displayName", displayName);
    sessionTokenHashBase64Url =
        AuthDatabaseSupport.requireSha256Base64Url(
            "sessionTokenHashBase64Url", sessionTokenHashBase64Url);
    AuthDatabaseSupport.requireExpiryAfterCreated(createdAt, sessionExpiresAt);
  }

  /**
   * Creates an {@link OidcProvisionRequest} from a raw 32-byte SHA-256 session token hash.
   *
   * @param providerId internal UUIDv7 OIDC provider identifier
   * @param subject immutable upstream OIDC subject
   * @param email verified email address (normalized to trimmed lowercase)
   * @param displayName non-blank User display name
   * @param sessionTokenHash 32-byte SHA-256 digest of the opaque session cookie token
   * @param createdAt creation timestamp
   * @param sessionExpiresAt expiration timestamp strictly after {@code createdAt}
   * @return validated {@link OidcProvisionRequest}
   */
  public static OidcProvisionRequest create(
      EntityId providerId,
      String subject,
      String email,
      String displayName,
      byte[] sessionTokenHash,
      Instant createdAt,
      Instant sessionExpiresAt) {
    var validatedHash = AuthDatabaseSupport.requireSha256Hash("sessionTokenHash", sessionTokenHash);
    return new OidcProvisionRequest(
        providerId,
        subject,
        email,
        displayName,
        TokenDigests.encodeBase64Url(validatedHash),
        createdAt,
        sessionExpiresAt);
  }

  /**
   * Returns a fresh 32-byte copy of the SHA-256 session token digest.
   *
   * @return 32-byte SHA-256 session token hash
   */
  public byte[] sessionTokenHashBytes() {
    return TokenDigests.decodeBase64Url(sessionTokenHashBase64Url);
  }

  /**
   * Returns a string representation with the session token hash redacted.
   *
   * @return redacted string representation
   */
  @Override
  public String toString() {
    return "OidcProvisionRequest[providerId="
        + providerId
        + ", subject="
        + subject
        + ", email="
        + email
        + ", displayName="
        + displayName
        + ", sessionTokenHashBase64Url=[REDACTED], createdAt="
        + createdAt
        + ", sessionExpiresAt="
        + sessionExpiresAt
        + "]";
  }
}
