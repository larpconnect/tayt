package org.larpconnect.tayt.database.pool;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.jdbc.datasource.LazyConnectionDataSourceProxy;

@ExtendWith(MockitoExtension.class)
final class DatabasePoolFactoryTest {
  private static final String UNREACHABLE_URL = "jdbc:postgresql://127.0.0.1:1/tayt";
  private static final String URL_WITH_QUERY =
      "jdbc:postgresql://127.0.0.1:1/tayt?sslmode=verify-full&connectTimeout=5";

  @Test
  void userPoolSettings_validConnectionSettings_projectsUserPoolSettings() {
    var settings = sampleConnectionSettings(UNREACHABLE_URL);

    var userPool = settings.userPoolSettings();

    assertThat(userPool.poolName()).isEqualTo("tayt-user-pool");
    assertThat(userPool.jdbcUrl()).isEqualTo(UNREACHABLE_URL);
    assertThat(userPool.username()).isEqualTo("tayt_user");
    assertThat(userPool.password()).isEqualTo("user-secret-value");
    assertThat(userPool.initializationFailTimeout()).isEqualTo(-1L);
    assertThat(userPool.connectionTimeoutMs()).isEqualTo(2000L);
    assertThat(userPool.validationTimeoutMs()).isEqualTo(1000L);
    assertThat(userPool.queryTimeoutSeconds()).isEqualTo(2);
    assertThat(userPool.maximumPoolSize()).isEqualTo(10);
    assertThat(userPool.minimumIdle()).isEqualTo(10);
  }

  @Test
  void adminPoolSettings_validConnectionSettings_projectsAdminPoolSettings() {
    var settings = sampleConnectionSettings(UNREACHABLE_URL);

    var adminPool = settings.adminPoolSettings();

    assertThat(adminPool.poolName()).isEqualTo("tayt-admin-pool");
    assertThat(adminPool.jdbcUrl()).isEqualTo(UNREACHABLE_URL);
    assertThat(adminPool.username()).isEqualTo("tayt_admin");
    assertThat(adminPool.password()).isEqualTo("admin-secret-value");
    assertThat(adminPool.initializationFailTimeout()).isEqualTo(-1L);
    assertThat(adminPool.connectionTimeoutMs()).isEqualTo(2000L);
    assertThat(adminPool.validationTimeoutMs()).isEqualTo(1000L);
    assertThat(adminPool.queryTimeoutSeconds()).isEqualTo(2);
    assertThat(adminPool.maximumPoolSize()).isEqualTo(5);
    assertThat(adminPool.minimumIdle()).isEqualTo(5);
  }

  @Test
  void toString_connectionSettingsWithoutQueryString_redactsPasswordsAndPreservesBaseUrl() {
    var settings = sampleConnectionSettings(UNREACHABLE_URL);

    assertThat(settings.toString())
        .contains("jdbcUrl=" + UNREACHABLE_URL)
        .contains("userPassword=[REDACTED]")
        .contains("adminPassword=[REDACTED]")
        .doesNotContain("user-secret-value")
        .doesNotContain("admin-secret-value");
  }

  @Test
  void toString_connectionSettingsWithQueryString_redactsPasswordsAndStripsQueryString() {
    var settings = sampleConnectionSettings(URL_WITH_QUERY);

    assertThat(settings.toString())
        .contains("jdbcUrl=" + UNREACHABLE_URL + ",")
        .contains("userPassword=[REDACTED]")
        .contains("adminPassword=[REDACTED]")
        .doesNotContain("connectTimeout=5")
        .doesNotContain("sslmode=verify-full")
        .doesNotContain("?")
        .doesNotContain("user-secret-value")
        .doesNotContain("admin-secret-value");
  }

  @Test
  void toString_poolSettingsWithoutQueryString_redactsPasswordAndPreservesBaseUrl() {
    var poolSettings = samplePoolSettings(UNREACHABLE_URL, 10, 4);

    assertThat(poolSettings.toString())
        .contains("jdbcUrl=" + UNREACHABLE_URL)
        .contains("password=[REDACTED]")
        .doesNotContain("secret");
  }

  @Test
  void toString_poolSettingsWithQueryString_redactsPasswordAndStripsQueryString() {
    var poolSettings = samplePoolSettings(URL_WITH_QUERY, 10, 4);

    assertThat(poolSettings.toString())
        .contains("jdbcUrl=" + UNREACHABLE_URL + ",")
        .contains("password=[REDACTED]")
        .doesNotContain("connectTimeout=5")
        .doesNotContain("sslmode=verify-full")
        .doesNotContain("?")
        .doesNotContain("secret");
  }

