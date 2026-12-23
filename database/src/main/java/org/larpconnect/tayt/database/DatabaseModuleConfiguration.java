package org.larpconnect.tayt.database;

import javax.sql.DataSource;
import org.larpconnect.tayt.database.health.DatabaseHealthIndicator;
import org.larpconnect.tayt.database.health.DatabaseProbe;
import org.larpconnect.tayt.database.pool.DatabaseConnectionSettings;
import org.larpconnect.tayt.database.pool.DatabasePoolFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Explicit Spring module configuration for the {@code :database} module wiring dual lazy HikariCP
 * pools ({@code @Primary} {@code tayt_user} and {@code @AdminDatabase} {@code tayt_admin}),
 * timeout-bounded {@link JdbcClient} beans, and dual-pool {@code SELECT 1} health probing.
 */
@Configuration(proxyBeanMethods = false)
public final class DatabaseModuleConfiguration {
  private static final String USER_POOL_LABEL = "tayt_user";
  private static final String ADMIN_POOL_LABEL = "tayt_admin";

  /**
   * Binds immutable dual-pool connection settings from {@code tayt.database.*} properties.
   *
   * @param jdbcUrl shared PostgreSQL JDBC URL
   * @param userUsername userland PostgreSQL role username
   * @param userPassword userland PostgreSQL role password
   * @param adminUsername administration PostgreSQL role username
   * @param adminPassword administration PostgreSQL role password
   * @param initializationFailTimeout HikariCP {@code initializationFailTimeout} in milliseconds
   * @param connectionTimeoutMs HikariCP connection timeout in milliseconds
   * @param validationTimeoutMs HikariCP validation timeout in milliseconds
   * @param queryTimeoutSeconds default JDBC statement query timeout in seconds
   * @param userMaxPoolSize maximum HikariCP pool size for {@code tayt_user}
   * @param adminMaxPoolSize maximum HikariCP pool size for {@code tayt_admin}
   * @return immutable {@link DatabaseConnectionSettings}
   */
  @Bean
  public DatabaseConnectionSettings databaseConnectionSettings(
      @Value("${tayt.database.url:jdbc:postgresql://localhost:5432/tayt}") String jdbcUrl,
      @Value("${tayt.database.user.username:tayt_user}") String userUsername,
      @Value("${tayt.database.user.password:}") String userPassword,
      @Value("${tayt.database.admin.username:tayt_admin}") String adminUsername,
      @Value("${tayt.database.admin.password:}") String adminPassword,
      @Value("${tayt.database.hikari.initialization-fail-timeout:-1}")
          long initializationFailTimeout,
      @Value("${tayt.database.hikari.connection-timeout-ms:2000}") long connectionTimeoutMs,
      @Value("${tayt.database.hikari.validation-timeout-ms:1000}") long validationTimeoutMs,
      @Value("${tayt.database.query-timeout-seconds:2}") int queryTimeoutSeconds,
      @Value("${tayt.database.user.max-pool-size:10}") int userMaxPoolSize,
      @Value("${tayt.database.admin.max-pool-size:5}") int adminMaxPoolSize) {
    return new DatabaseConnectionSettings(
        jdbcUrl,
        userUsername,
        userPassword,
        adminUsername,
        adminPassword,
        initializationFailTimeout,
        connectionTimeoutMs,
        validationTimeoutMs,
        queryTimeoutSeconds,
        userMaxPoolSize,
        adminMaxPoolSize);
  }

  /**
   * Registers the stateless {@link DatabasePoolFactory}.
   *
   * @return configured {@link DatabasePoolFactory}
   */
  @Bean
  public DatabasePoolFactory databasePoolFactory() {
    return DatabasePoolFactory.create();
  }

  /**
   * Registers the {@link Primary} managed lazy {@link DataSource} for {@code tayt_user} userland
   * traffic.
   *
   * @param poolFactory factory creating managed lazy HikariCP pools
   * @param settings immutable connection settings
   * @return managed lazy userland {@link DataSource}
   */
  @Bean
  @Primary
  public DataSource userDataSource(
      DatabasePoolFactory poolFactory, DatabaseConnectionSettings settings) {
    return poolFactory.createLazyDataSource(settings.userPoolSettings());
  }

  /**
   * Registers the {@link AdminDatabase}-qualified managed lazy {@link DataSource} for {@code
   * tayt_admin} administration traffic.
   *
   * @param poolFactory factory creating managed lazy HikariCP pools
   * @param settings immutable connection settings
   * @return managed lazy administration {@link DataSource}
   */
  @Bean
  @AdminDatabase
  public DataSource adminDataSource(
      DatabasePoolFactory poolFactory, DatabaseConnectionSettings settings) {
    return poolFactory.createLazyDataSource(settings.adminPoolSettings());
  }

  /**
   * Registers the {@link Primary} {@link JdbcClient} bound to the userland {@link DataSource}.
   *
   * @param poolFactory factory creating timeout-bounded JDBC clients
   * @param userDataSource primary userland {@link DataSource}
   * @param settings immutable connection settings supplying the query timeout
   * @return configured userland {@link JdbcClient}
   */
  @Bean
  @Primary
  public JdbcClient userJdbcClient(
      DatabasePoolFactory poolFactory,
      DataSource userDataSource,
      DatabaseConnectionSettings settings) {
    return poolFactory.createJdbcClient(userDataSource, settings.queryTimeoutSeconds());
  }

  /**
   * Registers the {@link AdminDatabase}-qualified {@link JdbcClient} bound to the administration
   * {@link DataSource}.
   *
   * @param poolFactory factory creating timeout-bounded JDBC clients
   * @param adminDataSource administration {@link DataSource}
   * @param settings immutable connection settings supplying the query timeout
   * @return configured administration {@link JdbcClient}
   */
  @Bean
  @AdminDatabase
  public JdbcClient adminJdbcClient(
      DatabasePoolFactory poolFactory,
      @AdminDatabase DataSource adminDataSource,
      DatabaseConnectionSettings settings) {
    return poolFactory.createJdbcClient(adminDataSource, settings.queryTimeoutSeconds());
  }

  /**
   * Registers the composite {@link DatabaseProbe} executing {@code SELECT 1} against both the
   * userland and administration {@link JdbcClient} beans.
   *
   * @param userJdbcClient primary {@code tayt_user} {@link JdbcClient}
   * @param adminJdbcClient qualified {@code tayt_admin} {@link JdbcClient}
   * @return dual-pool composite {@link DatabaseProbe}
   */
  @Bean
  public DatabaseProbe databaseProbe(
      JdbcClient userJdbcClient, @AdminDatabase JdbcClient adminJdbcClient) {
    return DatabaseProbe.createComposite(
        DatabaseProbe.create(userJdbcClient, USER_POOL_LABEL),
        DatabaseProbe.create(adminJdbcClient, ADMIN_POOL_LABEL));
  }

  /**
   * Registers the {@link DatabaseHealthIndicator} contributed as {@code database}.
   *
   * @param databaseProbe dual-pool connectivity probe
   * @return configured {@link DatabaseHealthIndicator}
   */
  @Bean("databaseHealthIndicator")
  public DatabaseHealthIndicator databaseHealthIndicator(DatabaseProbe databaseProbe) {
    return DatabaseHealthIndicator.create(databaseProbe);
  }
}
