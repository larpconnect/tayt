package org.larpconnect.tayt.database.auth;

import com.google.common.collect.ImmutableList;
import java.time.Instant;
import java.util.Optional;
import org.larpconnect.tayt.common.id.EntityId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.common.text.BasicEmails;
import org.larpconnect.tayt.database.tx.AdminTransactionRunner;
import org.larpconnect.tayt.database.user.OnboardingCompletionRecord;
import org.larpconnect.tayt.database.user.ProfileUpdateCommand;
import org.larpconnect.tayt.database.user.UserProfileRecord;
import org.larpconnect.tayt.database.user.UserProfileSqlOperations;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Default {@link AdminAuthRepository} orchestrating explicit {@code tayt_admin} transactions over
 * {@link AdminAuthQueries}, {@link AdminOnboardingQueries}, {@link UserProfileSqlOperations}, and
 * pure validation/routing operations in {@link AuthDatabaseSupport}.
 */
final class DefaultAdminAuthRepository implements AdminAuthRepository {
  private final Logger logger;
  private final AdminAuthQueries queries;
  private final AdminOnboardingQueries onboardingQueries;
  private final UserProfileSqlOperations profileOperations;
  private final AdminTransactionRunner adminTransactionRunner;
  private final UuidGenerator uuidGenerator;

