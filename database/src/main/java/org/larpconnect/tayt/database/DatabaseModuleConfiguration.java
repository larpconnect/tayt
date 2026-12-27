package org.larpconnect.tayt.database;

import javax.sql.DataSource;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.health.DatabaseHealthIndicator;
import org.larpconnect.tayt.database.health.DatabaseProbe;
import org.larpconnect.tayt.database.pool.DatabaseConnectionSettings;
import org.larpconnect.tayt.database.pool.DatabasePoolFactory;
import org.larpconnect.tayt.database.tx.AdminTransactionRunner;
import org.larpconnect.tayt.database.tx.DatabaseTransactionFactory;
import org.larpconnect.tayt.database.tx.UserRlsTransactionRunner;
import org.larpconnect.tayt.database.user.PronounPresetRepository;
import org.larpconnect.tayt.database.user.UserAccountRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Explicit Spring module configuration for the {@code :database} module wiring dual lazy HikariCP
 * pools ({@code @Primary} {@code tayt_user} and {@code @AdminDatabase} {@code tayt_admin}),
 * timeout-bounded {@link JdbcClient} beans, dual {@link TransactionTemplate} runners,
 * schema-qualified auth and userland RLS repositories, and dual-pool {@code SELECT 1} health
 * probing.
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
   * Registers the system RFC 9562 {@link UuidGenerator} used to mint UUIDv7 and UUIDv4 identifiers.
   *
   * @return configured {@link UuidGenerator}
   */
  @Bean
  public UuidGenerator uuidGenerator() {
    return UuidGenerator.system();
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
   * Registers the {@link Primary} {@link JdbcTransactionManager} bound to {@code userDataSource}.
   *
   * @param userDataSource primary userland {@link DataSource}
   * @return userland {@link JdbcTransactionManager}
   */
  @Bean
  @Primary
  public JdbcTransactionManager userTransactionManager(DataSource userDataSource) {
    return DatabaseTransactionFactory.createTransactionManager(userDataSource);
  }

  /**
   * Registers the {@link AdminDatabase}-qualified {@link JdbcTransactionManager} bound to {@code
   * adminDataSource}.
   *
   * @param adminDataSource administration {@link DataSource}
   * @return administration {@link JdbcTransactionManager}
   */
  @Bean
  @AdminDatabase
  public JdbcTransactionManager adminTransactionManager(@AdminDatabase DataSource adminDataSource) {
    return DatabaseTransactionFactory.createTransactionManager(adminDataSource);
  }

  /**
   * Registers the {@link Primary} {@link TransactionTemplate} bound to {@code
   * userTransactionManager}.
   *
   * @param userTransactionManager primary userland {@link PlatformTransactionManager}
   * @return userland {@link TransactionTemplate}
   */
  @Bean
  @Primary
  public TransactionTemplate userTransactionTemplate(
      PlatformTransactionManager userTransactionManager) {
    return DatabaseTransactionFactory.createTransactionTemplate(userTransactionManager);
  }

  /**
   * Registers the {@link AdminDatabase}-qualified {@link TransactionTemplate} bound to {@code
   * adminTransactionManager}.
   *
   * @param adminTransactionManager administration {@link PlatformTransactionManager}
   * @return administration {@link TransactionTemplate}
   */
  @Bean
  @AdminDatabase
  public TransactionTemplate adminTransactionTemplate(
      @AdminDatabase PlatformTransactionManager adminTransactionManager) {
    return DatabaseTransactionFactory.createTransactionTemplate(adminTransactionManager);
  }

  /**
   * Registers the {@link AdminDatabase}-qualified {@link AdminTransactionRunner} bound to {@code
   * adminTransactionTemplate}.
   *
   * @param adminTransactionTemplate administration {@link TransactionTemplate}
   * @return configured {@link AdminTransactionRunner}
   */
  @Bean
  @AdminDatabase
  public AdminTransactionRunner adminTransactionRunner(
      @AdminDatabase TransactionTemplate adminTransactionTemplate) {
    return AdminTransactionRunner.create(adminTransactionTemplate);
  }

  /**
   * Registers the {@link Primary} {@link UserRlsTransactionRunner} bound to {@code
   * userTransactionTemplate} and {@code userJdbcClient}.
   *
   * @param userTransactionTemplate primary userland {@link TransactionTemplate}
   * @param userJdbcClient primary userland {@link JdbcClient}
   * @return configured {@link UserRlsTransactionRunner}
   */
  @Bean
  @Primary
  public UserRlsTransactionRunner userRlsTransactionRunner(
      TransactionTemplate userTransactionTemplate, JdbcClient userJdbcClient) {
    return UserRlsTransactionRunner.create(userTransactionTemplate, userJdbcClient);
  }

  /**
   * Registers the {@link AdminAuthRepository} executing schema-qualified OIDC and session
   * persistence over the {@code tayt_admin} pool.
   *
   * @param adminJdbcClient administration {@link JdbcClient}
   * @param adminTransactionRunner administration transaction runner
   * @param uuidGenerator RFC 9562 UUIDv7/UUIDv4 generator
   * @return configured {@link AdminAuthRepository}
   */
  @Bean
  public AdminAuthRepository adminAuthRepository(
      @AdminDatabase JdbcClient adminJdbcClient,
      @AdminDatabase AdminTransactionRunner adminTransactionRunner,
      UuidGenerator uuidGenerator) {
    return AdminAuthRepository.create(adminJdbcClient, adminTransactionRunner, uuidGenerator);
  }

  /**
   * Registers the {@link UserAccountRepository} executing RLS-scoped {@code tayt_user.*} reads and
   * masked profile updates over the primary {@code tayt_user} pool.
   *
   * @param userJdbcClient primary userland {@link JdbcClient}
   * @param userRlsTransactionRunner userland RLS transaction runner
   * @return configured {@link UserAccountRepository}
   */
  @Bean
  public UserAccountRepository userAccountRepository(
      JdbcClient userJdbcClient, UserRlsTransactionRunner userRlsTransactionRunner) {
    return UserAccountRepository.create(userJdbcClient, userRlsTransactionRunner);
  }

  /**
   * Registers the {@link PronounPresetRepository} reading curated {@code
   * tayt_admin.pronoun_presets} rows over the primary {@code tayt_user} pool.
   *
   * @param userJdbcClient primary userland {@link JdbcClient}
   * @return configured {@link PronounPresetRepository}
   */
  @Bean
  public PronounPresetRepository pronounPresetRepository(JdbcClient userJdbcClient) {
    return PronounPresetRepository.create(userJdbcClient);
  }

  /**
   * Registers the composite {@link DatabaseProbe} executing {@code SELECT 1} against both the
   * userland and administration {@link JdbcClient} beans.
   *
   * @param userJdbcClient primary {@code tayt_user} {@link JdbcClient}
   * @param adminJdbcClient qualified {@code tayt_admin} {@link JdbcClient}
   * @param cacheTtl ISO-8601 TTL memoizing dual-pool probe outcomes (default {@code PT1S})
   * @return cached dual-pool composite {@link DatabaseProbe}
   */
  @Bean
  public DatabaseProbe databaseProbe(
      JdbcClient userJdbcClient,
      @AdminDatabase JdbcClient adminJdbcClient,
      @Value("${tayt.database.health-probe.cache-ttl:PT1S}") String cacheTtl) {
    var composite =
        DatabaseProbe.createComposite(
            DatabaseProbe.create(userJdbcClient, USER_POOL_LABEL),
            DatabaseProbe.create(adminJdbcClient, ADMIN_POOL_LABEL));
    return DatabaseProbe.createCaching(composite, DatabaseProbe.parseCacheTtl(cacheTtl));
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
