package org.larpconnect.tayt.database.tx;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLType;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.KeyHolder;

/**
 * Lightweight recording {@link JdbcClient} double for Layer 1 repository unit tests without
 * Testcontainers. Executes real {@link RowMapper} instances against queued {@link ResultSet} stubs
 * and records every executed SQL statement, bound parameter, and active-transaction flag.
 */
public final class RecordingJdbcClient implements JdbcClient {
  private final BooleanSupplier transactionActiveSupplier;
  private final List<ExecutedStatement> executedStatements = new ArrayList<>();
  private final Deque<QueuedAction> outcomes = new ArrayDeque<>();

  /** Creates a recording client observing transaction activity from {@code txManager}. */
  public RecordingJdbcClient(RecordingTransactionManager txManager) {
    this.transactionActiveSupplier = txManager::isActive;
  }

  /** Queues a single-row {@link ResultSet} to pass through the caller's {@link RowMapper}. */
  public RecordingJdbcClient enqueueQueryRow(ResultSet row) {
    outcomes.addLast(new QueryRowAction(row));
    return this;
  }

  /** Queues multiple {@link ResultSet} rows to pass through the caller's {@link RowMapper}. */
  public RecordingJdbcClient enqueueQueryRows(List<ResultSet> rows) {
    outcomes.addLast(new QueryRowsAction(ImmutableList.copyOf(rows)));
    return this;
  }

  /** Queues an empty query result. */
  public RecordingJdbcClient enqueueEmptyQuery() {
    outcomes.addLast(new EmptyQueryAction());
    return this;
  }

  /** Queues a single scalar value for {@code query(Class)} calls (such as {@code set_config}). */
  public RecordingJdbcClient enqueueScalar(Object value) {
    outcomes.addLast(new ScalarAction(value));
    return this;
  }

  /** Queues an {@code update()} affected-row count. */
  public RecordingJdbcClient enqueueUpdate(int affectedRows) {
    outcomes.addLast(new UpdateAction(affectedRows));
    return this;
  }

  /** Queues an exception thrown when the next query or update executes. */
  public RecordingJdbcClient enqueueFailure(RuntimeException failure) {
    outcomes.addLast(new FailureAction(failure));
    return this;
  }

  /** Returns an immutable snapshot of all executed SQL statements in execution order. */
  public ImmutableList<ExecutedStatement> executedStatements() {
    return ImmutableList.copyOf(executedStatements);
  }

  /** Returns whether all queued outcomes have been consumed. */
  public boolean hasPendingOutcomes() {
    return !outcomes.isEmpty();
  }

  @Override
  public StatementSpec sql(String sql) {
    return new RecordingStatementSpec(sql);
  }

  private QueuedAction nextAction(ExecutedStatement statement) {
    executedStatements.add(statement);
    if (outcomes.isEmpty()) {
      throw new IllegalStateException("No queued outcome for SQL: " + statement.sql());
    }
    return outcomes.removeFirst();
  }

  /** Immutable record capturing one executed JDBC statement and its parameters. */
  public record ExecutedStatement(
      String sql,
      ImmutableMap<String, Object> namedParams,
      ImmutableList<Object> positionalParams,
      boolean transactionActive) {}

  private sealed interface QueuedAction
      permits QueryRowAction,
          QueryRowsAction,
          EmptyQueryAction,
          ScalarAction,
          UpdateAction,
          FailureAction {
    default <T> List<@Nullable T> executeScalar(Class<T> mappedClass) {
      throw new IllegalStateException("Unexpected action for scalar query: " + this);
    }

    default <T extends @Nullable Object> List<T> executeMapped(RowMapper<T> rowMapper) {
      throw new IllegalStateException("Unexpected action for mapped query: " + this);
    }

    default int executeUpdate() {
      throw new IllegalStateException("Unexpected action for update: " + this);
    }
  }

  private static final class QueryRowAction implements QueuedAction {
    private final ResultSet row;

    private QueryRowAction(ResultSet row) {
      this.row = row;
    }

    @Override
    public <T extends @Nullable Object> List<T> executeMapped(RowMapper<T> rowMapper) {
      try {
        return List.of(rowMapper.mapRow(row, 0));
      } catch (SQLException ex) {
        throw new IllegalStateException("Test ResultSet threw SQLException", ex);
      }
    }
  }

  private static final class QueryRowsAction implements QueuedAction {
    private final ImmutableList<ResultSet> rows;

    private QueryRowsAction(ImmutableList<ResultSet> rows) {
      this.rows = rows;
    }

    @Override
    public <T extends @Nullable Object> List<T> executeMapped(RowMapper<T> rowMapper) {
      var mapped = new ArrayList<T>(rows.size());
      try {
        for (int index = 0; index < rows.size(); index++) {
          mapped.add(rowMapper.mapRow(rows.get(index), index));
        }
        return List.copyOf(mapped);
      } catch (SQLException ex) {
        throw new IllegalStateException("Test ResultSet threw SQLException", ex);
      }
    }
  }

  private static final class EmptyQueryAction implements QueuedAction {
    @Override
    public <T> List<@Nullable T> executeScalar(Class<T> mappedClass) {
      return List.of();
    }

    @Override
    public <T extends @Nullable Object> List<T> executeMapped(RowMapper<T> rowMapper) {
      return List.of();
    }
  }

  private static final class ScalarAction implements QueuedAction {
    private final Object value;

    private ScalarAction(Object value) {
      this.value = value;
    }

    @Override
    public <T> List<@Nullable T> executeScalar(Class<T> mappedClass) {
      return List.<@Nullable T>of(mappedClass.cast(value));
    }
  }