  private DefaultAdminAuthRepository(
      Logger logger,
      AdminAuthQueries queries,
      AdminOnboardingQueries onboardingQueries,
      UserProfileSqlOperations profileOperations,
      AdminTransactionRunner adminTransactionRunner,
      UuidGenerator uuidGenerator) {
    this.logger = logger;
    this.queries = queries;
    this.onboardingQueries = onboardingQueries;
    this.profileOperations = profileOperations;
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
        AdminOnboardingQueries.create(adminJdbcClient),
        UserProfileSqlOperations.create(adminJdbcClient),
        adminTransactionRunner,
        uuidGenerator);
  }

  private static DefaultAdminAuthRepository createWithDependencies(
      Logger logger,
      AdminAuthQueries queries,
      AdminOnboardingQueries onboardingQueries,
      UserProfileSqlOperations profileOperations,
      AdminTransactionRunner adminTransactionRunner,
      UuidGenerator uuidGenerator) {
    return new DefaultAdminAuthRepository(
        logger,
        queries,
        onboardingQueries,
        profileOperations,
        adminTransactionRunner,
        uuidGenerator);
  }

  @Override
  public OauthProviderResolution resolveEnabledProviderForIssuer(
      String providerKey, String expectedIssuerUri) {
    var normalizedKey = AuthDatabaseSupport.normalizeLowercaseKey("providerKey", providerKey);
    var trimmedIssuerUri =
        AuthDatabaseSupport.requireNonBlankTrimmed("expectedIssuerUri", expectedIssuerUri);
    return adminTransactionRunner.execute(
        () -> resolveProviderInTransaction(normalizedKey, trimmedIssuerUri));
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
        queries.insertAuthorizationRequest(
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
  public OidcProvisionOutcome provisionOrResolveOidcUserAndCreateSession(
      OidcProvisionRequest request) {
    return AuthDatabaseSupport.retryOnceOnDuplicateKey(
        () -> executeProvisionTransaction(request), this::logDuplicateKeyRetry);
  }

  @Override
  public void createSession(
      byte[] tokenHash,
      UserId userId,
      Instant createdAt,
      Instant expiresAt,
      ImmutableList<SessionFactorGrant> factors) {
    var validatedHash = AuthDatabaseSupport.requireSha256Hash("tokenHash", tokenHash);
    AuthDatabaseSupport.requireExpiryAfterCreated(createdAt, expiresAt);
    AuthDatabaseSupport.requireUniqueFactors(factors);
    adminTransactionRunner.executeWithoutResult(
        () -> insertSessionAndFactors(validatedHash, userId, createdAt, expiresAt, factors));
  }

  @Override
  public Optional<OnboardingCompletionRecord> completeOnboarding(
      UserId userId, ProfileUpdateCommand command, Instant now) {
    return adminTransactionRunner.execute(
        () -> completeOnboardingInTransaction(userId, command, now));
  }

  @Override
  public int pruneExpiredAuthorizationRequests(Instant cutoff, int batchSize) {
    var validatedBatchSize = AuthDatabaseSupport.requirePositiveBatchSize(batchSize);
    return adminTransactionRunner.execute(
        () -> queries.pruneExpiredAuthorizationRequests(cutoff, validatedBatchSize));
  }

  @Override
  public int pruneExpiredSessions(Instant now, int batchSize) {
    var validatedBatchSize = AuthDatabaseSupport.requirePositiveBatchSize(batchSize);
    return adminTransactionRunner.execute(
        () -> queries.pruneExpiredSessions(now, validatedBatchSize));
  }

  @Override
  public Optional<UserSessionRecord> findActiveSession(byte[] tokenHash, Instant now) {
    var validatedHash = AuthDatabaseSupport.requireSha256Hash("tokenHash", tokenHash);
    return adminTransactionRunner.execute(() -> findActiveSessionInTransaction(validatedHash, now));
  }

  @Override
  public boolean deleteSession(byte[] tokenHash) {
    var validatedHash = AuthDatabaseSupport.requireSha256Hash("tokenHash", tokenHash);
    return adminTransactionRunner.execute(() -> deleteSessionInTransaction(validatedHash));
  }

  private OidcProvisionOutcome executeProvisionTransaction(OidcProvisionRequest request) {
    return adminTransactionRunner.execute(() -> provisionAndCreateSessionInTransaction(request));
  }

  private void logDuplicateKeyRetry(DuplicateKeyException conflict) {
    logger.debug(
        "Concurrent OIDC provisioning duplicate-key conflict; retrying once in a fresh transaction",
        conflict);
  }

  private OauthProviderResolution resolveProviderInTransaction(
      String normalizedKey, String trimmedIssuerUri) {
    var existing = queries.findEnabledProvider(normalizedKey);
    return AuthDatabaseSupport.routeProviderLookup(
        existing,
        trimmedIssuerUri,
        provider -> updateUnboundProviderIssuer(provider, normalizedKey, trimmedIssuerUri));
  }

  private OauthProviderResolution updateUnboundProviderIssuer(
      OauthProviderRecord provider, String normalizedKey, String trimmedIssuerUri) {
    var updatedRows = queries.updateUnboundProviderIssuerUri(provider.id(), trimmedIssuerUri);
    return AuthDatabaseSupport.routeUnboundIssuerUpdate(
        provider,
        trimmedIssuerUri,
        updatedRows,
        () -> rereadProviderAfterUpdateMiss(normalizedKey, trimmedIssuerUri));
  }

  private OauthProviderResolution rereadProviderAfterUpdateMiss(
      String normalizedKey, String trimmedIssuerUri) {
    var reread = queries.findEnabledProvider(normalizedKey);
    return AuthDatabaseSupport.resolveRereadProvider(reread, trimmedIssuerUri);
  }

  private OidcProvisionOutcome provisionAndCreateSessionInTransaction(
      OidcProvisionRequest request) {
    var existingIdentity = queries.findIdentityIds(request.providerId(), request.subject());
    return AuthDatabaseSupport.routeIdentityLookup(
        existingIdentity,
        identity -> insertSessionAndReturn(identity, request),
        () -> provisionNewIdentityIfEmailAvailable(request));
  }

  private OidcProvisionOutcome provisionNewIdentityIfEmailAvailable(OidcProvisionRequest request) {
    var emailExists = queries.existsUserEmail(request.email());
    return AuthDatabaseSupport.routeEmailAvailability(
        emailExists, () -> createUserAndSession(request));
  }

  private OidcProvisionOutcome createUserAndSession(OidcProvisionRequest request) {
    var identity = createNewUserWithIdentity(request);
    return insertSessionAndReturn(identity, request);
  }

  private OidcProvisionOutcome.Provisioned insertSessionAndReturn(
      AuthDatabaseSupport.UserIdentityIds identity, OidcProvisionRequest request) {
    insertSessionAndFactors(
        request.sessionTokenHashBytes(),
        identity.userId(),
        request.createdAt(),
        request.sessionExpiresAt(),
        request.factors());
    var instanceAdminGranted = reconcileInstanceAdminInTransaction(identity.userId(), request);
    return new OidcProvisionOutcome.Provisioned(
        identity.userId(), identity.publicUserId(), instanceAdminGranted);
  }

  private boolean reconcileInstanceAdminInTransaction(UserId userId, OidcProvisionRequest request) {
    return AuthDatabaseSupport.routeInstanceAdminBootstrapGrant(
        request.grantInstanceAdminIfVerifiedEmailMatches(),
        () ->
            queries.insertInstanceAdminIfVerifiedEmailMatches(
                userId, BasicEmails.normalize(request.email()), request.createdAt()));
  }

  private void insertSessionAndFactors(
      byte[] tokenHash,
      UserId userId,
      Instant createdAt,
      Instant expiresAt,
      ImmutableList<SessionFactorGrant> factors) {
    queries.insertUserSession(tokenHash, userId, createdAt, expiresAt);
    queries.insertUserSessionFactors(tokenHash, factors);
  }

  private AuthDatabaseSupport.UserIdentityIds createNewUserWithIdentity(
      OidcProvisionRequest request) {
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
    return new AuthDatabaseSupport.UserIdentityIds(userId, publicUserId);
  }

  private Optional<UserSessionRecord> findActiveSessionInTransaction(
      byte[] tokenHash, Instant now) {
    var rows = queries.findActiveSessionRows(tokenHash, now);
    return AuthDatabaseSupport.assembleActiveSession(rows);
  }

  private Optional<OnboardingCompletionRecord> completeOnboardingInTransaction(
      UserId userId, ProfileUpdateCommand command, Instant now) {
    var updatedProfile = profileOperations.applyProfileMutation(userId, command, now);
    return AuthDatabaseSupport.routeProfilePresent(
        updatedProfile, profile -> recordCompletionAndReadCompleteTime(userId, profile, now));
  }

  private Optional<OnboardingCompletionRecord> recordCompletionAndReadCompleteTime(
      UserId userId, UserProfileRecord profile, Instant now) {
    onboardingQueries.insertOnboardingCompletionIfAbsent(userId, now);
    var completeTime = profileOperations.findOnboardingCompletedAt(userId);
    return AuthDatabaseSupport.combineOnboardingCompletion(profile, completeTime);
  }

  private boolean deleteSessionInTransaction(byte[] tokenHash) {
    var deletedRows = queries.deleteSession(tokenHash);
    return AuthDatabaseSupport.hasDeletedRows(deletedRows);
  }
}
