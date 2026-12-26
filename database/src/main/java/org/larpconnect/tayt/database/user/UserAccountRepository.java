package org.larpconnect.tayt.database.user;

import java.util.Optional;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.tx.UserRlsTransactionRunner;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Userland repository reading {@code tayt_user.*} account snapshots over the {@code @Primary}
 * {@code tayt_user} pool under transaction-local PostgreSQL Row-Level Security.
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
   * Loads the authenticated User's account, profile, and verified primary email snapshot inside an
   * RLS-scoped {@code tayt_user} transaction bound to {@code userId}.
   *
   * @param userId internal UUIDv7 identifier of the authenticated User
   * @return matching {@link UserAccountSnapshot}, or empty when absent or unverified
   */
  Optional<UserAccountSnapshot> findAccountById(UserId userId);
}
