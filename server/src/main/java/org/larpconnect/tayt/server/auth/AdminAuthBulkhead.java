package org.larpconnect.tayt.server.auth;

import java.time.Instant;
import java.util.Optional;
import java.util.function.Supplier;
import org.larpconnect.tayt.common.id.EntityId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.auth.OauthAuthorizationRequestRecord;
import org.larpconnect.tayt.database.auth.OauthProviderResolution;
import org.larpconnect.tayt.database.auth.OidcProvisionOutcome;
import org.larpconnect.tayt.database.auth.OidcProvisionRequest;
import org.larpconnect.tayt.database.auth.UserSessionRecord;
import org.larpconnect.tayt.database.user.OnboardingCompletionRecord;
import org.larpconnect.tayt.database.user.ProfileUpdateCommand;

/**
 * Shared request-path bulkhead wrapping {@link AdminAuthRepository} and request-path {@code
 * tayt_admin} writes behind a single class-level {@code @ConcurrencyLimit} permit pool sized
 * strictly below the 5-connection {@code tayt_admin} HikariCP pool so bursty traffic fails fast
 * with HTTP 503 rather than starving readiness probes or exhausting {@code adminDataSource}.
 */
public interface AdminAuthBulkhead {
  /** Creates a default {@link AdminAuthBulkhead} delegating to {@code delegate}. */
  static AdminAuthBulkhead create(AdminAuthRepository delegate) {
    return DefaultAdminAuthBulkhead.create(delegate);
  }

  /** Resolves an enabled OIDC provider against {@code expectedIssuerUri}. */
  OauthProviderResolution resolveEnabledProviderForIssuer(
      String providerKey, String expectedIssuerUri);

  /** Persists a single-use OIDC authorization request row. */
  void saveAuthorizationRequest(
      byte[] stateHash,
      byte[] browserBindingHash,
      EntityId providerId,
      String nonce,
      String pkceCodeVerifier,
      String redirectUri,
      Instant createdAt,
      Instant expiresAt);

  /** Atomically consumes and deletes a matching non-expired authorization request row. */
  Optional<OauthAuthorizationRequestRecord> consumeAuthorizationRequest(
      byte[] stateHash, byte[] browserBindingHash, Instant now);

  /** Resolves or provisions an OIDC identity and creates a hashed browser session atomically. */
  OidcProvisionOutcome provisionOrResolveOidcUserAndCreateSession(OidcProvisionRequest request);

  /** Looks up an active hashed browser session along with its persisted session factors. */
  Optional<UserSessionRecord> findActiveSession(byte[] tokenHash, Instant now);

  /** Revokes a hashed browser session row (cascading factor grants). */
  boolean deleteSession(byte[] tokenHash);

  /** Atomically updates profile fields and records initial onboarding completion. */
  Optional<OnboardingCompletionRecord> completeOnboarding(
      UserId userId, ProfileUpdateCommand command, Instant now);

  /**
   * Executes a request-path {@code tayt_admin} repository operation under the shared bulkhead
   * permit pool, rejecting overflow immediately with {@code InvocationRejectedException}.
   */
  <T> T execute(Supplier<T> action);
}
