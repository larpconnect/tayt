package org.larpconnect.tayt.database.pool;

import com.google.errorprone.annotations.Immutable;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Stateless factory creating lazy, non-fatal HikariCP {@link DataSource} pools and timeout-bounded
 * {@link JdbcClient} instances.
 */
@Immutable
public final class DatabasePoolFactory {
  static final String POSTGRESQL_DRIVER_CLASS_NAME = "org.postgresql.Driver";

  private DatabasePoolFactory() {}

  /**
   * Creates a stateless {@link DatabasePoolFactory}.
   *
   * @return new {@link DatabasePoolFactory}
   */
  public static DatabasePoolFactory create() {
    return new DatabasePoolFactory();
  }

  /**
   * Creates a managed lazy {@link DataSource} wrapping a configured {@link HikariDataSource} so
   * connections are acquired lazily and the underlying pool closes cleanly on Spring shutdown.
   *
   * @param settings immutable pool configuration
   * @return managed lazy {@link DataSource}
   */
  public DataSource createLazyDataSource(DatabasePoolSettings settings) {
    var hikariDataSource = createHikariDataSource(settings);
    return wrapManagedLazy(hikariDataSource);
  }

  /**
   * Creates a {@link JdbcClient} backed by a {@link JdbcTemplate} configured with the given query
   * timeout.
   *
   * @param dataSource data source backing JDBC execution
   * @param queryTimeoutSeconds per-statement query timeout in seconds
   * @return configured {@link JdbcClient}
   */
  public JdbcClient createJdbcClient(DataSource dataSource, int queryTimeoutSeconds) {
    var jdbcTemplate = createJdbcTemplate(dataSource, queryTimeoutSeconds);
    return wrapJdbcClient(jdbcTemplate);
  }

  HikariDataSource createHikariDataSource(DatabasePoolSettings settings) {
    var config = configureHikariConfig(instantiateHikariConfig(), settings);
    return instantiateHikariDataSource(config);
  }

  ManagedLazyDataSource wrapManagedLazy(HikariDataSource targetDataSource) {
    return ManagedLazyDataSource.create(targetDataSource);
  }

  JdbcTemplate createJdbcTemplate(DataSource dataSource, int queryTimeoutSeconds) {
    return configureJdbcTemplate(instantiateJdbcTemplate(dataSource), queryTimeoutSeconds);
  }

  private HikariConfig instantiateHikariConfig() {
    return new HikariConfig();
  }

  private HikariConfig configureHikariConfig(HikariConfig config, DatabasePoolSettings settings) {
    config.setDriverClassName(POSTGRESQL_DRIVER_CLASS_NAME);
    config.setPoolName(settings.poolName());
    config.setJdbcUrl(settings.jdbcUrl());
    config.setUsername(settings.username());
    config.setPassword(settings.password());
    config.setInitializationFailTimeout(settings.initializationFailTimeout());
    config.setConnectionTimeout(settings.connectionTimeoutMs());
    config.setValidationTimeout(settings.validationTimeoutMs());
    config.setMaximumPoolSize(settings.maximumPoolSize());
    config.setMinimumIdle(settings.minimumIdle());
    return config;
  }

  private HikariDataSource instantiateHikariDataSource(HikariConfig config) {
    return new HikariDataSource(config);
  }

  private JdbcTemplate instantiateJdbcTemplate(DataSource dataSource) {
    return new JdbcTemplate(dataSource);
  }

  private JdbcTemplate configureJdbcTemplate(JdbcTemplate jdbcTemplate, int queryTimeoutSeconds) {
    jdbcTemplate.setQueryTimeout(queryTimeoutSeconds);
    return jdbcTemplate;
  }

  private JdbcClient wrapJdbcClient(JdbcTemplate jdbcTemplate) {
    return JdbcClient.create(jdbcTemplate);
  }
}
