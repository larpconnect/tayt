package org.larpconnect.tayt.database.studio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableSet;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.tx.AdminTransactionRunner;
import org.larpconnect.tayt.database.tx.RecordingJdbcClient;
import org.larpconnect.tayt.database.tx.RecordingTransactionManager;
import org.larpconnect.tayt.database.tx.UserRlsTransactionRunner;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.support.TransactionTemplate;

final class InstanceAdminRepositoryTest {
  private static final UserId USER_ID = UserId.parse("01960b6a-7e20-7c10-8000-000000000030");
  private static final Instant GRANTED_AT = Instant.parse("2026-12-28T10:00:00Z");
  private static final OffsetDateTime GRANTED_AT_UTC =
      OffsetDateTime.ofInstant(GRANTED_AT, ZoneOffset.UTC);

  private RecordingTransactionManager adminTxManager = new RecordingTransactionManager();
  private RecordingJdbcClient adminJdbcClient = new RecordingJdbcClient(adminTxManager);
  private RecordingTransactionManager userTxManager = new RecordingTransactionManager();
  private RecordingJdbcClient userJdbcClient = new RecordingJdbcClient(userTxManager);

  @BeforeEach
  void setUp() {
    adminTxManager = new RecordingTransactionManager();
    adminJdbcClient = new RecordingJdbcClient(adminTxManager);
    userTxManager = new RecordingTransactionManager();
    userJdbcClient = new RecordingJdbcClient(userTxManager);
  }

  @Test
  void reconcileBootstrapEmails_emptySet_returnsZeroWithoutOpeningTransaction() {
    var repository = createRepository();

    var granted = repository.reconcileBootstrapEmails(ImmutableSet.of(), GRANTED_AT);

    assertThat(granted).isZero();
    assertThat(adminTxManager.beginCount()).isZero();
    assertThat(adminJdbcClient.executedStatements()).isEmpty();
  }

