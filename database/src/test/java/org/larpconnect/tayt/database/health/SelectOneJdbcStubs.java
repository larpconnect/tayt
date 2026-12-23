package org.larpconnect.tayt.database.health;

import static org.mockito.Mockito.when;

import org.springframework.jdbc.core.simple.JdbcClient;

/** Shared Mockito stubbing helpers for {@code SELECT 1} {@link JdbcClient} tests. */
public final class SelectOneJdbcStubs {
  private SelectOneJdbcStubs() {}

  /** Stubs {@code SELECT 1} on the mocked {@link JdbcClient} to return {@code querySpec}. */
  public static void stubSelectOne(
      JdbcClient jdbcClient,
      JdbcClient.StatementSpec statementSpec,
      JdbcClient.MappedQuerySpec<Integer> querySpec) {
    when(jdbcClient.sql("SELECT 1")).thenReturn(statementSpec);
    when(statementSpec.query(Integer.class)).thenReturn(querySpec);
  }
}
