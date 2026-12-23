package org.larpconnect.tayt.database.health;

import static org.assertj.core.api.Assertions.assertThat;
import static org.larpconnect.tayt.database.health.SelectOneJdbcStubs.stubSelectOne;
import static org.mockito.Mockito.when;

import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;

@ExtendWith(MockitoExtension.class)
final class DatabaseProbeTest {
  private final JdbcClient jdbcClient;
  private final JdbcClient.StatementSpec statementSpec;
  private final JdbcClient.MappedQuerySpec<Integer> querySpec;

  DatabaseProbeTest(
      @Mock JdbcClient jdbcClient,
      @Mock JdbcClient.StatementSpec statementSpec,
      @Mock JdbcClient.MappedQuerySpec<Integer> querySpec) {
    this.jdbcClient = jdbcClient;
    this.statementSpec = statementSpec;
    this.querySpec = querySpec;
  }

  @Test
  void isExpectedProbeValue_expectedOne_returnsTrue() {
    var probe = DefaultDatabaseProbe.create(jdbcClient);

    assertThat(probe.isExpectedProbeValue(Optional.of(1))).isTrue();
  }

  @Test
  void isExpectedProbeValue_unexpectedValue_returnsFalse() {
    var probe = DefaultDatabaseProbe.create(jdbcClient);

    assertThat(probe.isExpectedProbeValue(Optional.of(0))).isFalse();
  }

  @Test
  void isExpectedProbeValue_empty_returnsFalse() {
    var probe = DefaultDatabaseProbe.create(jdbcClient);

    assertThat(probe.isExpectedProbeValue(Optional.empty())).isFalse();
  }

  @Test
  void isAvailable_selectOneReturnsOne_returnsTrue() {
    stubSelectOne(jdbcClient, statementSpec, querySpec);
    when(querySpec.optional()).thenReturn(Optional.of(1));
    var probe = DatabaseProbe.create(jdbcClient);

    assertThat(probe.isAvailable()).isTrue();
  }

  @Test
  void isAvailable_selectOneReturnsUnexpectedValue_returnsFalse() {
    stubSelectOne(jdbcClient, statementSpec, querySpec);
    when(querySpec.optional()).thenReturn(Optional.of(0));
    var probe = DatabaseProbe.create(jdbcClient);

    assertThat(probe.isAvailable()).isFalse();
  }

  @Test
  void isAvailable_selectOneReturnsEmptyResult_returnsFalse() {
    stubSelectOne(jdbcClient, statementSpec, querySpec);
    when(querySpec.optional()).thenReturn(Optional.empty());
    var probe = DatabaseProbe.create(jdbcClient);

    assertThat(probe.isAvailable()).isFalse();
  }

  @Test
  void isAvailable_dataAccessExceptionThrown_returnsFalseWithoutPropagating() {
    stubSelectOne(jdbcClient, statementSpec, querySpec);
    when(querySpec.optional())
        .thenThrow(new DataAccessResourceFailureException("Database unreachable"));
    var probe = DatabaseProbe.create(jdbcClient);

    assertThat(probe.isAvailable()).isFalse();
  }
}
