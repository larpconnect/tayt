package org.larpconnect.tayt.database.tx;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.larpconnect.tayt.common.id.UserId;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(MockitoExtension.class)
final class UserRlsTransactionRunnerTest {
  private static final UserId USER_ID = UserId.parse("01960b6a-7e20-7c10-8000-000000000001");

  private final JdbcClient userJdbcClient;
  private final JdbcClient.StatementSpec statementSpec;
  private final JdbcClient.MappedQuerySpec<String> querySpec;

  UserRlsTransactionRunnerTest(
      @Mock JdbcClient userJdbcClient,
      @Mock JdbcClient.StatementSpec statementSpec,
      @Mock JdbcClient.MappedQuerySpec<String> querySpec) {
    this.userJdbcClient = userJdbcClient;
    this.statementSpec = statementSpec;
    this.querySpec = querySpec;
  }

  @Test
  void executeAsUser_successfulAction_bindsLocalUserIdBeforeActionAndCommits() {
    var txManager = new RecordingTransactionManager();
    var events = new ArrayList<String>();
    stubSetConfig(
        USER_ID,
        () -> {
          assertThat(txManager.isActive()).isTrue();
          events.add("set_config");
          return USER_ID.value().toString();
        });
    var runner =
        UserRlsTransactionRunner.create(new TransactionTemplate(txManager), userJdbcClient);

    var result =
        runner.executeAsUser(
            USER_ID,
            () -> {
              assertThat(txManager.isActive()).isTrue();
              events.add("action");
              return "profile-snapshot";
            });

    assertThat(result).isEqualTo("profile-snapshot");
    assertThat(events).containsExactly("set_config", "action");
    assertThat(txManager.beginCount()).isEqualTo(1);
    assertThat(txManager.commitCount()).isEqualTo(1);
    assertThat(txManager.rollbackCount()).isZero();
    verifySetConfigOrder(USER_ID);
  }

  @Test
  void executeAsUser_actionThrows_rollsBackAfterBindingUserId() {
    var txManager = new RecordingTransactionManager();
    stubSetConfig(USER_ID, () -> USER_ID.value().toString());
    var runner =
        UserRlsTransactionRunner.create(new TransactionTemplate(txManager), userJdbcClient);

    assertThatThrownBy(() ->
            runner.executeAsUser(
                USER_ID,
                () -> {
                  throw new IllegalStateException("query failure");
                }))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("query failure");

    assertThat(txManager.beginCount()).isEqualTo(1);
    assertThat(txManager.commitCount()).isZero();
    assertThat(txManager.rollbackCount()).isEqualTo(1);
    verify(querySpec).single();
  }

  @Test
  void executeAsUser_setConfigFails_rollsBackWithoutRunningAction() {
    var txManager = new RecordingTransactionManager();
    when(userJdbcClient.sql(DefaultUserRlsTransactionRunner.SET_LOCAL_USER_ID_SQL))
        .thenReturn(statementSpec);
    when(statementSpec.param(USER_ID.value().toString())).thenReturn(statementSpec);
    when(statementSpec.query(String.class)).thenReturn(querySpec);
    when(querySpec.single())
        .thenThrow(new DataAccessResourceFailureException("connection unavailable"));
    var runner =
        UserRlsTransactionRunner.create(new TransactionTemplate(txManager), userJdbcClient);
    var actionInvoked = new AtomicBoolean(false);

    assertThatThrownBy(() ->
            runner.executeAsUser(
                USER_ID,
                () -> {
                  actionInvoked.set(true);
                  return "unreachable";
                }))
        .isInstanceOf(DataAccessResourceFailureException.class);

    assertThat(actionInvoked).isFalse();
    assertThat(txManager.beginCount()).isEqualTo(1);
    assertThat(txManager.commitCount()).isZero();
    assertThat(txManager.rollbackCount()).isEqualTo(1);
  }

  @Test
  void executeAsUser_underlyingOperationsReturnNull_throwsNullPointerException() {
    var txOps = mock(TransactionOperations.class);
    when(txOps.execute(any(TransactionCallback.class))).thenReturn(null);
    var runner = UserRlsTransactionRunner.create(txOps, userJdbcClient);

    assertThatThrownBy(() -> runner.executeAsUser(USER_ID, () -> "value"))
        .isInstanceOf(NullPointerException.class)
        .hasMessageContaining("returned null");
  }

  @Test
  void executeAsUserWithoutResult_successAndFailure_bindsUserIdAndCommitsOrRollsBack() {
    var txManager = new RecordingTransactionManager();
    var events = new ArrayList<String>();
    stubSetConfig(
        USER_ID,
        () -> {
          assertThat(txManager.isActive()).isTrue();
          events.add("set_config");
          return USER_ID.value().toString();
        });
    var runner =
        UserRlsTransactionRunner.create(new TransactionTemplate(txManager), userJdbcClient);

    runner.executeAsUserWithoutResult(USER_ID, () -> events.add("void-action"));

    assertThat(events).containsExactly("set_config", "void-action");
    assertThat(txManager.beginCount()).isEqualTo(1);
    assertThat(txManager.commitCount()).isEqualTo(1);
    assertThat(txManager.rollbackCount()).isZero();

    assertThatThrownBy(() ->
            runner.executeAsUserWithoutResult(
                USER_ID,
                () -> {
                  throw new IllegalStateException("void failure");
                }))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("void failure");

    assertThat(txManager.beginCount()).isEqualTo(2);
    assertThat(txManager.commitCount()).isEqualTo(1);
    assertThat(txManager.rollbackCount()).isEqualTo(1);
  }

  private void stubSetConfig(UserId userId, Supplier<String> responder) {
    when(userJdbcClient.sql(DefaultUserRlsTransactionRunner.SET_LOCAL_USER_ID_SQL))
        .thenReturn(statementSpec);
    when(statementSpec.param(userId.value().toString())).thenReturn(statementSpec);
    when(statementSpec.query(String.class)).thenReturn(querySpec);
    when(querySpec.single()).thenAnswer(invocation -> responder.get());
  }

  private void verifySetConfigOrder(UserId userId) {
    var order = inOrder(userJdbcClient, statementSpec, querySpec);
    order.verify(userJdbcClient).sql("SELECT set_config('tayt.current_user_id', ?, true)");
    order.verify(statementSpec).param(userId.value().toString());
    order.verify(statementSpec).query(String.class);
    order.verify(querySpec).single();
  }
}
