package org.larpconnect.tayt.database;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.larpconnect.tayt.database.health.SelectOneJdbcStubs.stubSelectOne;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.zaxxer.hikari.HikariDataSource;
import java.time.Duration;
import java.util.Map;
import java.util.Optional;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.health.DatabaseHealthIndicator;
import org.larpconnect.tayt.database.health.DatabaseProbe;
import org.larpconnect.tayt.database.pool.DatabaseConnectionSettings;
import org.larpconnect.tayt.database.studio.InstanceAdminRepository;
import org.larpconnect.tayt.database.studio.StudioInviteRepository;
import org.larpconnect.tayt.database.studio.StudioRepository;
import org.larpconnect.tayt.database.studio.StudioRequestRepository;
import org.larpconnect.tayt.database.tx.AdminTransactionRunner;
import org.larpconnect.tayt.database.tx.UserRlsTransactionRunner;
import org.larpconnect.tayt.database.user.PronounPresetRepository;
import org.larpconnect.tayt.database.user.UserAccountRepository;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.BeanCreationException;
import org.springframework.boot.health.contributor.Status;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.LazyConnectionDataSourceProxy;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@ExtendWith(MockitoExtension.class)
final class DatabaseModuleConfigurationTest {
  private final JdbcClient userJdbcClient;
  private final JdbcClient.StatementSpec userStatementSpec;
  private final JdbcClient.MappedQuerySpec<Integer> userQuerySpec;
  private final JdbcClient adminJdbcClient;
  private final JdbcClient.StatementSpec adminStatementSpec;
  private final JdbcClient.MappedQuerySpec<Integer> adminQuerySpec;

  DatabaseModuleConfigurationTest(
      @Mock JdbcClient userJdbcClient,
      @Mock JdbcClient.StatementSpec userStatementSpec,
      @Mock JdbcClient.MappedQuerySpec<Integer> userQuerySpec,
      @Mock JdbcClient adminJdbcClient,
      @Mock JdbcClient.StatementSpec adminStatementSpec,
      @Mock JdbcClient.MappedQuerySpec<Integer> adminQuerySpec) {
    this.userJdbcClient = userJdbcClient;
    this.userStatementSpec = userStatementSpec;
    this.userQuerySpec = userQuerySpec;
    this.adminJdbcClient = adminJdbcClient;
    this.adminStatementSpec = adminStatementSpec;
    this.adminQuerySpec = adminQuerySpec;
  }

  @Test
  void databaseHealthIndicator_bothPoolsReturnOne_reportsUpWithNoDetails() {
    stubSelectOne(userJdbcClient, userStatementSpec, userQuerySpec);
    stubSelectOne(adminJdbcClient, adminStatementSpec, adminQuerySpec);
    when(userQuerySpec.optional()).thenReturn(Optional.of(1));
    when(adminQuerySpec.optional()).thenReturn(Optional.of(1));
    var configuration = new DatabaseModuleConfiguration();
    var indicator =
        configuration.databaseHealthIndicator(
            configuration.databaseProbe(
                userJdbcClient, adminJdbcClient, defaultDatabaseProperties()));

    var health = indicator.health();

    assertThat(health.getStatus()).isEqualTo(Status.UP);
    assertThat(health.getDetails()).isEmpty();
  }

  @Test
  void databaseHealthIndicator_userPoolFails_shortCircuitsAdminAndReportsDownWithNoDetails() {
    stubSelectOne(userJdbcClient, userStatementSpec, userQuerySpec);
    when(userQuerySpec.optional())
        .thenThrow(new DataAccessResourceFailureException("User database unreachable"));
    var configuration = new DatabaseModuleConfiguration();
    var indicator =
        configuration.databaseHealthIndicator(
            configuration.databaseProbe(
                userJdbcClient, adminJdbcClient, defaultDatabaseProperties()));

    var health = indicator.health();

    assertThat(health.getStatus()).isEqualTo(Status.DOWN);
    assertThat(health.getDetails()).isEmpty();
    verifyNoInteractions(adminJdbcClient);
  }

