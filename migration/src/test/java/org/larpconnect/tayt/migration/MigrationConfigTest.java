package org.larpconnect.tayt.migration;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

final class MigrationConfigTest {
  @Test
  void toString_plainJdbcUrl_redactsPasswordAndRetainsNonSecretMetadata() {
    var secretPassword = "super-secret-migration-password";
    var config =
        new MigrationConfig("jdbc:postgresql://db:5432/tayt", "tayt", secretPassword, 15, 1);

    var rendered = config.toString();

    assertThat(rendered)
        .contains("url=jdbc:postgresql://db:5432/tayt")
        .contains("username=tayt")
        .contains("password=[REDACTED]")
        .contains("connectRetries=15")
        .contains("connectRetriesIntervalSeconds=1")
        .doesNotContain(secretPassword);
  }

  @Test
  void toString_jdbcUrlWithQueryString_stripsQueryParametersAndRedactsPassword() {
    var secretPassword = "super-secret-migration-password";
    var querySecret = "sslpassword=hidden-key-secret";
    var config =
        new MigrationConfig(
            "jdbc:postgresql://db:5432/tayt?sslmode=require&" + querySecret,
            "tayt",
            secretPassword,
            15,
            1);

    var rendered = config.toString();

    assertThat(rendered)
        .contains("url=jdbc:postgresql://db:5432/tayt")
        .contains("password=[REDACTED]")
        .doesNotContain(secretPassword)
        .doesNotContain(querySecret)
        .doesNotContain("?");
  }

  @Test
  void sanitizedUrl_jdbcUrlWithQueryString_stripsQueryParameters() {
    var config =
        new MigrationConfig(
            "jdbc:postgresql://db:5432/tayt?password=leaked&sslmode=verify-full",
            "tayt",
            "secret",
            15,
            1);

    assertThat(config.sanitizedUrl()).isEqualTo("jdbc:postgresql://db:5432/tayt");
  }

  @Test
  void sanitizedUrl_jdbcUrlWithoutQueryString_returnsOriginalUrl() {
    var config = new MigrationConfig("jdbc:postgresql://db:5432/tayt", "tayt", "secret", 15, 1);

    assertThat(config.sanitizedUrl()).isEqualTo("jdbc:postgresql://db:5432/tayt");
  }
}
