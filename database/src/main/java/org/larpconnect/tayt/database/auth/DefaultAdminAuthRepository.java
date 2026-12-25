package org.larpconnect.tayt.database.auth;

import java.time.Instant;
import java.util.Optional;
import org.larpconnect.tayt.common.id.EntityId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.tx.AdminTransactionRunner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Default {@link AdminAuthRepository} orchestrating explicit {@code tayt_admin} transactions over
 * {@link AdminAuthQueries} and pure validation/routing operations in {@link AuthDatabaseSupport}.
 */
final class DefaultAdminAuthRepository implements AdminAuthRepository {
  private final Logger logger;
  private final AdminAuthQueries queries;
  private final AdminTransactionRunner adminTransactionRunner;
  private final UuidGenerator uuidGenerator;

  private DefaultAdminAuthRepository(
      Logger logger,
      AdminAuthQueries queries,
      AdminTransactionRunner adminTransactionRunner,
      UuidGenerator uuidGenerator) {
    this.logger = logger;
    this.queries = queries;
    this.adminTransactionRunner = adminTransactionRunner;
    this.uuidGenerator = uuidGenerator;
  }

  static DefaultAdminAuthRepository create(
      JdbcClient adminJdbcClient,
      AdminTransactionRunner adminTransactionRunner,
      UuidGenerator uuidGenerator) {
    return createWithDependencies(
        LoggerFactory.getLogger(DefaultAdminAuthRepository.class),
        AdminAuthQueries.create(adminJdbcClient),
        adminTransactionRunner,
        uuidGenerator);
  }

  private static DefaultAdminAuthRepository createWithDependencies(
      Logger logger,
      AdminAuthQueries queries,
      AdminTransactionRunner adminTransactionRunner,
      UuidGenerator uuidGenerator) {
    return new DefaultAdminAuthRepository(logger, queries, adminTransactionRunner, uuidGenerator);
  }

  @Override
  public Optional<OauthProviderRecord> findEnabledProviderByKey(String providerKey) {
    var normalizedKey = AuthDatabaseSupport.normalizeLowercaseKey("providerKey", providerKey);
    return adminTransactionRunner.execute(() -> queries.findEnabledProvider(normalizedKey));
  }

  @Override
  public Optional<OauthProviderRecord> syncProviderIssuerUri(String providerKey, String issuerUri) {
    var normalizedKey = AuthDatabaseSupport.normalizeLowercaseKey("providerKey", providerKey);
    var trimmedIssuerUri = AuthDatabaseSupport.requireNonBlankTrimmed("issuerUri", issuerUri);
    return adminTransactionRunner.execute(
        () -> syncProviderInTransaction(normalizedKey, trimmedIssuerUri));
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
    var validatedStateHash = AuthDatabaseSupport.requireSha256Hash("stateHash", stateHash);
    var validatedBrowserBindingHash =
        AuthDatabaseSupport.requireSha256Hash("browserBindingHash", browserBindingHash);
    var trimmedNonce = AuthDatabaseSupport.requireNonBlankTrimmed("nonce", nonce);
    var trimmedVerifier =
        AuthDatabaseSupport.requireNonBlankTrimmed("pkceCodeVerifier", pkceCodeVerifier);
    var trimmedRedirectUri = AuthDatabaseSupport.requireNonBlankTrimmed("redirectUri", redirectUri);
    AuthDatabaseSupport.requireExpiryAfterCreated(createdAt, expiresAt);
    adminTransactionRunner.executeWithoutResult(() ->
        saveAuthorizationRequestInTransaction(
            validatedStateHash,
            validatedBrowserBindingHash,
            providerId,
            trimmedNonce,
            trimmedVerifier,
            trimmedRedirectUri,
            createdAt,
            expiresAt));
  }

  @Override
  public Optional<OauthAuthorizationRequestRecord> consumeAuthorizationRequest(
      byte[] stateHash, byte[] browserBindingHash, Instant now) {
    var validatedStateHash = AuthDatabaseSupport.requireSha256Hash("stateHash", stateHash);
    var validatedBrowserBindingHash =
        AuthDatabaseSupport.requireSha256Hash("browserBindingHash", browserBindingHash);
    return adminTransactionRunner.execute(() ->
        queries.deleteAndReturnAuthorizationRequest(
            validatedStateHash, validatedBrowserBindingHash, now));
  }

  @Override
  public UserId provisionOrResolveOidcUserAndCreateSession(OidcProvisionRequest request) {
    return AuthDatabaseSupport.retryOnceOnDuplicateKey(
        () -> executeProvisionTransaction(request), this::logDuplicateKeyRetry);
  }