  @Test
  void databaseHealthIndicator_adminPoolFails_reportsDownWithNoDetails() {
    stubSelectOne(userJdbcClient, userStatementSpec, userQuerySpec);
    stubSelectOne(adminJdbcClient, adminStatementSpec, adminQuerySpec);
    when(userQuerySpec.optional()).thenReturn(Optional.of(1));
    when(adminQuerySpec.optional())
        .thenThrow(new DataAccessResourceFailureException("Admin database unreachable"));
    var configuration = new DatabaseModuleConfiguration();
    var indicator =
        configuration.databaseHealthIndicator(
            configuration.databaseProbe(
                userJdbcClient, adminJdbcClient, defaultDatabaseProperties()));

    var health = indicator.health();

    assertThat(health.getStatus()).isEqualTo(Status.DOWN);
    assertThat(health.getDetails()).isEmpty();
  }

  @Test
  void databaseHealthIndicator_unexpectedScalarResult_reportsDownWithNoDetails() {
    stubSelectOne(userJdbcClient, userStatementSpec, userQuerySpec);
    stubSelectOne(adminJdbcClient, adminStatementSpec, adminQuerySpec);
    when(userQuerySpec.optional()).thenReturn(Optional.of(1));
    when(adminQuerySpec.optional()).thenReturn(Optional.of(2));
    var configuration = new DatabaseModuleConfiguration();
    var indicator =
        configuration.databaseHealthIndicator(
            configuration.databaseProbe(
                userJdbcClient, adminJdbcClient, defaultDatabaseProperties()));

    var health = indicator.health();

    assertThat(health.getStatus()).isEqualTo(Status.DOWN);
    assertThat(health.getDetails()).isEmpty();
  }

  @Test
  void
      springContext_defaultProperties_wiresDualLazyPoolsWithoutExposingRawHikariAndClosesCleanly() {
    HikariDataSource userHikari;
    HikariDataSource adminHikari;
    try (var context = createContext(Map.of())) {
      var settings = context.getBean(DatabaseConnectionSettings.class);
      assertThat(settings.jdbcUrl()).isEqualTo("jdbc:postgresql://localhost:5432/tayt");
      assertThat(settings.userUsername()).isEqualTo("tayt_user");
      assertThat(settings.userPassword()).isEmpty();
      assertThat(settings.adminUsername()).isEqualTo("tayt_admin");
      assertThat(settings.adminPassword()).isEmpty();
      assertThat(settings.initializationFailTimeout()).isEqualTo(-1L);
      assertThat(settings.connectionTimeoutMs()).isEqualTo(2000L);
      assertThat(settings.validationTimeoutMs()).isEqualTo(1000L);
      assertThat(settings.queryTimeoutSeconds()).isEqualTo(2);
      assertThat(settings.userMaxPoolSize()).isEqualTo(10);
      assertThat(settings.adminMaxPoolSize()).isEqualTo(6);

      assertThat(context.getBeansOfType(HikariDataSource.class)).isEmpty();
      assertThat(context.getBeansOfType(DataSource.class))
          .containsOnlyKeys("userDataSource", "adminDataSource");

      var consumer = context.getBean(DualDatabaseConsumer.class);
      assertThat(consumer.userDataSource()).isInstanceOf(LazyConnectionDataSourceProxy.class);
      assertThat(consumer.adminDataSource()).isInstanceOf(LazyConnectionDataSourceProxy.class);
      assertThat(consumer.userDataSource()).isNotSameAs(consumer.adminDataSource());
      assertThat(consumer.userJdbcClient()).isNotSameAs(consumer.adminJdbcClient());
      assertThat(context.getBean(DataSource.class)).isSameAs(consumer.userDataSource());
      assertThat(context.getBean(JdbcClient.class)).isSameAs(consumer.userJdbcClient());
      assertTransactionAndRepositoryBeans(context, consumer);
      assertThat(context.getBean(DatabaseProbe.class)).isNotNull();
      assertThat(context.getBean("databaseHealthIndicator", DatabaseHealthIndicator.class))
          .isNotNull();

      var userProxy = (LazyConnectionDataSourceProxy) consumer.userDataSource();
      var adminProxy = (LazyConnectionDataSourceProxy) consumer.adminDataSource();
      userHikari = (HikariDataSource) requireNonNull(userProxy.getTargetDataSource());
      adminHikari = (HikariDataSource) requireNonNull(adminProxy.getTargetDataSource());

      assertPoolProperties(userHikari, "tayt-user-pool", "tayt_user", 10);
      assertPoolProperties(adminHikari, "tayt-admin-pool", "tayt_admin", 6);
    }

    assertThat(userHikari.isClosed()).isTrue();
    assertThat(adminHikari.isClosed()).isTrue();
  }