  @Test
  void databasePoolSettings_minimumValidBounds_acceptsBoundaryValues() {
    var settings =
        new DatabasePoolSettings(
            "tayt-user-pool", UNREACHABLE_URL, "tayt_user", "secret", -1L, 251L, 250L, 0, 1, 0);

    assertThat(settings.connectionTimeoutMs()).isEqualTo(251L);
    assertThat(settings.validationTimeoutMs()).isEqualTo(250L);
    assertThat(settings.queryTimeoutSeconds()).isZero();
    assertThat(settings.maximumPoolSize()).isEqualTo(1);
    assertThat(settings.minimumIdle()).isZero();
  }

  @Test
  void databasePoolSettings_connectionTimeoutBelowMinimum_throwsIllegalArgumentException() {
    assertThatThrownBy(() ->
            new DatabasePoolSettings(
                "tayt-user-pool",
                UNREACHABLE_URL,
                "tayt_user",
                "secret",
                -1L,
                249L,
                250L,
                2,
                10,
                5))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("connectionTimeoutMs");
  }

  @Test
  void databasePoolSettings_validationTimeoutBelowMinimum_throwsIllegalArgumentException() {
    assertThatThrownBy(() ->
            new DatabasePoolSettings(
                "tayt-user-pool",
                UNREACHABLE_URL,
                "tayt_user",
                "secret",
                -1L,
                1000L,
                249L,
                2,
                10,
                5))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("validationTimeoutMs");
  }

  @Test
  void databasePoolSettings_validationTimeoutNotLessThanConnectionTimeout_throwsIae() {
    assertThatThrownBy(() ->
            new DatabasePoolSettings(
                "tayt-user-pool",
                UNREACHABLE_URL,
                "tayt_user",
                "secret",
                -1L,
                1000L,
                1000L,
                2,
                10,
                5))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("validationTimeoutMs");
  }

  @Test
  void databasePoolSettings_negativeQueryTimeout_throwsIllegalArgumentException() {
    assertThatThrownBy(() ->
            new DatabasePoolSettings(
                "tayt-user-pool",
                UNREACHABLE_URL,
                "tayt_user",
                "secret",
                -1L,
                2000L,
                1000L,
                -1,
                10,
                5))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("queryTimeoutSeconds");
  }

  @Test
  void databasePoolSettings_nonPositiveMaximumPoolSize_throwsIllegalArgumentException() {
    assertThatThrownBy(() -> samplePoolSettings(UNREACHABLE_URL, 0, 0))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("maximumPoolSize");
  }

  @Test
  void databasePoolSettings_negativeMinimumIdle_throwsIllegalArgumentException() {
    assertThatThrownBy(() -> samplePoolSettings(UNREACHABLE_URL, 5, -1))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("minimumIdle");
  }

  @Test
  void databasePoolSettings_minimumIdleExceedsMaximumPoolSize_throwsIllegalArgumentException() {
    assertThatThrownBy(() -> samplePoolSettings(UNREACHABLE_URL, 5, 6))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("minimumIdle");
  }

  @Test
  void databaseConnectionSettings_nonPositiveUserMaxPoolSize_throwsIllegalArgumentException() {
    assertThatThrownBy(() ->
            new DatabaseConnectionSettings(
                UNREACHABLE_URL,
                "tayt_user",
                "user-pass",
                "tayt_admin",
                "admin-pass",
                -1L,
                2000L,
                1000L,
                2,
                0,
                5))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("userMaxPoolSize");
  }

  @Test
  void databaseConnectionSettings_nonPositiveAdminMaxPoolSize_throwsIllegalArgumentException() {
    assertThatThrownBy(() ->
            new DatabaseConnectionSettings(
                UNREACHABLE_URL,
                "tayt_user",
                "user-pass",
                "tayt_admin",
                "admin-pass",
                -1L,
                2000L,
                1000L,
                2,
                10,
                0))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("adminMaxPoolSize");
  }

  @Test
  void createHikariDataSource_unreachableDatabaseWithNonFatalTimeout_createsConfiguredPool() {
    var factory = DatabasePoolFactory.create();
    var settings = samplePoolSettings(UNREACHABLE_URL, 12, 4);

    try (var dataSource = factory.createHikariDataSource(settings)) {
      assertThat(dataSource.getDriverClassName()).isEqualTo("org.postgresql.Driver");
      assertThat(dataSource.getPoolName()).isEqualTo("tayt-user-pool");
      assertThat(dataSource.getJdbcUrl()).isEqualTo(UNREACHABLE_URL);
      assertThat(dataSource.getUsername()).isEqualTo("tayt_user");
      assertThat(dataSource.getPassword()).isEqualTo("secret");
      assertThat(dataSource.getInitializationFailTimeout()).isEqualTo(-1L);
      assertThat(dataSource.getConnectionTimeout()).isEqualTo(2000L);
      assertThat(dataSource.getValidationTimeout()).isEqualTo(1000L);
      assertThat(dataSource.getMaximumPoolSize()).isEqualTo(12);
      assertThat(dataSource.getMinimumIdle()).isEqualTo(4);
      assertThat(dataSource.isClosed()).isFalse();
    }
  }

