package org.larpconnect.tayt.database.auth;

import com.google.errorprone.annotations.Immutable;
import java.time.Instant;
import org.larpconnect.tayt.common.id.EntityId;

/**
 * Immutable projection of a consumed single-use OIDC handshake row from {@code
 * tayt_admin.oauth_authorization_requests}.
 *
 * @param providerId internal UUIDv7 provider identifier
 * @param nonce expected OIDC ID-token nonce
 * @param pkceCodeVerifier RFC 7636 PKCE code verifier used during token exchange
 * @param redirectUri callback redirect URI bound to the authorization request
 * @param expiresAt expiration timestamp of the authorization request
 */
@Immutable
public record OauthAuthorizationRequestRecord(
    EntityId providerId,
    String nonce,
    String pkceCodeVerifier,
    String redirectUri,
    Instant expiresAt) {
  /** Validates non-blank handshake attributes. */
  public OauthAuthorizationRequestRecord {
    nonce = AuthDatabaseSupport.requireNonBlankTrimmed("nonce", nonce);
    pkceCodeVerifier =
        AuthDatabaseSupport.requireNonBlankTrimmed("pkceCodeVerifier", pkceCodeVerifier);
    redirectUri = AuthDatabaseSupport.requireNonBlankTrimmed("redirectUri", redirectUri);
  }

  /**
   * Returns a string representation with handshake secrets redacted.
   *
   * @return redacted string representation
   */
  @Override
  public String toString() {
    return "OauthAuthorizationRequestRecord[providerId="
        + providerId
        + ", nonce=[REDACTED], pkceCodeVerifier=[REDACTED], redirectUri="
        + redirectUri
        + ", expiresAt="
        + expiresAt
        + "]";
  }
}
