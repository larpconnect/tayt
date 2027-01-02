package org.larpconnect.tayt.database;

import javax.sql.DataSource;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.health.DatabaseHealthIndicator;
import org.larpconnect.tayt.database.health.DatabaseProbe;
import org.larpconnect.tayt.database.pool.DatabaseConnectionSettings;
import org.larpconnect.tayt.database.pool.DatabasePoolFactory;
import org.larpconnect.tayt.database.studio.InstanceAdminRepository;
import org.larpconnect.tayt.database.studio.StudioInviteRepository;
import org.larpconnect.tayt.database.studio.StudioRepository;
import org.larpconnect.tayt.database.studio.StudioRequestRepository;
import org.larpconnect.tayt.database.tx.AdminTransactionRunner;
import org.larpconnect.tayt.database.tx.DatabaseTransactionFactory;
import org.larpconnect.tayt.database.tx.UserRlsTransactionRunner;
import org.larpconnect.tayt.database.user.PronounPresetRepository;
import org.larpconnect.tayt.database.user.UserAccountRepository;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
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
@EnableConfigurationProperties(DatabaseProperties.class)
public final class DatabaseModuleConfiguration {
  private static final String USER_POOL_LABEL = "tayt_user";
  private static final String ADMIN_POOL_LABEL = "tayt_admin";

  /**
   * Projects bound {@code tayt.database.*} properties into immutable {@link
   * DatabaseConnectionSettings}.
   *
   * @param properties bound {@code tayt.database.*} configuration properties
   * @return immutable {@link DatabaseConnectionSettings}
   */
  @Bean
  public DatabaseConnectionSettings databaseConnectionSettings(DatabaseProperties properties) {
    return properties.toConnectionSettings();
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
   * Registers the {@link InstanceAdminRepository} reconciling {@code tayt_admin.instance_admins}
   * grants on {@code tayt_admin} and reading own-row admin status under {@code tayt_user} RLS.
   *
   * @param adminJdbcClient administration {@link JdbcClient}
   * @param adminTransactionRunner administration transaction runner
   * @param userJdbcClient primary userland {@link JdbcClient}
   * @param userRlsTransactionRunner userland RLS transaction runner
   * @return configured {@link InstanceAdminRepository}
   */
  @Bean
  public InstanceAdminRepository instanceAdminRepository(
      @AdminDatabase JdbcClient adminJdbcClient,
      @AdminDatabase AdminTransactionRunner adminTransactionRunner,
      JdbcClient userJdbcClient,
      UserRlsTransactionRunner userRlsTransactionRunner) {
    return InstanceAdminRepository.create(
        adminJdbcClient, adminTransactionRunner, userJdbcClient, userRlsTransactionRunner);
  }

  /**
   * Registers the {@link StudioRepository} executing atomic {@code tayt_admin} Studio creation and
   * RLS-scoped {@code tayt_user} Studio listing and lookup.
   *
   * @param adminJdbcClient administration {@link JdbcClient}
   * @param adminTransactionRunner administration transaction runner
   * @param userJdbcClient primary userland {@link JdbcClient}
   * @param userRlsTransactionRunner userland RLS transaction runner
   * @return configured {@link StudioRepository}
   */
  @Bean
  public StudioRepository studioRepository(
      @AdminDatabase JdbcClient adminJdbcClient,
      @AdminDatabase AdminTransactionRunner adminTransactionRunner,
      JdbcClient userJdbcClient,
      UserRlsTransactionRunner userRlsTransactionRunner) {
    return StudioRepository.create(
        adminJdbcClient, adminTransactionRunner, userJdbcClient, userRlsTransactionRunner);
  }

  /**
   * Registers the {@link StudioInviteRepository} executing schema-qualified {@code tayt_admin}
   * Studio invite minting, newest-first cursor pagination, idempotent revocation, and non-PII
   * inspection.
   *
   * @param adminJdbcClient administration {@link JdbcClient}
   * @param adminTransactionRunner administration transaction runner
   * @return configured {@link StudioInviteRepository}
   */
  @Bean
  public StudioInviteRepository studioInviteRepository(
      @AdminDatabase JdbcClient adminJdbcClient,
      @AdminDatabase AdminTransactionRunner adminTransactionRunner) {
    return StudioInviteRepository.create(adminJdbcClient, adminTransactionRunner);
  }

  /**
   * Registers the {@link StudioRequestRepository} executing RLS-scoped {@code tayt_user}
   * own-request reads and {@code tayt_admin} Studio request submission, moderation queue listing,
   * cancellation, approval, and rejection.
   *
   * @param adminJdbcClient administration {@link JdbcClient}
   * @param adminTransactionRunner administration transaction runner
   * @param userJdbcClient primary userland {@link JdbcClient}
   * @param userRlsTransactionRunner userland RLS transaction runner
   * @return configured {@link StudioRequestRepository}
   */
  @Bean
  public StudioRequestRepository studioRequestRepository(
      @AdminDatabase JdbcClient adminJdbcClient,
      @AdminDatabase AdminTransactionRunner adminTransactionRunner,
      JdbcClient userJdbcClient,
      UserRlsTransactionRunner userRlsTransactionRunner) {
    return StudioRequestRepository.create(
        adminJdbcClient, adminTransactionRunner, userJdbcClient, userRlsTransactionRunner);
  }

  /**
   * Registers the composite {@link DatabaseProbe} executing {@code SELECT 1} against both the
   * userland and administration {@link JdbcClient} beans.
   *
   * @param userJdbcClient primary {@code tayt_user} {@link JdbcClient}
   * @param adminJdbcClient qualified {@code tayt_admin} {@link JdbcClient}
   * @param properties bound {@code tayt.database.*} properties supplying the probe cache TTL
   * @return cached dual-pool composite {@link DatabaseProbe}
   */
  @Bean
  public DatabaseProbe databaseProbe(
      JdbcClient userJdbcClient,
      @AdminDatabase JdbcClient adminJdbcClient,
      DatabaseProperties properties) {
    var composite =
        DatabaseProbe.createComposite(
            DatabaseProbe.create(userJdbcClient, USER_POOL_LABEL),
            DatabaseProbe.create(adminJdbcClient, ADMIN_POOL_LABEL));
    return DatabaseProbe.createCaching(composite, properties.validatedHealthProbeCacheTtl());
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
