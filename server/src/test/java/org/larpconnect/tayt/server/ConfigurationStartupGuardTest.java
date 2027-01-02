package org.larpconnect.tayt.server;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.larpconnect.tayt.database.pool.DatabaseConnectionSettings;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

final class ConfigurationStartupGuardTest {
  @Test
  void afterPropertiesSet_defaultOmittedSubBulkheadsWithAdminLimit5AndPool6_passes() {
    var env = environmentWith(Map.of("tayt.auth.admin.max-concurrency", "5"));
    var guard = ConfigurationStartupGuard.create(env, databaseSettings(10, 6));

    assertThatCode(guard::afterPropertiesSet).doesNotThrowAnyException();
  }

  @Test
  void afterPropertiesSet_defaultAdminConcurrencyAtOrAboveAdminPool_failsClosed() {
    var env = environmentWith(Map.of());
    var guard = ConfigurationStartupGuard.create(env, databaseSettings(10, 5));

    assertThatThrownBy(guard::afterPropertiesSet)
        .isInstanceOf(IllegalStateException.class)
        .hasMessage(
            "tayt.auth.admin.max-concurrency (5) must be at least 1 and strictly less than"
                + " tayt.database.admin.max-pool-size (5)");
  }

  @Test
  void afterPropertiesSet_largerAdminPoolAndSubBulkheadSumStrictlyBelowAdmin_passes() {
    var env =
        environmentWith(
            Map.of(
                "tayt.auth.admin.max-concurrency", "9",
                "tayt.studios.create.max-concurrency", "2",
                "tayt.studios.invites.max-concurrency", "2",
                "tayt.studios.invites.inspect.max-concurrency", "2",
                "tayt.studios.requests.max-concurrency", "2"));
    var guard = ConfigurationStartupGuard.create(env, databaseSettings(10, 10));

    assertThatCode(guard::afterPropertiesSet).doesNotThrowAnyException();
  }

  @ParameterizedTest
  @CsvSource({
    "5, 2, 1, 1, 1, 5",
    "5, 1, 2, 1, 1, 5",
    "5, 1, 1, 2, 1, 5",
    "5, 1, 1, 1, 2, 5",
    "5, 2, 2, 1, 1, 6",
    "5, 3, 2, 2, 2, 9",
    "4, 1, 1, 1, 1, 4"
  })
  void afterPropertiesSet_combinedStudioAdminSubBulkheadsAtOrAboveAdminLimit_failsClosed(
      int adminLimit,
      int createLimit,
      int invitesLimit,
      int inspectLimit,
      int requestsLimit,
      int expectedSum) {
    var env =
        environmentWith(
            Map.of(
                "tayt.auth.admin.max-concurrency", String.valueOf(adminLimit),
                "tayt.studios.create.max-concurrency", String.valueOf(createLimit),
                "tayt.studios.invites.max-concurrency", String.valueOf(invitesLimit),
                "tayt.studios.invites.inspect.max-concurrency", String.valueOf(inspectLimit),
                "tayt.studios.requests.max-concurrency", String.valueOf(requestsLimit)));
    var guard = ConfigurationStartupGuard.create(env, databaseSettings(10, 6));

    assertThatThrownBy(guard::afterPropertiesSet)
        .isInstanceOf(IllegalStateException.class)
        .hasMessage(
            "Combined Studio admin sub-bulkhead concurrency ("
                + "tayt.studios.create.max-concurrency="
                + createLimit
                + " + tayt.studios.invites.max-concurrency="
                + invitesLimit
                + " + tayt.studios.invites.inspect.max-concurrency="
                + inspectLimit
                + " + tayt.studios.requests.max-concurrency="
                + requestsLimit
                + " = "
                + expectedSum
                + ") must be strictly less than tayt.auth.admin.max-concurrency ("
                + adminLimit
                + ")");
  }

  @Test
  void afterPropertiesSet_omittedSubBulkheadsWithAdminLimit4_failsCombinedSumCheck() {
    var env = environmentWith(Map.of("tayt.auth.admin.max-concurrency", "4"));
    var guard = ConfigurationStartupGuard.create(env, databaseSettings(10, 6));

    assertThatThrownBy(guard::afterPropertiesSet)
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining(
            "= 4) must be strictly less than tayt.auth.admin.max-concurrency (4)");
  }

  @ParameterizedTest
  @CsvSource({
    "tayt.studios.create.max-concurrency, 0",
    "tayt.studios.create.max-concurrency, 5",
    "tayt.studios.invites.max-concurrency, 0",
    "tayt.studios.invites.max-concurrency, 5",
    "tayt.studios.invites.inspect.max-concurrency, 0",
    "tayt.studios.invites.inspect.max-concurrency, 5",
    "tayt.studios.requests.max-concurrency, 0",
    "tayt.studios.requests.max-concurrency, 5"
  })
  void afterPropertiesSet_individualStudioAdminSubBulkheadOutOfBounds_failsClosed(
      String key, int value) {
    var env =
        environmentWith(Map.of("tayt.auth.admin.max-concurrency", "5", key, String.valueOf(value)));
    var guard = ConfigurationStartupGuard.create(env, databaseSettings(10, 6));

    assertThatThrownBy(guard::afterPropertiesSet)
        .isInstanceOf(IllegalStateException.class)
        .hasMessage(
            key
                + " ("
                + value
                + ") must be at least 1 and strictly less than"
                + " tayt.auth.admin.max-concurrency (5)");
  }

  @Test
  void afterPropertiesSet_explicitValidExternalPaths_passes(@TempDir Path tempDir)
      throws IOException {
    var yamlFile = tempDir.resolve("tayt.yaml");
    Files.writeString(yamlFile, "tayt: {}\n", StandardCharsets.UTF_8);
    var secretsDir = Files.createDirectory(tempDir.resolve("secrets"));
    var env =
        environmentWith(
            Map.of(
                ConfigurationStartupGuard.CONFIG_FILE_ENV, yamlFile.toString(),
                ConfigurationStartupGuard.SECRETS_DIR_ENV, secretsDir.toString()));
    var guard = ConfigurationStartupGuard.create(env, databaseSettings(10, 6));

    assertThatCode(guard::afterPropertiesSet).doesNotThrowAnyException();
  }

  private static StandardEnvironment environmentWith(Map<String, Object> properties) {
    var env = new StandardEnvironment();
    env.getPropertySources().addFirst(new MapPropertySource("test", properties));
    return env;
  }

  private static DatabaseConnectionSettings databaseSettings(
      int userMaxPoolSize, int adminMaxPoolSize) {
    return new DatabaseConnectionSettings(
        "jdbc:postgresql://localhost:5432/tayt",
        "tayt_user",
        "",
        "tayt_admin",
        "",
        -1L,
        2000L,
        1000L,
        2,
        userMaxPoolSize,
        adminMaxPoolSize);
  }
}
