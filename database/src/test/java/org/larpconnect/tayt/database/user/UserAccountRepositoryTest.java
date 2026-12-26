package org.larpconnect.tayt.database.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableMap;
import java.sql.ResultSet;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.tx.RecordingJdbcClient;
import org.larpconnect.tayt.database.tx.RecordingTransactionManager;
import org.larpconnect.tayt.database.tx.StubResultSets;
import org.larpconnect.tayt.database.tx.UserRlsTransactionRunner;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.support.TransactionTemplate;

final class UserAccountRepositoryTest {
  private static final UserId USER_ID = UserId.parse("01960b6a-7e20-7c10-8000-000000000020");
  private static final PublicUserId PUBLIC_USER_ID =
      PublicUserId.parse("550e8400-e29b-41d4-a716-446655440001");

  @Test
  void userAccountSnapshot_validAndBlankInputs_normalizesOrThrows() {
    var snapshot =
        new UserAccountSnapshot(USER_ID, PUBLIC_USER_ID, "  Grace Hopper ", "  Grace@Example.COM ");

    assertThat(snapshot.displayName()).isEqualTo("Grace Hopper");
    assertThat(snapshot.primaryEmail()).isEqualTo("grace@example.com");

    assertThatThrownBy(
            () -> new UserAccountSnapshot(USER_ID, PUBLIC_USER_ID, "   ", "grace@example.com"))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("displayName");
    assertThatThrownBy(
            () -> new UserAccountSnapshot(USER_ID, PUBLIC_USER_ID, "Grace Hopper", " \t "))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("primaryEmail");
  }

  @Test
  void findAccountById_authenticatedUser_setsLocalUserIdAndQueriesUserlandTables() {
    var txManager = new RecordingTransactionManager();
    var jdbcClient = new RecordingJdbcClient(txManager);
    jdbcClient
        .enqueueScalar(USER_ID.value().toString())
        .enqueueQueryRow(
            accountRow(
                USER_ID.value(), PUBLIC_USER_ID.value(), "Grace Hopper", "grace@example.com"))
        .enqueueScalar(USER_ID.value().toString())
        .enqueueEmptyQuery();
    var rlsRunner = UserRlsTransactionRunner.create(new TransactionTemplate(txManager), jdbcClient);
    var repository = UserAccountRepository.create(jdbcClient, rlsRunner);

    var found = repository.findAccountById(USER_ID);
    var missing = repository.findAccountById(USER_ID);

    assertThat(found)
        .contains(
            new UserAccountSnapshot(USER_ID, PUBLIC_USER_ID, "Grace Hopper", "grace@example.com"));
    assertThat(missing).isEmpty();
    assertThat(txManager.beginCount()).isEqualTo(2);
    assertThat(txManager.commitCount()).isEqualTo(2);
    assertThat(txManager.rollbackCount()).isZero();

    var statements = jdbcClient.executedStatements();
    assertThat(statements).hasSize(4);
    assertThat(statements).allSatisfy(stmt -> assertThat(stmt.transactionActive()).isTrue());

    var setConfigStmt = statements.get(0);
    assertThat(setConfigStmt.sql()).isEqualTo("SELECT set_config('tayt.current_user_id', ?, true)");
    assertThat(setConfigStmt.positionalParams()).containsExactly(USER_ID.value().toString());

    var selectStmt = statements.get(1);
    assertThat(selectStmt.sql())
        .contains("FROM tayt_user.users u")
        .contains("JOIN tayt_user.user_profiles p ON p.user_id = u.id")
        .contains("JOIN tayt_user.user_primary_emails pe ON pe.user_id = u.id")
        .contains("JOIN tayt_user.user_emails e ON e.id = pe.user_email_id AND e.user_id = u.id")
        .contains("JOIN tayt_user.user_email_verifications v ON v.user_email_id = e.id")
        .contains("WHERE u.id = :userId");
    assertThat(selectStmt.namedParams()).containsEntry("userId", USER_ID.value());
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void findAccountById_queryFailure_rollsBackRlsTransaction() {
    var txManager = new RecordingTransactionManager();
    var jdbcClient = new RecordingJdbcClient(txManager);
    jdbcClient
        .enqueueScalar(USER_ID.value().toString())
        .enqueueFailure(new DataAccessResourceFailureException("db timeout"));
    var rlsRunner = UserRlsTransactionRunner.create(new TransactionTemplate(txManager), jdbcClient);
    var repository = UserAccountRepository.create(jdbcClient, rlsRunner);

    assertThatThrownBy(() -> repository.findAccountById(USER_ID))
        .isInstanceOf(DataAccessResourceFailureException.class)
        .hasMessage("db timeout");

    assertThat(txManager.beginCount()).isEqualTo(1);
    assertThat(txManager.commitCount()).isZero();
    assertThat(txManager.rollbackCount()).isEqualTo(1);
  }

  private static ResultSet accountRow(UUID id, UUID publicId, String displayName, String email) {
    return StubResultSets.fromMap(
        ImmutableMap.of(
            "id", id,
            "public_id", publicId,
            "display_name", displayName,
            "email", email));
  }
}