  private static void assertTransactionAndRepositoryBeans(
      AnnotationConfigApplicationContext context, DualDatabaseConsumer consumer) {
    assertThat(context.getBean(PlatformTransactionManager.class))
        .isSameAs(consumer.userTransactionManager());
    assertThat(context.getBean(TransactionTemplate.class))
        .isSameAs(consumer.userTransactionTemplate());
    assertThat(consumer.userTransactionManager().getDataSource())
        .isSameAs(consumer.userDataSource());
    assertThat(consumer.adminTransactionManager().getDataSource())
        .isSameAs(consumer.adminDataSource());
    assertThat(consumer.userTransactionTemplate().getTransactionManager())
        .isSameAs(consumer.userTransactionManager());
    assertThat(consumer.adminTransactionTemplate().getTransactionManager())
        .isSameAs(consumer.adminTransactionManager());
    assertThat(consumer.userRlsTransactionRunner()).isNotNull();
    assertThat(consumer.adminTransactionRunner()).isNotNull();
    assertThat(consumer.uuidGenerator()).isNotNull();
    assertThat(consumer.adminAuthRepository()).isNotNull();
    assertThat(consumer.userAccountRepository()).isNotNull();
    assertThat(consumer.pronounPresetRepository()).isNotNull();
    assertThat(consumer.instanceAdminRepository()).isNotNull();
    assertThat(consumer.studioRepository()).isNotNull();
    assertThat(consumer.studioInviteRepository()).isNotNull();
    assertThat(consumer.studioRequestRepository()).isNotNull();
  }

  private static void assertPoolProperties(
      HikariDataSource pool, String poolName, String username, int maxPoolSize) {
    assertThat(pool.getPoolName()).isEqualTo(poolName);
    assertThat(pool.getUsername()).isEqualTo(username);
    assertThat(pool.getInitializationFailTimeout()).isEqualTo(-1L);
    assertThat(pool.getConnectionTimeout()).isEqualTo(2000L);
    assertThat(pool.getValidationTimeout()).isEqualTo(1000L);
    assertThat(pool.getMaximumPoolSize()).isEqualTo(maxPoolSize);
    assertThat(pool.getMinimumIdle()).isEqualTo(maxPoolSize);
  }

  @Test
  void springContext_customProperties_bindsCredentialsTimeoutsAndPoolSizesWithoutEagerConnection() {
    var properties =
        Map.<String, Object>ofEntries(
            Map.entry("tayt.database.url", "jdbc:postgresql://127.0.0.1:1/custom_tayt"),
            Map.entry("tayt.database.user.username", "custom_user"),
            Map.entry("tayt.database.user.password", "user-pass"),
            Map.entry("tayt.database.admin.username", "custom_admin"),
            Map.entry("tayt.database.admin.password", "admin-pass"),
            Map.entry("tayt.database.hikari.initialization-fail-timeout-ms", "-1"),
            Map.entry("tayt.database.hikari.connection-timeout", "1500ms"),
            Map.entry("tayt.database.hikari.validation-timeout", "750ms"),
            Map.entry("tayt.database.query-timeout", "3s"),
            Map.entry("tayt.database.health-probe.cache-ttl", "0s"),
            Map.entry("tayt.database.user.max-pool-size", "16"),
            Map.entry("tayt.database.admin.max-pool-size", "4"));

    try (var context = createContext(properties)) {
      var consumer = context.getBean(DualDatabaseConsumer.class);
      var userProxy = (LazyConnectionDataSourceProxy) consumer.userDataSource();
      var adminProxy = (LazyConnectionDataSourceProxy) consumer.adminDataSource();
      var userHikari = (HikariDataSource) requireNonNull(userProxy.getTargetDataSource());
      var adminHikari = (HikariDataSource) requireNonNull(adminProxy.getTargetDataSource());

      assertThat(userHikari.getJdbcUrl()).isEqualTo("jdbc:postgresql://127.0.0.1:1/custom_tayt");
      assertThat(userHikari.getUsername()).isEqualTo("custom_user");
      assertThat(userHikari.getPassword()).isEqualTo("user-pass");
      assertThat(userHikari.getConnectionTimeout()).isEqualTo(1500L);
      assertThat(userHikari.getValidationTimeout()).isEqualTo(750L);
      assertThat(userHikari.getMaximumPoolSize()).isEqualTo(16);

      assertThat(adminHikari.getJdbcUrl()).isEqualTo("jdbc:postgresql://127.0.0.1:1/custom_tayt");
      assertThat(adminHikari.getUsername()).isEqualTo("custom_admin");
      assertThat(adminHikari.getPassword()).isEqualTo("admin-pass");
      assertThat(adminHikari.getConnectionTimeout()).isEqualTo(1500L);
      assertThat(adminHikari.getValidationTimeout()).isEqualTo(750L);
      assertThat(adminHikari.getMaximumPoolSize()).isEqualTo(4);

      var settings = context.getBean(DatabaseConnectionSettings.class);
      assertThat(settings.queryTimeoutSeconds()).isEqualTo(3);
      assertThat(settings.userMaxPoolSize()).isEqualTo(16);
      assertThat(settings.adminMaxPoolSize()).isEqualTo(4);
    }
  }

