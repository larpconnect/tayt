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
import org.springframework.resilience.annotation.ConcurrencyLimit;

/**
 * Default {@link AdminAuthBulkhead} sharing one class-level {@link ConcurrencyLimit} permit pool
 * across all request-path {@code tayt_admin} repository calls.
 */
@ConcurrencyLimit(
    limitString = "${tayt.auth.admin.max-concurrency:4}",
    policy = ConcurrencyLimit.ThrottlePolicy.REJECT)
final class DefaultAdminAuthBulkhead implements AdminAuthBulkhead {
  private final AdminAuthRepository delegate;

  private DefaultAdminAuthBulkhead(AdminAuthRepository delegate) {
    this.delegate = delegate;
  }

  static DefaultAdminAuthBulkhead create(AdminAuthRepository delegate) {
    return new DefaultAdminAuthBulkhead(delegate);
  }

  @Override
  public OauthProviderResolution resolveEnabledProviderForIssuer(
      String providerKey, String expectedIssuerUri) {
    return delegate.resolveEnabledProviderForIssuer(providerKey, expectedIssuerUri);
  }

  @Override
  public void saveAuthorizationRequest(
      byte[] stateHash,
      byte[] browserBindingHash,
      EntityId providerId,
      String nonce,
      String pkceCodeVerifier,
      String redirectUri,
      Instant createdAt,
      Instant expiresAt) {
    delegate.saveAuthorizationRequest(
        stateHash,
        browserBindingHash,
        providerId,
        nonce,
        pkceCodeVerifier,
        redirectUri,
        createdAt,
        expiresAt);
  }

  @Override
  public Optional<OauthAuthorizationRequestRecord> consumeAuthorizationRequest(
      byte[] stateHash, byte[] browserBindingHash, Instant now) {
    return delegate.consumeAuthorizationRequest(stateHash, browserBindingHash, now);
  }

  @Override
  public OidcProvisionOutcome provisionOrResolveOidcUserAndCreateSession(
      OidcProvisionRequest request) {
    return delegate.provisionOrResolveOidcUserAndCreateSession(request);
  }

  @Override
  public Optional<UserSessionRecord> findActiveSession(byte[] tokenHash, Instant now) {
    return delegate.findActiveSession(tokenHash, now);
  }

  @Override
  public boolean deleteSession(byte[] tokenHash) {
    return delegate.deleteSession(tokenHash);
  }

  @Override
  public Optional<OnboardingCompletionRecord> completeOnboarding(
      UserId userId, ProfileUpdateCommand command, Instant now) {
    return delegate.completeOnboarding(userId, command, now);
  }

  @Override
  public <T> T execute(Supplier<T> action) {
    return action.get();
  }
}
