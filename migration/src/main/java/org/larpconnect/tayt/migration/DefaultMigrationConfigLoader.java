package org.larpconnect.tayt.migration;

import org.jspecify.annotations.Nullable;

/** Default {@link MigrationConfigLoader} reading Tayt migration environment variables. */
final class DefaultMigrationConfigLoader implements MigrationConfigLoader {
  static final String ENV_DATABASE_URL = "TAYT_DATABASE_URL";
  static final String ENV_MIGRATION_USERNAME = "TAYT_DATABASE_MIGRATION_USERNAME";
  static final String ENV_MIGRATION_PASSWORD = "TAYT_DATABASE_MIGRATION_PASSWORD";
  static final String ENV_CONNECT_RETRIES = "TAYT_DATABASE_MIGRATION_CONNECT_RETRIES";
  static final String ENV_CONNECT_RETRY_INTERVAL_SECONDS =
      "TAYT_DATABASE_MIGRATION_CONNECT_RETRY_INTERVAL_SECONDS";

  static final String REQUIRED_JDBC_PREFIX = "jdbc:postgresql:";
  static final String DEFAULT_DATABASE_URL = "jdbc:postgresql://localhost:5432/tayt";
  static final String DEFAULT_MIGRATION_USERNAME = "tayt";
  static final int DEFAULT_CONNECT_RETRIES = 15;
  static final int DEFAULT_CONNECT_RETRY_INTERVAL_SECONDS = 1;
  static final int MIN_CONNECT_RETRIES = 0;
  static final int MAX_CONNECT_RETRIES = 100;
  static final int MIN_CONNECT_RETRY_INTERVAL_SECONDS = 1;
  static final int MAX_CONNECT_RETRY_INTERVAL_SECONDS = 60;

  private final EnvironmentLookup environmentLookup;

  private DefaultMigrationConfigLoader(EnvironmentLookup environmentLookup) {
    this.environmentLookup = environmentLookup;
  }

  static DefaultMigrationConfigLoader create(EnvironmentLookup environmentLookup) {
    return new DefaultMigrationConfigLoader(environmentLookup);
  }

  @Override
  public ConfigLoadResult load() {
    var raw = readRawEnvironment();
    var url = resolveNonBlankOrDefault(raw.url(), DEFAULT_DATABASE_URL);
    var username = resolveNonBlankOrDefault(raw.username(), DEFAULT_MIGRATION_USERNAME);
    var retries =
        parseIntInRange(
            raw.connectRetries(),
            DEFAULT_CONNECT_RETRIES,
            MIN_CONNECT_RETRIES,
            MAX_CONNECT_RETRIES,
            ENV_CONNECT_RETRIES);
    var retryInterval =
        parseIntInRange(
            raw.connectRetryIntervalSeconds(),
            DEFAULT_CONNECT_RETRY_INTERVAL_SECONDS,
            MIN_CONNECT_RETRY_INTERVAL_SECONDS,
            MAX_CONNECT_RETRY_INTERVAL_SECONDS,
            ENV_CONNECT_RETRY_INTERVAL_SECONDS);
    return assembleConfig(url, username, raw.password(), retries, retryInterval);
  }

  private RawMigrationEnvironment readRawEnvironment() {
    return new RawMigrationEnvironment(
        environmentLookup.get(ENV_DATABASE_URL),
        environmentLookup.get(ENV_MIGRATION_USERNAME),
        environmentLookup.get(ENV_MIGRATION_PASSWORD),
        environmentLookup.get(ENV_CONNECT_RETRIES),
        environmentLookup.get(ENV_CONNECT_RETRY_INTERVAL_SECONDS));
  }

  String resolveNonBlankOrDefault(@Nullable String value, String defaultValue) {
    return value == null || value.isBlank() ? defaultValue : value.trim();
  }

  IntParseResult parseIntInRange(
      @Nullable String value, int defaultValue, int minValue, int maxValue, String envVarName) {
    if (value == null || value.isBlank()) {
      return new IntParseResult.Valid(defaultValue);
    }
    try {
      var parsed = Integer.parseInt(value.trim());
      if (parsed < minValue || parsed > maxValue) {
        return new IntParseResult.Invalid(
            envVarName + " must be between " + minValue + " and " + maxValue);
      }
      return new IntParseResult.Valid(parsed);
    } catch (NumberFormatException ex) {
      return new IntParseResult.Invalid(envVarName + " must be a valid integer");
    }
  }

  ConfigLoadResult assembleConfig(
      String url,
      String username,
      @Nullable String password,
      IntParseResult retriesResult,
      IntParseResult retryIntervalResult) {
    if (password == null || password.isBlank()) {
      return new ConfigLoadResult.Invalid(
          "Required environment variable " + ENV_MIGRATION_PASSWORD + " is missing or blank");
    }
    if (!url.startsWith(REQUIRED_JDBC_PREFIX)) {
      return new ConfigLoadResult.Invalid(
          ENV_DATABASE_URL + " must start with " + REQUIRED_JDBC_PREFIX);
    }
    return switch (retriesResult) {
      case IntParseResult.Invalid invalid -> new ConfigLoadResult.Invalid(invalid.reason());
      case IntParseResult.Valid retries ->
          switch (retryIntervalResult) {
            case IntParseResult.Invalid invalid -> new ConfigLoadResult.Invalid(invalid.reason());
            case IntParseResult.Valid retryInterval ->
                new ConfigLoadResult.Loaded(
                    new MigrationConfig(
                        url, username, password, retries.value(), retryInterval.value()));
          };
    };
  }

  private record RawMigrationEnvironment(
      @Nullable String url,
      @Nullable String username,
      @Nullable String password,
      @Nullable String connectRetries,
      @Nullable String connectRetryIntervalSeconds) {}

  sealed interface IntParseResult permits IntParseResult.Valid, IntParseResult.Invalid {
    record Valid(int value) implements IntParseResult {}

    record Invalid(String reason) implements IntParseResult {}
  }
}