  @Test
  void springContext_invalidQueryTimeoutPoolSizeOrUnknownKey_failsFastAtStartup() {
    assertThatThrownBy(() -> createContext(Map.of("tayt.database.query-timeout", "500ms")))
        .isInstanceOf(BeanCreationException.class)
        .hasRootCauseInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> createContext(Map.of("tayt.database.user.max-pool-size", "0")))
        .isInstanceOf(BeanCreationException.class)
        .hasRootCauseInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> createContext(Map.of("tayt.database.user.max-pool-size", "201")))
        .isInstanceOf(BeanCreationException.class)
        .hasRootCauseInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> createContext(Map.of("tayt.database.migration.password", "forbidden-secret")))
        .isInstanceOf(Exception.class)
        .hasMessageNotContaining("forbidden-secret");
  }

  private static DatabaseProperties defaultDatabaseProperties() {
    return new DatabaseProperties(
        "jdbc:postgresql://localhost:5432/tayt",
        new DatabaseProperties.UserPool("tayt_user", "", 10),
        new DatabaseProperties.AdminPool("tayt_admin", "", 6),
        new DatabaseProperties.Hikari(-1L, Duration.ofSeconds(2), Duration.ofSeconds(1)),
        Duration.ofSeconds(2),
        new DatabaseProperties.HealthProbe(Duration.ofSeconds(1)));
  }

  private AnnotationConfigApplicationContext createContext(Map<String, Object> properties) {
    var context = new AnnotationConfigApplicationContext();
    context
        .getEnvironment()
        .getPropertySources()
        .addFirst(new MapPropertySource("test", properties));
    context.register(DatabaseModuleConfiguration.class, DualDatabaseConsumer.class);
    context.refresh();
    return context;
  }

  private record DualDatabaseConsumer(
      DataSource userDataSource,
      @AdminDatabase DataSource adminDataSource,
      JdbcClient userJdbcClient,
      @AdminDatabase JdbcClient adminJdbcClient,
      JdbcTransactionManager userTransactionManager,
      @AdminDatabase JdbcTransactionManager adminTransactionManager,
      TransactionTemplate userTransactionTemplate,
      @AdminDatabase TransactionTemplate adminTransactionTemplate,
      UserRlsTransactionRunner userRlsTransactionRunner,
      @AdminDatabase AdminTransactionRunner adminTransactionRunner,
      UuidGenerator uuidGenerator,
      AdminAuthRepository adminAuthRepository,
      UserAccountRepository userAccountRepository,
      PronounPresetRepository pronounPresetRepository,
      InstanceAdminRepository instanceAdminRepository,
      StudioRepository studioRepository,
      StudioInviteRepository studioInviteRepository,
      StudioRequestRepository studioRequestRepository) {}
}
