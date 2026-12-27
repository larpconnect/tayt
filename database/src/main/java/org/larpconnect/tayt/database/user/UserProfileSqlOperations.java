package org.larpconnect.tayt.database.user;

import java.time.Instant;
import java.util.Optional;
import org.larpconnect.tayt.common.id.UserId;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Reusable schema-qualified {@code tayt_user.*} profile query and masked mutation operations shared
 * by {@link UserAccountRepository} (under {@code tayt_user} RLS) and administrative onboarding
 * completion (over {@code tayt_admin}).
 */
public final class UserProfileSqlOperations {
  private final UserProfileQueries profileQueries;

  private UserProfileSqlOperations(UserProfileQueries profileQueries) {
    this.profileQueries = profileQueries;
  }

  /**
   * Creates profile SQL operations bound to the supplied {@link JdbcClient}.
   *
   * @param jdbcClient {@code tayt_user} or {@code tayt_admin} {@link JdbcClient}
   * @return configured {@link UserProfileSqlOperations}
   */
  public static UserProfileSqlOperations create(JdbcClient jdbcClient) {
    return createWithQueries(UserProfileQueries.create(jdbcClient));
  }

  private static UserProfileSqlOperations createWithQueries(UserProfileQueries profileQueries) {
    return new UserProfileSqlOperations(profileQueries);
  }

  /**
   * Loads a User's portable profile (including optional {@code 1:0..1} {@code pronouns} and {@code
   * background} projections) inside the caller's active transaction.
   *
   * @param userId internal UUIDv7 User identifier
   * @return matching {@link UserProfileRecord}, or empty when absent
   */
  public Optional<UserProfileRecord> findProfileById(UserId userId) {
    return profileQueries.findProfileById(userId);
  }

  /**
   * Loads the original onboarding completion timestamp for {@code userId} from {@code
   * tayt_admin.user_onboarding_completions} inside the caller's active transaction.
   *
   * @param userId internal UUIDv7 User identifier
   * @return persisted {@code completed_at} timestamp, or empty when onboarding is not completed
   */
  public Optional<Instant> findOnboardingCompletedAt(UserId userId) {
    return profileQueries.findOnboardingCompletedAt(userId);
  }

  /**
   * Applies masked profile mutations across {@code tayt_user.user_profiles}, {@code
   * tayt_user.user_profile_pronouns}, and {@code tayt_user.user_profile_backgrounds} inside the
   * caller's active transaction and re-reads the updated {@link UserProfileRecord}.
   *
   * @param userId internal UUIDv7 User identifier
   * @param command immutable masked profile mutation command
   * @param now UTC timestamp applied to updated profile rows
   * @return re-read {@link UserProfileRecord}, or empty when the User profile does not exist
   */
  public Optional<UserProfileRecord> applyProfileMutation(
      UserId userId, ProfileUpdateCommand command, Instant now) {
    return UserDatabaseSupport.routeProfileUpdate(
        command,
        () -> profileQueries.findProfileById(userId),
        displayName -> updateDisplayNameAndProjections(userId, displayName, command, now),
        () -> touchProfileAndProjections(userId, command, now));
  }

  private Optional<UserProfileRecord> updateDisplayNameAndProjections(
      UserId userId, String displayName, ProfileUpdateCommand command, Instant now) {
    var updatedRows = profileQueries.updateDisplayName(userId, displayName, now);
    return UserDatabaseSupport.routeProfileRowUpdated(
        updatedRows, () -> applyOptionalProjectionsAndReread(userId, command, now));
  }

  private Optional<UserProfileRecord> touchProfileAndProjections(
      UserId userId, ProfileUpdateCommand command, Instant now) {
    var updatedRows = profileQueries.touchProfileUpdatedAt(userId, now);
    return UserDatabaseSupport.routeProfileRowUpdated(
        updatedRows, () -> applyOptionalProjectionsAndReread(userId, command, now));
  }

  private Optional<UserProfileRecord> applyOptionalProjectionsAndReread(
      UserId userId, ProfileUpdateCommand command, Instant now) {
    applyOptionalProjections(userId, command, now);
    return profileQueries.findProfileById(userId);
  }

  private void applyOptionalProjections(UserId userId, ProfileUpdateCommand command, Instant now) {
    UserDatabaseSupport.dispatchOptionalTextMutation(
        command.pronouns(),
        pronouns -> profileQueries.upsertPronouns(userId, pronouns, now),
        () -> profileQueries.deletePronouns(userId));
    UserDatabaseSupport.dispatchOptionalTextMutation(
        command.background(),
        background -> profileQueries.upsertBackground(userId, background, now),
        () -> profileQueries.deleteBackground(userId));
  }
}