  @Test
  void createLazyDataSource_unreachableDatabase_returnsManagedLazyProxyClosingPoolOnDestroy() {
    var factory = DatabasePoolFactory.create();
    var settings = samplePoolSettings(UNREACHABLE_URL, 8, 3);

    var wrapped = factory.createLazyDataSource(settings);

    assertThat(wrapped)
        .isInstanceOf(LazyConnectionDataSourceProxy.class)
        .isInstanceOf(ManagedLazyDataSource.class);
    var managedProxy = (ManagedLazyDataSource) wrapped;
    var hikariDataSource = (HikariDataSource) requireNonNull(managedProxy.getTargetDataSource());
    assertThat(hikariDataSource.getMaximumPoolSize()).isEqualTo(8);
    assertThat(hikariDataSource.getMinimumIdle()).isEqualTo(3);
    assertThat(hikariDataSource.isClosed()).isFalse();

    managedProxy.destroy();

    assertThat(hikariDataSource.isClosed()).isTrue();
  }

  @Test
  void destroy_managedLazyDataSource_closesUnderlyingHikariDataSource() {
    var factory = DatabasePoolFactory.create();
    var hikariDataSource =
        factory.createHikariDataSource(samplePoolSettings(UNREACHABLE_URL, 6, 2));
    var managedProxy = factory.wrapManagedLazy(hikariDataSource);
    assertThat(managedProxy.getTargetDataSource()).isSameAs(hikariDataSource);
    assertThat(hikariDataSource.isClosed()).isFalse();

    managedProxy.destroy();

    assertThat(hikariDataSource.isClosed()).isTrue();
  }

  @Test
  void createJdbcTemplate_validDataSourceAndTimeout_appliesDataSourceAndQueryTimeout(
      @Mock DataSource dataSource) {
    var factory = DatabasePoolFactory.create();

    var jdbcTemplate = factory.createJdbcTemplate(dataSource, 2);

    assertThat(jdbcTemplate.getDataSource()).isSameAs(dataSource);
    assertThat(jdbcTemplate.getQueryTimeout()).isEqualTo(2);
  }

  @Test
  void createJdbcClient_validDataSourceAndTimeout_executesQueryWithConfiguredTimeout(
      @Mock DataSource dataSource,
      @Mock Connection connection,
      @Mock PreparedStatement statement,
      @Mock ResultSet resultSet,
      @Mock ResultSetMetaData metaData)
      throws SQLException {
    try (connection;
        statement;
        resultSet) {
      when(dataSource.getConnection()).thenReturn(connection);
      when(connection.prepareStatement("SELECT 1")).thenReturn(statement);
      when(statement.executeQuery()).thenReturn(resultSet);
      when(resultSet.next()).thenReturn(true, false);
      when(resultSet.getMetaData()).thenReturn(metaData);
      when(metaData.getColumnCount()).thenReturn(1);
      when(resultSet.getInt(1)).thenReturn(1);
      when(resultSet.wasNull()).thenReturn(false);

      var factory = DatabasePoolFactory.create();
      var jdbcClient = factory.createJdbcClient(dataSource, 2);

      var result = jdbcClient.sql("SELECT 1").query(Integer.class).optional();

      assertThat(result).contains(1);
      verify(statement).setQueryTimeout(2);
    }
  }

  private static DatabaseConnectionSettings sampleConnectionSettings(String jdbcUrl) {
    return new DatabaseConnectionSettings(
        jdbcUrl,
        "tayt_user",
        "user-secret-value",
        "tayt_admin",
        "admin-secret-value",
        -1L,
        2000L,
        1000L,
        2,
        10,
        5);
  }

  private static DatabasePoolSettings samplePoolSettings(
      String jdbcUrl, int maximumPoolSize, int minimumIdle) {
    return new DatabasePoolSettings(
        "tayt-user-pool",
        jdbcUrl,
        "tayt_user",
        "secret",
        -1L,
        2000L,
        1000L,
        2,
        maximumPoolSize,
        minimumIdle);
  }
}
