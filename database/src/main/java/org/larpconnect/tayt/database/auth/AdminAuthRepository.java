package org.larpconnect.tayt.database.auth;

import com.google.common.collect.ImmutableList;
import java.time.Instant;
import java.util.Optional;
import org.larpconnect.tayt.common.id.EntityId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.tx.AdminTransactionRunner;
import org.larpconnect.tayt.database.user.OnboardingCompletionRecord;
import org.larpconnect.tayt.database.user.ProfileUpdateCommand;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Administrative repository executing schema-qualified OIDC provider, single-use authorization
 * handshake, atomic 3NF-5NF User provisioning, atomic onboarding completion, and hashed session +
 * session-factor operations over the {@code tayt_admin} pool.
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
   * Resolves an enabled OIDC provider against {@code expectedIssuerUri}, performing a one-time
   * guarded update only when zero identities and zero authorization requests exist for that
   * provider.
   *
   * @param providerKey provider lookup key (for example, {@code google})
   * @param expectedIssuerUri configured OIDC issuer URI
   * @return {@link OauthProviderResolution.Resolved}, {@link OauthProviderResolution.Unavailable},
   *     or {@link OauthProviderResolution.IssuerMismatch}
   */
  OauthProviderResolution resolveEnabledProviderForIssuer(
      String providerKey, String expectedIssuerUri);

  /**
   * Persists a single-use OIDC authorization request keyed by its 32-byte SHA-256 {@code stateHash}
   * and bound to a 32-byte SHA-256 {@code browserBindingHash}.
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
   * Resolves an existing OIDC identity strictly by {@code (provider_id, subject)} or provisions a
   * brand-new 3NF-5NF User across {@code tayt_user.*} and {@code tayt_admin.*}, creates the hashed
   * browser session plus its {@code tayt_admin.user_session_factors} rows, and (when requested)
   * atomically grants {@code tayt_admin.instance_admins} if {@code request.email()} matches a
   * verified row in {@code tayt_user.user_emails} for that User — all inside a single atomic
   * transaction (TX 2), rejecting unseen subjects whose email is already registered without linking
   * accounts.
   *
   * @param request verified OIDC claims, session metadata, factor grants, and bootstrap admin flag
   * @return {@link OidcProvisionOutcome.Provisioned} or {@link
   *     OidcProvisionOutcome.EmailAlreadyRegistered}
   */
  OidcProvisionOutcome provisionOrResolveOidcUserAndCreateSession(OidcProvisionRequest request);

  /**
   * Atomically persists a hashed browser session row in {@code tayt_admin.user_sessions} alongside
   * its authentication factor grants in {@code tayt_admin.user_session_factors} within a single
   * {@code tayt_admin} transaction. Reserved for non-OIDC ceremonies (such as upcoming Passkeys and
   * Magic Links); Google OIDC login uses {@link
   * #provisionOrResolveOidcUserAndCreateSession(OidcProvisionRequest)}.
   *
   * @param tokenHash 32-byte SHA-256 digest of the raw session cookie token
   * @param userId internal UUIDv7 identifier of the authenticated User
   * @param createdAt session creation timestamp
   * @param expiresAt session expiration timestamp strictly after {@code createdAt}
   * @param factors immutable list of distinct authentication factor grants for the session
   */
  void createSession(
      byte[] tokenHash,
      UserId userId,
      Instant createdAt,
      Instant expiresAt,
      ImmutableList<SessionFactorGrant> factors);

  /**
   * Atomically applies masked profile mutations across {@code tayt_user.user_profiles}, {@code
   * tayt_user.user_profile_pronouns}, and {@code tayt_user.user_profile_backgrounds} and records
   * {@code tayt_admin.user_onboarding_completions} ({@code ON CONFLICT (user_id) DO NOTHING})
   * inside a single {@code tayt_admin} transaction, preserving the original {@code completeTime} on
   * idempotent retries.
   *
   * @param userId internal UUIDv7 identifier of the authenticated User
   * @param command immutable masked profile mutation command
   * @param now UTC timestamp applied to updated profile rows and initial onboarding completion
   * @return {@link OnboardingCompletionRecord} containing the re-read profile and persisted {@code
   *     completeTime}, or empty when the User profile does not exist
   */
  Optional<OnboardingCompletionRecord> completeOnboarding(
      UserId userId, ProfileUpdateCommand command, Instant now);

  /**
   * Deletes up to {@code batchSize} expired OIDC authorization request rows whose {@code expires_at
   * <= cutoff}.
   *
   * @param cutoff expiry cutoff timestamp
   * @param batchSize strictly positive maximum rows to delete in one batch
   * @return number of deleted rows
   */
  int pruneExpiredAuthorizationRequests(Instant cutoff, int batchSize);

  /**
   * Deletes up to {@code batchSize} expired user session rows whose {@code expires_at <= now}.
   *
   * @param now expiry cutoff timestamp
   * @param batchSize strictly positive maximum rows to delete in one batch
   * @return number of deleted rows
   */
  int pruneExpiredSessions(Instant now, int batchSize);

  /**
   * Finds a non-expired session by its 32-byte SHA-256 {@code tokenHash}, including the User's
   * internal UUIDv7 {@link UserId}, external UUIDv4 {@link
   * org.larpconnect.tayt.common.id.PublicUserId}, session lifecycle timestamps, and persisted
   * {@code tayt_admin.user_session_factors}.
   *
   * @param tokenHash 32-byte SHA-256 digest of the raw session cookie token
   * @param now current UTC timestamp for expiry checking
   * @return active {@link UserSessionRecord}, or empty when missing or expired
   */
  Optional<UserSessionRecord> findActiveSession(byte[] tokenHash, Instant now);

  /**
   * Revokes a session row by its 32-byte SHA-256 {@code tokenHash} (cascading {@code
   * tayt_admin.user_session_factors}).
   *
   * @param tokenHash 32-byte SHA-256 digest of the raw session cookie token
   * @return {@code true} when a matching session row was deleted; {@code false} otherwise
   */
  boolean deleteSession(byte[] tokenHash);
}