  @Test
  void reconcileBootstrapEmails_mixedCaseAndDuplicates_reconcilesInOneAdminTx() {
    adminJdbcClient.enqueueUpdate(2);
    var repository = createRepository();

    var granted =
        repository.reconcileBootstrapEmails(
            ImmutableSet.of("  OPS@Example.ORG ", "ops@example.org", "Founder@Example.org"),
            GRANTED_AT);

    assertThat(granted).isEqualTo(2);
    assertThat(adminTxManager.beginCount()).isEqualTo(1);
    assertThat(adminTxManager.commitCount()).isEqualTo(1);
    assertThat(adminTxManager.rollbackCount()).isZero();
    var statements = adminJdbcClient.executedStatements();
    assertThat(statements).hasSize(1);
    var statement = statements.getFirst();
    assertThat(statement.transactionActive()).isTrue();
    assertThat(statement.sql())
        .contains("INSERT INTO tayt_admin.instance_admins (user_id, granted_at)")
        .contains("FROM tayt_user.user_emails e")
        .contains("JOIN tayt_user.user_email_verifications v ON v.user_email_id = e.id")
        .contains("WHERE e.email IN (:emails)")
        .contains("ON CONFLICT (user_id) DO NOTHING");
    assertThat(statement.namedParams())
        .containsEntry("emails", ImmutableSet.of("ops@example.org", "founder@example.org"))
        .containsEntry("grantedAt", GRANTED_AT_UTC);
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void reconcileBootstrapEmails_invalidEmail_rejectsBeforeOpeningTransaction() {
    var repository = createRepository();

    assertThatThrownBy(
            () -> repository.reconcileBootstrapEmails(ImmutableSet.of("   "), GRANTED_AT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("bootstrapEmail");
    assertThatThrownBy(
            () -> repository.reconcileBootstrapEmails(ImmutableSet.of("not-an-email"), GRANTED_AT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("bootstrapEmail");
    assertThatThrownBy(() ->
            repository.reconcileBootstrapEmails(
                ImmutableSet.of("ops@example.org\u00A0"), GRANTED_AT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("bootstrapEmail");
    assertThatThrownBy(() ->
            repository.reconcileBootstrapEmails(ImmutableSet.of("ops@example.org\n"), GRANTED_AT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("control characters");
    assertThat(adminTxManager.beginCount()).isZero();
  }

  @Test
  void grantInstanceAdminIfVerifiedEmailMatches_matchedAndUnmatched_returnsExpectedBoolean() {
    adminJdbcClient.enqueueUpdate(1).enqueueUpdate(0);
    var repository = createRepository();

    assertThat(
            repository.grantInstanceAdminIfVerifiedEmailMatches(
                USER_ID, "  OPS@Example.ORG  ", GRANTED_AT))
        .isTrue();
    assertThat(
            repository.grantInstanceAdminIfVerifiedEmailMatches(
                USER_ID, "unverified@example.org", GRANTED_AT))
        .isFalse();
    assertThat(adminTxManager.commitCount()).isEqualTo(2);
    var statements = adminJdbcClient.executedStatements();
    assertThat(statements).hasSize(2);
    var first = statements.getFirst();
    assertThat(first.transactionActive()).isTrue();
    assertThat(first.sql())
        .contains("INSERT INTO tayt_admin.instance_admins (user_id, granted_at)")
        .contains("SELECT e.user_id, :grantedAt")
        .contains("FROM tayt_user.user_emails e")
        .contains("JOIN tayt_user.user_email_verifications v ON v.user_email_id = e.id")
        .contains("WHERE e.user_id = :userId")
        .contains("AND e.email = :email")
        .contains("ON CONFLICT (user_id) DO NOTHING");
    assertThat(first.namedParams())
        .containsEntry("userId", USER_ID.value())
        .containsEntry("email", "ops@example.org")
        .containsEntry("grantedAt", GRANTED_AT_UTC);
    assertThat(statements.get(1).namedParams())
        .containsEntry("userId", USER_ID.value())
        .containsEntry("email", "unverified@example.org")
        .containsEntry("grantedAt", GRANTED_AT_UTC);
    assertThat(adminJdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void grantInstanceAdminIfVerifiedEmailMatches_invalidEmail_rejectsBeforeOpeningTransaction() {
    var repository = createRepository();

    assertThatThrownBy(() ->
            repository.grantInstanceAdminIfVerifiedEmailMatches(
                USER_ID, "not-an-email", GRANTED_AT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("email");
    assertThat(adminTxManager.beginCount()).isZero();
  }

  @Test
  void grantInstanceAdminIfVerifiedEmailMatches_dbFailure_rollsBackAdminTransaction() {
    adminJdbcClient.enqueueFailure(new DataAccessResourceFailureException("admin pool down"));
    var repository = createRepository();

    assertThatThrownBy(() ->
            repository.grantInstanceAdminIfVerifiedEmailMatches(
                USER_ID, "ops@example.org", GRANTED_AT))
        .isInstanceOf(DataAccessResourceFailureException.class);
    assertThat(adminTxManager.beginCount()).isEqualTo(1);
    assertThat(adminTxManager.commitCount()).isZero();
    assertThat(adminTxManager.rollbackCount()).isEqualTo(1);
  }

  @Test
  void isInstanceAdmin_presentAndAbsent_executesUnderUserRlsTransaction() {
    userJdbcClient
        .enqueueScalar(USER_ID.value().toString())
        .enqueueScalar(1)
        .enqueueScalar(USER_ID.value().toString())
        .enqueueEmptyQuery();
    var repository = createRepository();

    assertThat(repository.isInstanceAdmin(USER_ID)).isTrue();
    assertThat(repository.isInstanceAdmin(USER_ID)).isFalse();
    assertThat(adminTxManager.beginCount()).isZero();
    assertThat(userTxManager.commitCount()).isEqualTo(2);
    var statements = userJdbcClient.executedStatements();
    assertThat(statements).hasSize(4);
    assertThat(statements.get(0).sql())
        .isEqualTo("SELECT set_config('tayt.current_user_id', ?, true)");
    assertThat(statements.get(1).sql())
        .contains("FROM tayt_admin.instance_admins")
        .contains("WHERE user_id = :userId");
    assertThat(statements.get(1).namedParams()).containsEntry("userId", USER_ID.value());
    assertThat(userJdbcClient.hasPendingOutcomes()).isFalse();
  }

  private InstanceAdminRepository createRepository() {
    var adminRunner = AdminTransactionRunner.create(new TransactionTemplate(adminTxManager));
    var userRlsRunner =
        UserRlsTransactionRunner.create(new TransactionTemplate(userTxManager), userJdbcClient);
    return InstanceAdminRepository.create(
        adminJdbcClient, adminRunner, userJdbcClient, userRlsRunner);
  }
}
