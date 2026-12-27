package org.larpconnect.tayt.database.user;

import java.time.Instant;
import java.util.Optional;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.tx.UserRlsTransactionRunner;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Default {@link UserAccountRepository} executing explicitly schema-qualified {@code tayt_user.*}
 * queries and masked profile updates inside {@link UserRlsTransactionRunner#executeAsUser}.
 */
final class DefaultUserAccountRepository implements UserAccountRepository {
  private final UserAccountQueries accountQueries;
  private final UserProfileSqlOperations profileOperations;
  private final UserRlsTransactionRunner userRlsTransactionRunner;

  private DefaultUserAccountRepository(
      UserAccountQueries accountQueries,
      UserProfileSqlOperations profileOperations,
      UserRlsTransactionRunner userRlsTransactionRunner) {
    this.accountQueries = accountQueries;
    this.profileOperations = profileOperations;
    this.userRlsTransactionRunner = userRlsTransactionRunner;
  }

  static DefaultUserAccountRepository create(
      JdbcClient userJdbcClient, UserRlsTransactionRunner userRlsTransactionRunner) {
    return createWithDependencies(
        UserAccountQueries.create(userJdbcClient),
        UserProfileSqlOperations.create(userJdbcClient),
        userRlsTransactionRunner);
  }

  private static DefaultUserAccountRepository createWithDependencies(
      UserAccountQueries accountQueries,
      UserProfileSqlOperations profileOperations,
      UserRlsTransactionRunner userRlsTransactionRunner) {
    return new DefaultUserAccountRepository(
        accountQueries, profileOperations, userRlsTransactionRunner);
  }

  @Override
  public Optional<UserAccountSnapshot> findAccountById(UserId userId) {
    return userRlsTransactionRunner.executeAsUser(
        userId, () -> accountQueries.findAccountById(userId));
  }

  @Override
  public Optional<UserProfileRecord> findProfileById(UserId userId) {
    return userRlsTransactionRunner.executeAsUser(
        userId, () -> profileOperations.findProfileById(userId));
  }

  @Override
  public Optional<UserProfileRecord> updateProfile(
      UserId userId, ProfileUpdateCommand command, Instant now) {
    return userRlsTransactionRunner.executeAsUser(
        userId, () -> profileOperations.applyProfileMutation(userId, command, now));
  }

  @Override
  public Optional<OnboardingCompletionRecord> updateProfileForCompletedOnboarding(
      UserId userId, ProfileUpdateCommand command, Instant now) {
    return userRlsTransactionRunner.executeAsUser(
        userId, () -> updateProfileIfOnboardingCompleted(userId, command, now));
  }

  private Optional<OnboardingCompletionRecord> updateProfileIfOnboardingCompleted(
      UserId userId, ProfileUpdateCommand command, Instant now) {
    var completedAt = profileOperations.findOnboardingCompletedAt(userId);
    return UserDatabaseSupport.routeCompletedOnboarding(
        completedAt,
        completeTime -> applyMutationForCompletedOnboarding(userId, command, now, completeTime));
  }

  private Optional<OnboardingCompletionRecord> applyMutationForCompletedOnboarding(
      UserId userId, ProfileUpdateCommand command, Instant now, Instant completeTime) {
    var updatedProfile = profileOperations.applyProfileMutation(userId, command, now);
    return UserDatabaseSupport.combineOnboardingCompletion(updatedProfile, completeTime);
  }
}
