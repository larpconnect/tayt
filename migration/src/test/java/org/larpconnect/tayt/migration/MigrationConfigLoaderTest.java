package org.larpconnect.tayt.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.larpconnect.tayt.migration.DefaultMigrationConfigLoader.DEFAULT_CONNECT_RETRIES;
import static org.larpconnect.tayt.migration.DefaultMigrationConfigLoader.DEFAULT_CONNECT_RETRY_INTERVAL_SECONDS;
import static org.larpconnect.tayt.migration.DefaultMigrationConfigLoader.DEFAULT_DATABASE_URL;
import static org.larpconnect.tayt.migration.DefaultMigrationConfigLoader.DEFAULT_MIGRATION_USERNAME;
import static org.larpconnect.tayt.migration.DefaultMigrationConfigLoader.ENV_CONNECT_RETRIES;
import static org.larpconnect.tayt.migration.DefaultMigrationConfigLoader.ENV_CONNECT_RETRY_INTERVAL_SECONDS;
import static org.larpconnect.tayt.migration.DefaultMigrationConfigLoader.ENV_DATABASE_URL;
import static org.larpconnect.tayt.migration.DefaultMigrationConfigLoader.ENV_MIGRATION_PASSWORD;
import static org.larpconnect.tayt.migration.DefaultMigrationConfigLoader.ENV_MIGRATION_USERNAME;

import com.google.common.collect.ImmutableMap;
import org.junit.jupiter.api.Test;

final class MigrationConfigLoaderTest {
  @Test
  void load_onlyPasswordProvided_appliesExpectedDefaults() {
    var env = ImmutableMap.of(ENV_MIGRATION_PASSWORD, "valid-secret");
    var loader = MigrationConfigLoader.create(env::get);

    var result = loader.load();

    assertThat(result)
        .isEqualTo(
            new ConfigLoadResult.Loaded(
                new MigrationConfig(
                    DEFAULT_DATABASE_URL,
                    DEFAULT_MIGRATION_USERNAME,
                    "valid-secret",
                    DEFAULT_CONNECT_RETRIES,
                    DEFAULT_CONNECT_RETRY_INTERVAL_SECONDS)));
  }

  @Test
  void load_allOverridesProvided_usesConfiguredValues() {
    var env =
        ImmutableMap.of(
            ENV_DATABASE_URL, "  jdbc:postgresql://database:5432/tayt  ",
            ENV_MIGRATION_USERNAME, "  tayt_owner  ",
            ENV_MIGRATION_PASSWORD, " secret-with-spaces ",
            ENV_CONNECT_RETRIES, " 0 ",
            ENV_CONNECT_RETRY_INTERVAL_SECONDS, " 5 ");
    var loader = MigrationConfigLoader.create(env::get);

    var result = loader.load();

    assertThat(result)
        .isEqualTo(
            new ConfigLoadResult.Loaded(
                new MigrationConfig(
                    "jdbc:postgresql://database:5432/tayt",
                    "tayt_owner",
                    " secret-with-spaces ",
                    0,
                    5)));
  }

  @Test
  void load_blankOptionalValues_fallsBackToDefaults() {
    var env =
        ImmutableMap.of(
            ENV_DATABASE_URL, "   ",
            ENV_MIGRATION_USERNAME, "",
            ENV_MIGRATION_PASSWORD, "valid-secret",
            ENV_CONNECT_RETRIES, "  ",
            ENV_CONNECT_RETRY_INTERVAL_SECONDS, "\t");
    var loader = MigrationConfigLoader.create(env::get);

    var result = loader.load();

    assertThat(result)
        .isEqualTo(
            new ConfigLoadResult.Loaded(
                new MigrationConfig(
                    DEFAULT_DATABASE_URL,
                    DEFAULT_MIGRATION_USERNAME,
                    "valid-secret",
                    DEFAULT_CONNECT_RETRIES,
                    DEFAULT_CONNECT_RETRY_INTERVAL_SECONDS)));
  }

  @Test
  void load_missingPassword_failsClosedWithoutLeakingSecrets() {
    var env = ImmutableMap.<String, String>of(ENV_DATABASE_URL, "jdbc:postgresql://db:5432/tayt");
    var loader = MigrationConfigLoader.create(env::get);

    var result = loader.load();

    assertThat(result).isInstanceOf(ConfigLoadResult.Invalid.class);
    var invalid = (ConfigLoadResult.Invalid) result;
    assertThat(invalid.reason()).contains(ENV_MIGRATION_PASSWORD);
  }

  @Test
  void load_blankPassword_failsClosed() {
    var env = ImmutableMap.of(ENV_MIGRATION_PASSWORD, "   \t  ");
    var loader = MigrationConfigLoader.create(env::get);

    var result = loader.load();

    assertThat(result).isInstanceOf(ConfigLoadResult.Invalid.class);
    var invalid = (ConfigLoadResult.Invalid) result;
    assertThat(invalid.reason()).contains(ENV_MIGRATION_PASSWORD);
  }

  @Test
  void load_negativeConnectRetries_failsClosed() {
    var secret = "never-appear-in-error";
    var env = ImmutableMap.of(ENV_MIGRATION_PASSWORD, secret, ENV_CONNECT_RETRIES, "-1");
    var loader = MigrationConfigLoader.create(env::get);

    var result = loader.load();

    assertThat(result).isInstanceOf(ConfigLoadResult.Invalid.class);
    var invalid = (ConfigLoadResult.Invalid) result;
    assertThat(invalid.reason()).contains(ENV_CONNECT_RETRIES).doesNotContain(secret);
  }

