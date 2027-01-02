package org.larpconnect.tayt.database.user;

import java.time.Instant;
import java.util.Optional;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.tx.UserRlsTransactionRunner;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Userland repository reading and updating {@code tayt_user.*} account and profile records over the
 * {@code @Primary} {@code tayt_user} pool under transaction-local PostgreSQL Row-Level Security.
 */
public interface UserAccountRepository {
  /**
   * Creates the default {@link UserAccountRepository} backed by userland {@link JdbcClient} and
   * {@link UserRlsTransactionRunner}.
   *
   * @param userJdbcClient primary {@code tayt_user} {@link JdbcClient}
   * @param userRlsTransactionRunner userland RLS transaction runner
   * @return configured {@link UserAccountRepository}
   */
  static UserAccountRepository create(
      JdbcClient userJdbcClient, UserRlsTransactionRunner userRlsTransactionRunner) {
    return DefaultUserAccountRepository.create(userJdbcClient, userRlsTransactionRunner);
  }

  /**
   * Loads the authenticated User's account, profile, verified primary email, onboarding completion,
   * own-row Instance Admin privilege, owned Studio count, and open Studio request count inside an
   * RLS-scoped {@code tayt_user} transaction bound to {@code userId}.
   *
   * @param userId internal UUIDv7 identifier of the authenticated User
   * @return matching {@link UserAccountSnapshot}, or empty when absent or unverified
   */
  Optional<UserAccountSnapshot> findAccountById(UserId userId);

  /**
   * Loads the authenticated User's portable profile (including optional {@code 1:0..1} {@code
   * pronouns} and {@code background} projections) inside an RLS-scoped {@code tayt_user}
   * transaction bound to {@code userId}.
   *
   * @param userId internal UUIDv7 identifier of the authenticated User
   * @return matching {@link UserProfileRecord}, or empty when absent
   */
  Optional<UserProfileRecord> findProfileById(UserId userId);

  /**
   * Applies masked profile mutations across {@code tayt_user.user_profiles}, {@code
   * tayt_user.user_profile_pronouns}, and {@code tayt_user.user_profile_backgrounds} inside a
   * single RLS-scoped {@code tayt_user} transaction and returns the re-read {@link
   * UserProfileRecord}.
   *
   * @param userId internal UUIDv7 identifier of the authenticated User
   * @param command immutable masked profile mutation command
   * @param now UTC timestamp applied to updated rows
   * @return updated {@link UserProfileRecord}, or empty when the User profile does not exist
   */
  Optional<UserProfileRecord> updateProfile(
      UserId userId, ProfileUpdateCommand command, Instant now);

  /**
   * Applies masked profile mutations inside a single RLS-scoped {@code tayt_user} transaction when
   * the authenticated User has already completed onboarding, preserving the original {@code
   * completeTime}.
   *
   * <p>Queries {@code tayt_admin.user_onboarding_completions} first under {@code tayt_user}'s
   * forced-RLS {@code SELECT} grant; if absent, returns {@link Optional#empty()} immediately
   * without mutating any profile rows so first-time onboarding can route through {@code
   * tayt_admin}.
   *
   * @param userId internal UUIDv7 identifier of the authenticated User
   * @param command immutable masked profile mutation command
   * @param now UTC timestamp applied to updated profile rows
   * @return {@link OnboardingCompletionRecord} containing the re-read profile and original {@code
   *     completeTime}, or empty when onboarding is not yet completed or the User profile is absent
   */
  Optional<OnboardingCompletionRecord> updateProfileForCompletedOnboarding(
      UserId userId, ProfileUpdateCommand command, Instant now);
}
