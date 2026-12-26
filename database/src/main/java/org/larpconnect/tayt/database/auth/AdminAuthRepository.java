package org.larpconnect.tayt.database.auth;

import java.time.Instant;
import java.util.Optional;
import org.larpconnect.tayt.common.id.EntityId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.tx.AdminTransactionRunner;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Administrative repository executing schema-qualified OIDC provider, single-use authorization
 * handshake, atomic 3NF-5NF User provisioning, and hashed session operations over the {@code
 * tayt_admin} pool.
 */
public interface AdminAuthRepository {
  /**
   * Creates the default {@link AdminAuthRepository} backed by the {@code tayt_admin} {@link
   * JdbcClient}, {@link AdminTransactionRunner}, and {@link UuidGenerator}.
   *
   * @param adminJdbcClient administration {@link JdbcClient}
   * @param adminTransactionRunner administration transaction runner
   * @param uuidGenerator RFC 9562 UUIDv7/UUIDv4 generator
   * @return configured {@link AdminAuthRepository}
   */
  static AdminAuthRepository create(
      JdbcClient adminJdbcClient,
      AdminTransactionRunner adminTransactionRunner,
      UuidGenerator uuidGenerator) {
    return DefaultAdminAuthRepository.create(
        adminJdbcClient, adminTransactionRunner, uuidGenerator);
  }

  /**
   * Finds an enabled OIDC provider row by normalized lowercase {@code providerKey}.
   *
   * @param providerKey provider lookup key (for example, {@code google})
   * @return matching enabled {@link OauthProviderRecord}, or empty when absent or disabled
   */
  Optional<OauthProviderRecord> findEnabledProviderByKey(String providerKey);

  /**
   * Synchronizes {@code issuer_uri} for an enabled provider if it differs from {@code issuerUri}
   * and returns the resulting enabled {@link OauthProviderRecord}.
   *
   * @param providerKey provider lookup key (for example, {@code google})
   * @param issuerUri target OIDC issuer URI
   * @return synchronized enabled {@link OauthProviderRecord}, or empty when absent or disabled
   */
  Optional<OauthProviderRecord> syncProviderIssuerUri(String providerKey, String issuerUri);

  /**
   * Persists a single-use OIDC authorization request keyed by its 32-byte SHA-256 {@code stateHash}
   * and bound to a 32-byte SHA-256 {@code browserBindingHash}, opportunistically pruning expired
   * handshake rows.
   *
   * @param stateHash 32-byte SHA-256 digest of the opaque {@code state} parameter
   * @param browserBindingHash 32-byte SHA-256 digest of the opaque browser-binding cookie token
   * @param providerId internal UUIDv7 OIDC provider identifier
   * @param nonce expected OIDC ID-token nonce
   * @param pkceCodeVerifier RFC 7636 PKCE code verifier
   * @param redirectUri callback redirect URI bound to the login handshake
   * @param createdAt creation timestamp
   * @param expiresAt expiration timestamp strictly after {@code createdAt}
   */
  void saveAuthorizationRequest(
      byte[] stateHash,
      byte[] browserBindingHash,
      EntityId providerId,
      String nonce,
      String pkceCodeVerifier,
      String redirectUri,
      Instant createdAt,
      Instant expiresAt);

  /**
   * Atomically consumes and deletes a non-expired OIDC authorization request matching both {@code
   * stateHash} and {@code browserBindingHash} in a single {@code DELETE ... RETURNING} transaction
   * (TX 1).
   *
   * @param stateHash 32-byte SHA-256 digest of the callback {@code state} parameter
   * @param browserBindingHash 32-byte SHA-256 digest of the browser-binding cookie token
   * @param now current UTC timestamp for expiry checking
   * @return consumed {@link OauthAuthorizationRequestRecord}, or empty when missing, mismatched, or
   *     expired
   */
  Optional<OauthAuthorizationRequestRecord> consumeAuthorizationRequest(
      byte[] stateHash, byte[] browserBindingHash, Instant now);

  /**
   * Resolves an existing OIDC identity, links an existing verified email account, or provisions a
   * brand-new 3NF-5NF User across {@code tayt_user.*} and {@code tayt_admin.*}, opportunistically
   * prunes expired sessions, and creates the hashed browser session in a single atomic transaction
   * (TX 2), retrying once in a fresh transaction on a concurrent first-login duplicate-key race.
   *
   * @param request verified OIDC claims and session metadata
   * @return internal UUIDv7 {@link UserId} of the resolved or newly provisioned User
   */
  UserId provisionOrResolveOidcUserAndCreateSession(OidcProvisionRequest request);

  /**
   * Finds a non-expired session by its 32-byte SHA-256 {@code tokenHash}.
   *
   * @param tokenHash 32-byte SHA-256 digest of the raw session cookie token
   * @param now current UTC timestamp for expiry checking
   * @return active {@link UserSessionRecord}, or empty when missing or expired
   */
  Optional<UserSessionRecord> findActiveSession(byte[] tokenHash, Instant now);

  /**
   * Revokes a session row by its 32-byte SHA-256 {@code tokenHash}.
   *
   * @param tokenHash 32-byte SHA-256 digest of the raw session cookie token
   * @return {@code true} when a matching session row was deleted; {@code false} otherwise
   */
  boolean deleteSession(byte[] tokenHash);
}