  @Test
  void load_nonNumericConnectRetries_failsClosed() {
    var env = ImmutableMap.of(ENV_MIGRATION_PASSWORD, "secret", ENV_CONNECT_RETRIES, "not-a-num");
    var loader = MigrationConfigLoader.create(env::get);

    var result = loader.load();

    assertThat(result).isInstanceOf(ConfigLoadResult.Invalid.class);
    var invalid = (ConfigLoadResult.Invalid) result;
    assertThat(invalid.reason()).contains(ENV_CONNECT_RETRIES);
  }

  @Test
  void load_zeroConnectRetryInterval_failsClosed() {
    var env =
        ImmutableMap.of(ENV_MIGRATION_PASSWORD, "secret", ENV_CONNECT_RETRY_INTERVAL_SECONDS, "0");
    var loader = MigrationConfigLoader.create(env::get);

    var result = loader.load();

    assertThat(result).isInstanceOf(ConfigLoadResult.Invalid.class);
    var invalid = (ConfigLoadResult.Invalid) result;
    assertThat(invalid.reason()).contains(ENV_CONNECT_RETRY_INTERVAL_SECONDS);
  }

  @Test
  void load_nonNumericConnectRetryInterval_failsClosed() {
    var env =
        ImmutableMap.of(
            ENV_MIGRATION_PASSWORD, "secret", ENV_CONNECT_RETRY_INTERVAL_SECONDS, "abc");
    var loader = MigrationConfigLoader.create(env::get);

    var result = loader.load();

    assertThat(result).isInstanceOf(ConfigLoadResult.Invalid.class);
    var invalid = (ConfigLoadResult.Invalid) result;
    assertThat(invalid.reason()).contains(ENV_CONNECT_RETRY_INTERVAL_SECONDS);
  }

  @Test
  void load_invalidJdbcScheme_failsClosedWithoutLeakingUrl() {
    var secretQuery = "password=do-not-leak";
    var env =
        ImmutableMap.of(
            ENV_DATABASE_URL,
            "jdbc:mysql://db:3306/tayt?" + secretQuery,
            ENV_MIGRATION_PASSWORD,
            "valid-secret");
    var loader = MigrationConfigLoader.create(env::get);

    var result = loader.load();

    assertThat(result).isInstanceOf(ConfigLoadResult.Invalid.class);
    var invalid = (ConfigLoadResult.Invalid) result;
    assertThat(invalid.reason())
        .contains(ENV_DATABASE_URL)
        .contains("jdbc:postgresql:")
        .doesNotContain(secretQuery)
        .doesNotContain("jdbc:mysql:");
  }

  @Test
  void load_nonJdbcUrl_failsClosed() {
    var env =
        ImmutableMap.of(
            ENV_DATABASE_URL, "postgresql://db:5432/tayt", ENV_MIGRATION_PASSWORD, "valid-secret");
    var loader = MigrationConfigLoader.create(env::get);

    var result = loader.load();

    assertThat(result).isInstanceOf(ConfigLoadResult.Invalid.class);
    var invalid = (ConfigLoadResult.Invalid) result;
    assertThat(invalid.reason()).contains(ENV_DATABASE_URL);
  }

  @Test
  void load_connectRetriesAboveUpperBound_failsClosed() {
    var env = ImmutableMap.of(ENV_MIGRATION_PASSWORD, "secret", ENV_CONNECT_RETRIES, "101");
    var loader = MigrationConfigLoader.create(env::get);

    var result = loader.load();

    assertThat(result).isInstanceOf(ConfigLoadResult.Invalid.class);
    var invalid = (ConfigLoadResult.Invalid) result;
    assertThat(invalid.reason()).contains(ENV_CONNECT_RETRIES);
  }

  @Test
  void load_connectRetriesAtUpperBound_usesConfiguredValue() {
    var env = ImmutableMap.of(ENV_MIGRATION_PASSWORD, "secret", ENV_CONNECT_RETRIES, "100");
    var loader = MigrationConfigLoader.create(env::get);

    var result = loader.load();

    assertThat(result)
        .isEqualTo(
            new ConfigLoadResult.Loaded(
                new MigrationConfig(
                    DEFAULT_DATABASE_URL,
                    DEFAULT_MIGRATION_USERNAME,
                    "secret",
                    100,
                    DEFAULT_CONNECT_RETRY_INTERVAL_SECONDS)));
  }

  @Test
  void load_connectRetryIntervalAboveUpperBound_failsClosed() {
    var env =
        ImmutableMap.of(ENV_MIGRATION_PASSWORD, "secret", ENV_CONNECT_RETRY_INTERVAL_SECONDS, "61");
    var loader = MigrationConfigLoader.create(env::get);

    var result = loader.load();

    assertThat(result).isInstanceOf(ConfigLoadResult.Invalid.class);
    var invalid = (ConfigLoadResult.Invalid) result;
    assertThat(invalid.reason()).contains(ENV_CONNECT_RETRY_INTERVAL_SECONDS);
  }

  @Test
  void load_connectRetryIntervalAtUpperBound_usesConfiguredValue() {
    var env =
        ImmutableMap.of(ENV_MIGRATION_PASSWORD, "secret", ENV_CONNECT_RETRY_INTERVAL_SECONDS, "60");
    var loader = MigrationConfigLoader.create(env::get);

    var result = loader.load();

    assertThat(result)
        .isEqualTo(
            new ConfigLoadResult.Loaded(
                new MigrationConfig(
                    DEFAULT_DATABASE_URL,
                    DEFAULT_MIGRATION_USERNAME,
                    "secret",
                    DEFAULT_CONNECT_RETRIES,
                    60)));
  }
}
