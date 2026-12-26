package org.larpconnect.tayt.database.tx;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;

final class AdminTransactionRunnerTest {
  @Test
  void execute_successfulAction_runsInsideTransactionAndCommits() {
    var txManager = new RecordingTransactionManager();
    var runner = AdminTransactionRunner.create(new TransactionTemplate(txManager));

    var result =
        runner.execute(() -> {
          assertThat(txManager.isActive()).isTrue();
          return "committed-value";
        });

    assertThat(result).isEqualTo("committed-value");
    assertThat(txManager.beginCount()).isEqualTo(1);
    assertThat(txManager.commitCount()).isEqualTo(1);
    assertThat(txManager.rollbackCount()).isZero();
    assertThat(txManager.isActive()).isFalse();
  }

  @Test
  void execute_actionThrows_rollsBackTransactionAndPropagatesException() {
    var txManager = new RecordingTransactionManager();
    var runner = AdminTransactionRunner.create(new TransactionTemplate(txManager));

    assertThatThrownBy(() ->
            runner.execute(() -> {
              assertThat(txManager.isActive()).isTrue();
              throw new IllegalStateException("boom");
            }))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("boom");

    assertThat(txManager.beginCount()).isEqualTo(1);
    assertThat(txManager.commitCount()).isZero();
    assertThat(txManager.rollbackCount()).isEqualTo(1);
    assertThat(txManager.isActive()).isFalse();
  }

  @Test
  void execute_underlyingOperationsReturnNull_throwsNullPointerException() {
    var txOps = mock(TransactionOperations.class);
    when(txOps.execute(any(TransactionCallback.class))).thenReturn(null);
    var runner = AdminTransactionRunner.create(txOps);

    assertThatThrownBy(() -> runner.execute(() -> "value"))
        .isInstanceOf(NullPointerException.class)
        .hasMessageContaining("returned null");
  }

  @Test
  void executeWithoutResult_successAndFailure_commitsOrRollsBack() {
    var txManager = new RecordingTransactionManager();
    var runner = AdminTransactionRunner.create(new TransactionTemplate(txManager));

    runner.executeWithoutResult(() -> assertThat(txManager.isActive()).isTrue());

    assertThat(txManager.beginCount()).isEqualTo(1);
    assertThat(txManager.commitCount()).isEqualTo(1);
    assertThat(txManager.rollbackCount()).isZero();

    assertThatThrownBy(() ->
            runner.executeWithoutResult(() -> {
              assertThat(txManager.isActive()).isTrue();
              throw new IllegalArgumentException("failed");
            }))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("failed");

    assertThat(txManager.beginCount()).isEqualTo(2);
    assertThat(txManager.commitCount()).isEqualTo(1);
    assertThat(txManager.rollbackCount()).isEqualTo(1);
  }

  @Test
  void databaseTransactionFactory_suppliedCollaborators_bindsManagerAndTemplateStrictly() {
    var dataSource = mock(DataSource.class);

    var txManager = DatabaseTransactionFactory.createTransactionManager(dataSource);
    var template = DatabaseTransactionFactory.createTransactionTemplate(txManager);

    assertThat(txManager.getDataSource()).isSameAs(dataSource);
    assertThat(template.getTransactionManager()).isSameAs(txManager);
  }
}