  @Override
  public Optional<UserSessionRecord> findActiveSession(byte[] tokenHash, Instant now) {
    var validatedHash = AuthDatabaseSupport.requireSha256Hash("tokenHash", tokenHash);
    return adminTransactionRunner.execute(() -> queries.findActiveSession(validatedHash, now));
  }

  @Override
  public boolean deleteSession(byte[] tokenHash) {
    var validatedHash = AuthDatabaseSupport.requireSha256Hash("tokenHash", tokenHash);
    return adminTransactionRunner.execute(() -> deleteSessionInTransaction(validatedHash));
  }

  private UserId executeProvisionTransaction(OidcProvisionRequest request) {
    return adminTransactionRunner.execute(() -> provisionAndCreateSessionInTransaction(request));
  }

  private void logDuplicateKeyRetry(DuplicateKeyException conflict) {
    logger.debug(
        "Concurrent OIDC provisioning duplicate-key conflict; retrying once in a fresh transaction",
        conflict);
  }

  private Optional<OauthProviderRecord> syncProviderInTransaction(
      String normalizedKey, String trimmedIssuerUri) {
    var existing = queries.findEnabledProvider(normalizedKey);
    return AuthDatabaseSupport.mapIfPresent(
        existing, provider -> syncExistingProvider(provider, trimmedIssuerUri));
  }

  private OauthProviderRecord syncExistingProvider(
      OauthProviderRecord existing, String targetIssuerUri) {
    return AuthDatabaseSupport.syncIfIssuerChanged(
        existing,
        targetIssuerUri,
        updated -> queries.updateProviderIssuerUri(updated.id(), updated.issuerUri()));
  }

  private void saveAuthorizationRequestInTransaction(
      byte[] stateHash,
      byte[] browserBindingHash,
      EntityId providerId,
      String nonce,
      String pkceCodeVerifier,
      String redirectUri,
      Instant createdAt,
      Instant expiresAt) {
    queries.pruneExpiredAuthorizationRequests(createdAt);
    queries.insertAuthorizationRequest(
        stateHash,
        browserBindingHash,
        providerId,
        nonce,
        pkceCodeVerifier,
        redirectUri,
        createdAt,
        expiresAt);
  }

  private UserId provisionAndCreateSessionInTransaction(OidcProvisionRequest request) {
    var userId = resolveOrProvisionUser(request);
    queries.pruneExpiredSessions(request.createdAt());
    queries.insertUserSession(
        request.sessionTokenHashBytes(), userId, request.createdAt(), request.sessionExpiresAt());
    return userId;
  }

  private UserId resolveOrProvisionUser(OidcProvisionRequest request) {
    var existingIdentity = queries.findIdentityUserId(request.providerId(), request.subject());
    return AuthDatabaseSupport.resolveOrFallback(
        existingIdentity, () -> linkVerifiedEmailOrCreateUser(request));
  }

  private UserId linkVerifiedEmailOrCreateUser(OidcProvisionRequest request) {
    var verifiedEmailUser = queries.findVerifiedEmailUserId(request.email());
    return AuthDatabaseSupport.resolveOrTransform(
        verifiedEmailUser,
        existingUserId -> linkIdentityToExistingUser(existingUserId, request),
        () -> createNewUserWithIdentity(request));
  }

  private UserId linkIdentityToExistingUser(UserId existingUserId, OidcProvisionRequest request) {
    var identityId = uuidGenerator.nextEntityId();
    queries.insertOauthIdentity(
        identityId, existingUserId, request.providerId(), request.subject(), request.createdAt());
    return existingUserId;
  }

  private UserId createNewUserWithIdentity(OidcProvisionRequest request) {
    var userId = uuidGenerator.nextUserId();
    var publicUserId = uuidGenerator.nextPublicUserId();
    var emailId = uuidGenerator.nextEntityId();
    var identityId = uuidGenerator.nextEntityId();
    var createdAt = request.createdAt();
    queries.insertUser(userId, publicUserId, createdAt);
    queries.insertUserProfile(userId, request.displayName(), createdAt);
    queries.insertUserEmail(emailId, userId, request.email(), createdAt);
    queries.insertUserEmailVerification(emailId, createdAt);
    queries.insertUserPrimaryEmail(userId, emailId);
    queries.insertOauthIdentity(
        identityId, userId, request.providerId(), request.subject(), createdAt);
    return userId;
  }

  private boolean deleteSessionInTransaction(byte[] tokenHash) {
    var deletedRows = queries.deleteSession(tokenHash);
    return AuthDatabaseSupport.hasDeletedRows(deletedRows);
  }
}
