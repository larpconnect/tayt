package org.larpconnect.tayt.server;

import static com.google.common.base.Preconditions.checkState;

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
  private static final String STUDIO_INVITES_CONCURRENCY_KEY =
      "tayt.studios.invites.max-concurrency";
  private static final String STUDIO_INVITE_INSPECT_CONCURRENCY_KEY =
      "tayt.studios.invites.inspect.max-concurrency";
  private static final String STUDIO_REQUESTS_CONCURRENCY_KEY =
      "tayt.studios.requests.max-concurrency";
  private static final int DEFAULT_ADMIN_BULKHEAD_CONCURRENCY = 5;
  private static final int DEFAULT_STUDIO_SUB_BULKHEAD_CONCURRENCY = 1;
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
      checkState(
          Files.isRegularFile(yamlPath) && Files.isReadable(yamlPath),
          "Configured %s does not exist or is not readable: %s",
          CONFIG_FILE_ENV,
          yamlPath);
    }
    var configuredSecrets = environment.getProperty(SECRETS_DIR_ENV);
    if (configuredSecrets != null && !configuredSecrets.isBlank()) {
      var secretsPath = Path.of(configuredSecrets.trim());
      checkState(
          Files.isDirectory(secretsPath) && Files.isReadable(secretsPath),
          "Configured %s does not exist or is not a readable directory: %s",
          SECRETS_DIR_ENV,
          secretsPath);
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
      checkState(
          !isForbiddenKey(key),
          "Forbidden migration or superuser configuration key present in server environment: %s",
          key);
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
    checkState(
        adminBulkheadLimit >= 1 && adminBulkheadLimit < adminMaxPoolSize,
        "%s (%s) must be at least 1 and strictly less than %s (%s)",
        ADMIN_BULKHEAD_CONCURRENCY_KEY,
        adminBulkheadLimit,
        "tayt.database.admin.max-pool-size",
        adminMaxPoolSize);
    var createLimit =
        resolveAdminSubBulkheadLimit(STUDIO_CREATE_CONCURRENCY_KEY, adminBulkheadLimit);
    var invitesLimit =
        resolveAdminSubBulkheadLimit(STUDIO_INVITES_CONCURRENCY_KEY, adminBulkheadLimit);
    var inspectLimit =
        resolveAdminSubBulkheadLimit(STUDIO_INVITE_INSPECT_CONCURRENCY_KEY, adminBulkheadLimit);
    var requestsLimit =
        resolveAdminSubBulkheadLimit(STUDIO_REQUESTS_CONCURRENCY_KEY, adminBulkheadLimit);
    long combinedLimit = (long) createLimit + invitesLimit + inspectLimit + requestsLimit;
    checkState(
        combinedLimit < adminBulkheadLimit,
        "Combined Studio admin sub-bulkhead concurrency (%s=%s + %s=%s + %s=%s + %s=%s = %s)"
            + " must be strictly less than %s (%s)",
        STUDIO_CREATE_CONCURRENCY_KEY,
        createLimit,
        STUDIO_INVITES_CONCURRENCY_KEY,
        invitesLimit,
        STUDIO_INVITE_INSPECT_CONCURRENCY_KEY,
        inspectLimit,
        STUDIO_REQUESTS_CONCURRENCY_KEY,
        requestsLimit,
        combinedLimit,
        ADMIN_BULKHEAD_CONCURRENCY_KEY,
        adminBulkheadLimit);
  }

  private int resolveAdminSubBulkheadLimit(String key, int adminBulkheadLimit) {
    var limit =
        environment.getProperty(key, Integer.class, DEFAULT_STUDIO_SUB_BULKHEAD_CONCURRENCY);
    checkState(
        limit >= 1 && limit < adminBulkheadLimit,
        "%s (%s) must be at least 1 and strictly less than %s (%s)",
        key,
        limit,
        ADMIN_BULKHEAD_CONCURRENCY_KEY,
        adminBulkheadLimit);
    return limit;
  }

  private void validateStrictUpperBound(String key, int ceiling, String ceilingKey) {
    @Nullable Integer limit = environment.getProperty(key, Integer.class);
    if (limit != null) {
      checkState(
          limit >= 1 && limit < ceiling,
          "%s (%s) must be at least 1 and strictly less than %s (%s)",
          key,
          limit,
          ceilingKey,
          ceiling);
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
