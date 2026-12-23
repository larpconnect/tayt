package org.larpconnect.tayt.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.larpconnect.tayt.database.health.SelectOneJdbcStubs.stubSelectOne;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.health.contributor.Status;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;

@ExtendWith(MockitoExtension.class)
final class DatabaseModuleConfigurationTest {
  private final JdbcClient jdbcClient;
  private final JdbcClient.StatementSpec statementSpec;
  private final JdbcClient.MappedQuerySpec<Integer> querySpec;

  DatabaseModuleConfigurationTest(
      @Mock JdbcClient jdbcClient,
      @Mock JdbcClient.StatementSpec statementSpec,
      @Mock JdbcClient.MappedQuerySpec<Integer> querySpec) {
    this.jdbcClient = jdbcClient;
    this.statementSpec = statementSpec;
    this.querySpec = querySpec;
  }

  @Test
  void databaseHealthIndicator_selectOneReturnsOne_reportsUpWithNoDetails() {
    stubSelectOne(jdbcClient, statementSpec, querySpec);
    when(querySpec.optional()).thenReturn(Optional.of(1));
    var configuration = new DatabaseModuleConfiguration();
    var indicator = configuration.databaseHealthIndicator(configuration.databaseProbe(jdbcClient));

    var health = indicator.health();

    assertThat(health.getStatus()).isEqualTo(Status.UP);
    assertThat(health.getDetails()).isEmpty();
  }

  @Test
  void databaseHealthIndicator_selectOneFails_reportsDownWithNoDetails() {
    stubSelectOne(jdbcClient, statementSpec, querySpec);
    when(querySpec.optional())
        .thenThrow(new DataAccessResourceFailureException("Database unreachable"));
    var configuration = new DatabaseModuleConfiguration();
    var indicator = configuration.databaseHealthIndicator(configuration.databaseProbe(jdbcClient));

    var health = indicator.health();

    assertThat(health.getStatus()).isEqualTo(Status.DOWN);
    assertThat(health.getDetails()).isEmpty();
  }
}
