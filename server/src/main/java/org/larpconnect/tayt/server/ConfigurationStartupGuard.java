package org.larpconnect.tayt.server;

import com.google.common.collect.ImmutableList;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.database.pool.DatabaseConnectionSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.EnumerablePropertySource;
import org.springframework.core.env.PropertySource;

/**
 * Startup fail-closed configuration guard verifying explicit external config/secret paths,
 * rejecting misplaced migration/superuser keys in the server environment, and validating bulkhead
 * concurrency ceilings against the configured HikariCP pools and {@code adminAuthBulkhead}.
 */
final class ConfigurationStartupGuard implements InitializingBean {
  static final String CONFIG_FILE_ENV = "TAYT_CONFIG_FILE";
  static final String SECRETS_DIR_ENV = "TAYT_SECRETS_DIR";
  private static final String DEFAULT_CONFIG_FILE = "/etc/tayt/tayt.yaml";
  private static final String DEFAULT_SECRETS_DIR = "/run/secrets/tayt";
  private static final String ADMIN_BULKHEAD_CONCURRENCY_KEY = "tayt.auth.admin.max-concurrency";
  private static final String STUDIO_READ_CONCURRENCY_KEY = "tayt.studios.max-concurrency";
  private static final String STUDIO_CREATE_CONCURRENCY_KEY = "tayt.studios.create.max-concurrency";
  private static final int DEFAULT_ADMIN_BULKHEAD_CONCURRENCY = 4;
  private static final ImmutableList<String> FORBIDDEN_KEY_PREFIXES =
      ImmutableList.of(
          "tayt.database.migration.",
          "tayt.database.superuser.",
          "tayt_database_migration_",
          "tayt_database_superuser_");
  private static final ImmutableList<String> ADMIN_CONCURRENCY_KEYS =
      ImmutableList.of(
          "tayt.auth.login.max-concurrency",
          ADMIN_BULKHEAD_CONCURRENCY_KEY,
          "tayt.profile.max-concurrency",
          "tayt.profile.presets.max-concurrency");

  private final ConfigurableEnvironment environment;
  private final DatabaseConnectionSettings databaseSettings;
  private final Logger logger;

  private ConfigurationStartupGuard(
      ConfigurableEnvironment environment,
      DatabaseConnectionSettings databaseSettings,
      Logger logger) {
    this.environment = environment;
    this.databaseSettings = databaseSettings;
    this.logger = logger;
  }

  static ConfigurationStartupGuard create(
      ConfigurableEnvironment environment, DatabaseConnectionSettings databaseSettings) {
    return new ConfigurationStartupGuard(
        environment, databaseSettings, LoggerFactory.getLogger(ConfigurationStartupGuard.class));
  }

  @Override
  public void afterPropertiesSet() {
    validateExplicitExternalPaths();
    rejectForbiddenMigrationOrSuperuserKeys();
    validateConcurrencyLimits();
    logExternalSourcePresence();
  }

  private void validateExplicitExternalPaths() {
    var configuredYaml = environment.getProperty(CONFIG_FILE_ENV);
    if (configuredYaml != null && !configuredYaml.isBlank()) {
      var yamlPath = Path.of(configuredYaml.trim());
      if (!Files.isRegularFile(yamlPath) || !Files.isReadable(yamlPath)) {
        throw new IllegalStateException(
            "Configured " + CONFIG_FILE_ENV + " does not exist or is not readable: " + yamlPath);
      }
    }
    var configuredSecrets = environment.getProperty(SECRETS_DIR_ENV);
    if (configuredSecrets != null && !configuredSecrets.isBlank()) {
      var secretsPath = Path.of(configuredSecrets.trim());
      if (!Files.isDirectory(secretsPath) || !Files.isReadable(secretsPath)) {
        throw new IllegalStateException(
            "Configured "
                + SECRETS_DIR_ENV
                + " does not exist or is not a readable directory: "
                + secretsPath);
      }
    }
  }

  private void rejectForbiddenMigrationOrSuperuserKeys() {
    for (PropertySource<?> source : environment.getPropertySources()) {
      if (source instanceof EnumerablePropertySource<?> enumerable) {
        rejectForbiddenKeysInSource(enumerable);
      }
    }
  }

  private static void rejectForbiddenKeysInSource(EnumerablePropertySource<?> source) {
    for (var key : source.getPropertyNames()) {
      if (isForbiddenKey(key)) {
        throw new IllegalStateException(
            "Forbidden migration or superuser configuration key present in server environment: "
                + key);
      }
    }
  }

  private static boolean isForbiddenKey(String key) {
    var normalized = key.toLowerCase(Locale.ROOT);
    for (var prefix : FORBIDDEN_KEY_PREFIXES) {
      if (normalized.startsWith(prefix)) {
        return true;
      }
    }
    return false;
  }

  private void validateConcurrencyLimits() {
    var adminMaxPoolSize = databaseSettings.adminMaxPoolSize();
    for (var key : ADMIN_CONCURRENCY_KEYS) {
      validateStrictUpperBound(key, adminMaxPoolSize, "tayt.database.admin.max-pool-size");
    }
    validateStrictUpperBound(
        STUDIO_READ_CONCURRENCY_KEY,
        databaseSettings.userMaxPoolSize(),
        "tayt.database.user.max-pool-size");
    var adminBulkheadLimit =
        environment.getProperty(
            ADMIN_BULKHEAD_CONCURRENCY_KEY, Integer.class, DEFAULT_ADMIN_BULKHEAD_CONCURRENCY);
    validateStrictUpperBound(
        STUDIO_CREATE_CONCURRENCY_KEY, adminBulkheadLimit, ADMIN_BULKHEAD_CONCURRENCY_KEY);
  }

  private void validateStrictUpperBound(String key, int ceiling, String ceilingKey) {
    @Nullable Integer limit = environment.getProperty(key, Integer.class);
    if (limit != null && (limit < 1 || limit >= ceiling)) {
      throw new IllegalStateException(
          key
              + " ("
              + limit
              + ") must be at least 1 and strictly less than "
              + ceilingKey
              + " ("
              + ceiling
              + ")");
    }
  }

  private void logExternalSourcePresence() {
    var yamlPath = resolvePathOrDefault(CONFIG_FILE_ENV, DEFAULT_CONFIG_FILE);
    var secretsPath = resolvePathOrDefault(SECRETS_DIR_ENV, DEFAULT_SECRETS_DIR);
    logger.info(
        "event=config.startup.validated external_yaml_present={} secrets_dir_present={}",
        Files.isRegularFile(yamlPath),
        Files.isDirectory(secretsPath));
  }

  private Path resolvePathOrDefault(String propertyName, String defaultPath) {
    var configured = environment.getProperty(propertyName);
    var raw = configured != null && !configured.isBlank() ? configured.trim() : defaultPath;
    return Path.of(raw);
  }
}