  private static final class UpdateAction implements QueuedAction {
    private final int affectedRows;

    private UpdateAction(int affectedRows) {
      this.affectedRows = affectedRows;
    }

    @Override
    public int executeUpdate() {
      return affectedRows;
    }
  }

  private static final class FailureAction implements QueuedAction {
    private final RuntimeException failure;

    private FailureAction(RuntimeException failure) {
      this.failure = failure;
    }

    @Override
    public <T> List<@Nullable T> executeScalar(Class<T> mappedClass) {
      throw failure;
    }

    @Override
    public <T extends @Nullable Object> List<T> executeMapped(RowMapper<T> rowMapper) {
      throw failure;
    }

    @Override
    public int executeUpdate() {
      throw failure;
    }
  }

  private final class RecordingStatementSpec implements StatementSpec {
    private final String sql;
    private final Map<String, Object> namedParams = new LinkedHashMap<>();
    private final List<Object> positionalParams = new ArrayList<>();

    private RecordingStatementSpec(String sql) {
      this.sql = sql;
    }

    @Override
    public StatementSpec withFetchSize(int fetchSize) {
      return this;
    }

    @Override
    public StatementSpec withMaxRows(int maxRows) {
      return this;
    }

    @Override
    public StatementSpec withQueryTimeout(int queryTimeout) {
      return this;
    }

    @Override
    public StatementSpec param(@Nullable Object value) {
      if (value == null) {
        throw new IllegalArgumentException("positional param must not be null");
      }
      positionalParams.add(value);
      return this;
    }

    @Override
    public StatementSpec param(int jdbcIndex, @Nullable Object value) {
      throw new UnsupportedOperationException("Indexed param not supported in test double");
    }

    @Override
    public StatementSpec param(int jdbcIndex, @Nullable Object value, int sqlType) {
      throw new UnsupportedOperationException("Typed indexed param not supported in test double");
    }

    @Override
    public StatementSpec param(int jdbcIndex, @Nullable Object value, SQLType sqlType) {
      throw new UnsupportedOperationException("SQLType indexed param not supported in test double");
    }

    @Override
    public StatementSpec param(String name, @Nullable Object value) {
      if (value == null) {
        throw new IllegalArgumentException("named param " + name + " must not be null");
      }
      namedParams.put(name, value);
      return this;
    }

    @Override
    public StatementSpec param(String name, @Nullable Object value, int sqlType) {
      throw new UnsupportedOperationException("Typed named param not supported in test double");
    }

    @Override
    public StatementSpec param(String name, @Nullable Object value, SQLType sqlType) {
      throw new UnsupportedOperationException("SQLType named param not supported in test double");
    }

    @Override
    public StatementSpec params(Object... values) {
      throw new UnsupportedOperationException("Varargs params not supported in test double");
    }

    @Override
    public StatementSpec params(List<?> values) {
      throw new UnsupportedOperationException("List params not supported in test double");
    }

    @Override
    public StatementSpec params(Map<String, ?> paramMap) {
      throw new UnsupportedOperationException("Map params not supported in test double");
    }

    @Override
    public StatementSpec paramSource(Object namedParamObject) {
      throw new UnsupportedOperationException("Bean paramSource not supported in test double");
    }

    @Override
    public StatementSpec paramSource(SqlParameterSource namedParamSource) {
      throw new UnsupportedOperationException("SqlParameterSource not supported in test double");
    }

    @Override
    public ResultQuerySpec query() {
      throw new UnsupportedOperationException("Untyped query() not supported in test double");
    }

    @Override
    public <T> MappedQuerySpec<@Nullable T> query(Class<T> mappedClass) {
      return new RecordingMappedQuerySpec<@Nullable T>(
          () -> nextAction(snapshot()).executeScalar(mappedClass));
    }

    @Override
    public <T extends @Nullable Object> MappedQuerySpec<T> query(RowMapper<T> rowMapper) {
      return new RecordingMappedQuerySpec<>(() -> nextAction(snapshot()).executeMapped(rowMapper));
    }

    @Override
    public void query(RowCallbackHandler rch) {
      throw new UnsupportedOperationException("RowCallbackHandler not supported in test double");
    }

    @Override
    public <T extends @Nullable Object> T query(ResultSetExtractor<T> rse) {
      throw new UnsupportedOperationException("ResultSetExtractor not supported in test double");
    }

    @Override
    public int update() {
      return nextAction(snapshot()).executeUpdate();
    }

    @Override
    public int update(KeyHolder generatedKeyHolder) {
      throw new UnsupportedOperationException("KeyHolder update not supported in test double");
    }

    @Override
    public int update(KeyHolder generatedKeyHolder, String... keyColumnNames) {
      throw new UnsupportedOperationException(
          "KeyHolder column update not supported in test double");
    }

    @Override
    public BatchSpec batch() {
      throw new UnsupportedOperationException("BatchSpec not supported in test double");
    }

    private ExecutedStatement snapshot() {
      return new ExecutedStatement(
          sql,
          ImmutableMap.copyOf(namedParams),
          ImmutableList.copyOf(positionalParams),
          transactionActiveSupplier.getAsBoolean());
    }
  }

  private static final class RecordingMappedQuerySpec<T extends @Nullable Object>
      implements MappedQuerySpec<T> {
    private final Supplier<List<T>> executor;

    private RecordingMappedQuerySpec(Supplier<List<T>> executor) {
      this.executor = executor;
    }

    @Override
    public Stream<T> stream() {
      return executor.get().stream();
    }

    @Override
    public List<T> list() {
      return executor.get();
    }
  }
}
