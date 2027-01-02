package org.larpconnect.tayt.database;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.database.pool.DatabaseConnectionSettings;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

final class DatabasePropertiesTest {
  @Test
  void toConnectionSettings_validProperties_projectsBoundedMillisecondsAndSeconds() {
    var properties =
        new DatabaseProperties(
            "jdbc:postgresql://127.0.0.1:5432/tayt?sslmode=verify-full",
            new DatabaseProperties.UserPool("tayt_user", "user-secret", 12),
            new DatabaseProperties.AdminPool("tayt_admin", "admin-secret", 6),
            new DatabaseProperties.Hikari(-1L, Duration.ofMillis(1500), Duration.ofMillis(750)),
            Duration.ofSeconds(3),
            new DatabaseProperties.HealthProbe(Duration.ofSeconds(1)));

    var settings = properties.toConnectionSettings();

    assertThat(settings.jdbcUrl())
        .isEqualTo("jdbc:postgresql://127.0.0.1:5432/tayt?sslmode=verify-full");
    assertThat(settings.userUsername()).isEqualTo("tayt_user");
    assertThat(settings.userPassword()).isEqualTo("user-secret");
    assertThat(settings.adminUsername()).isEqualTo("tayt_admin");
    assertThat(settings.adminPassword()).isEqualTo("admin-secret");
    assertThat(settings.initializationFailTimeout()).isEqualTo(-1L);
    assertThat(settings.connectionTimeoutMs()).isEqualTo(1500L);
    assertThat(settings.validationTimeoutMs()).isEqualTo(750L);
    assertThat(settings.queryTimeoutSeconds()).isEqualTo(3);
    assertThat(settings.userMaxPoolSize()).isEqualTo(12);
    assertThat(settings.adminMaxPoolSize()).isEqualTo(6);
  }

  @Test
  void toConnectionSettings_invalidHikariTimeouts_throwsIllegalArgumentException() {
    var belowMinConn =
        sampleProperties(
            new DatabaseProperties.Hikari(-1L, Duration.ofMillis(249), Duration.ofSeconds(1)),
            Duration.ofSeconds(2),
            Duration.ofSeconds(1));
    var aboveMaxConn =
        sampleProperties(
            new DatabaseProperties.Hikari(-1L, Duration.ofMinutes(6), Duration.ofSeconds(1)),
            Duration.ofSeconds(2),
            Duration.ofSeconds(1));
    var subMilliConn =
        sampleProperties(
            new DatabaseProperties.Hikari(
                -1L, Duration.ofMillis(250).plusNanos(500), Duration.ofMillis(250)),
            Duration.ofSeconds(2),
            Duration.ofSeconds(1));
    var negativeValidation =
        sampleProperties(
            new DatabaseProperties.Hikari(-1L, Duration.ofSeconds(2), Duration.ofMillis(-10)),
            Duration.ofSeconds(2),
            Duration.ofSeconds(1));

    assertThatThrownBy(belowMinConn::toConnectionSettings)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("hikari.connection-timeout");
    assertThatThrownBy(aboveMaxConn::toConnectionSettings)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("hikari.connection-timeout");
    assertThatThrownBy(subMilliConn::toConnectionSettings)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("whole number of milliseconds");
    assertThatThrownBy(negativeValidation::toConnectionSettings)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("hikari.validation-timeout");
  }

  @Test
  void toConnectionSettings_invalidQueryTimeout_throwsIllegalArgumentException() {
    var zeroQuery = sampleProperties(defaultHikari(), Duration.ZERO, Duration.ofSeconds(1));
    var subSecondQuery =
        sampleProperties(defaultHikari(), Duration.ofMillis(500), Duration.ofSeconds(1));
    var fractionalQuery =
        sampleProperties(defaultHikari(), Duration.ofMillis(1500), Duration.ofSeconds(1));
    var excessiveQuery =
        sampleProperties(defaultHikari(), Duration.ofMinutes(6), Duration.ofSeconds(1));

    assertThatThrownBy(zeroQuery::toConnectionSettings)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("between 1s and 5m");
    assertThatThrownBy(subSecondQuery::toConnectionSettings)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("between 1s and 5m");
    assertThatThrownBy(fractionalQuery::toConnectionSettings)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("whole number of seconds");
    assertThatThrownBy(excessiveQuery::toConnectionSettings)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("between 1s and 5m");
  }

  @Test
  void toConnectionSettings_forbiddenJdbcUrls_throwsRedactedIllegalArgumentException() {
    var wrongScheme =
        propertiesWithUrlAndRoles("jdbc:mysql://localhost:3306/tayt", "tayt_user", "tayt_admin");
    var missingHost = propertiesWithUrlAndRoles("jdbc:postgresql://", "tayt_user", "tayt_admin");
    var userinfoUrl =
        propertiesWithUrlAndRoles(
            "jdbc:postgresql://tayt:secret-in-url@localhost:5432/tayt", "tayt_user", "tayt_admin");
    var fragmentUrl =
        propertiesWithUrlAndRoles(
            "jdbc:postgresql://localhost:5432/tayt#secret-frag", "tayt_user", "tayt_admin");
    var forbiddenParamUrl =
        propertiesWithUrlAndRoles(
            "jdbc:postgresql://localhost:5432/tayt?sslmode=require&PASSWORD=leaked-pw",
            "tayt_user",
            "tayt_admin");
    var forbiddenSemicolonParam =
        propertiesWithUrlAndRoles(
            "jdbc:postgresql://localhost:5432/tayt?sslmode=require;socketFactory=evil.Factory",
            "tayt_user",
            "tayt_admin");

    assertThatThrownBy(wrongScheme::toConnectionSettings)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("jdbc:postgresql://");
    assertThatThrownBy(missingHost::toConnectionSettings)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("host");
    assertThatThrownBy(userinfoUrl::toConnectionSettings)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("userinfo")
        .hasMessageNotContaining("secret-in-url");
    assertThatThrownBy(fragmentUrl::toConnectionSettings)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("fragment")
        .hasMessageNotContaining("secret-frag");
    assertThatThrownBy(forbiddenParamUrl::toConnectionSettings)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("password")
        .hasMessageNotContaining("leaked-pw");
    assertThatThrownBy(forbiddenSemicolonParam::toConnectionSettings)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("socketfactory")
        .hasMessageNotContaining("evil.Factory");
  }

  @Test
  void toConnectionSettings_invalidOrDuplicateRoles_throwsIllegalArgumentException() {
    var sameRoles =
        propertiesWithUrlAndRoles(
            "jdbc:postgresql://localhost:5432/tayt", "tayt_user", "tayt_user");
    var privilegedUser =
        propertiesWithUrlAndRoles(
            "jdbc:postgresql://localhost:5432/tayt", "postgres", "tayt_admin");
    var privilegedAdmin =
        propertiesWithUrlAndRoles("jdbc:postgresql://localhost:5432/tayt", "tayt_user", "TAYT");
    var blankUser =
        propertiesWithUrlAndRoles("jdbc:postgresql://localhost:5432/tayt", "   ", "tayt_admin");

    assertThatThrownBy(sameRoles::toConnectionSettings)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("distinct roles");
    assertThatThrownBy(privilegedUser::toConnectionSettings)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("privileged role");
    assertThatThrownBy(privilegedAdmin::toConnectionSettings)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("privileged role");
    assertThatThrownBy(blankUser::toConnectionSettings)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("must not be blank");
  }

  @Test
  void validatedHealthProbeCacheTtl_zeroOrPositiveDuration_returnsDuration() {
    var zeroTtl = sampleProperties(defaultHikari(), Duration.ofSeconds(2), Duration.ZERO);
    var positiveTtl =
        sampleProperties(defaultHikari(), Duration.ofSeconds(2), Duration.ofMillis(250));

    assertThat(zeroTtl.validatedHealthProbeCacheTtl()).isEqualTo(Duration.ZERO);
    assertThat(positiveTtl.validatedHealthProbeCacheTtl()).isEqualTo(Duration.ofMillis(250));
  }

  @Test
  void validatedHealthProbeCacheTtl_negativeOrExcessiveDuration_throwsIllegalArgumentException() {
    var negativeTtl =
        sampleProperties(defaultHikari(), Duration.ofSeconds(2), Duration.ofMillis(-1));
    var excessiveTtl =
        sampleProperties(defaultHikari(), Duration.ofSeconds(2), Duration.ofSeconds(61));

    assertThatThrownBy(negativeTtl::validatedHealthProbeCacheTtl)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("cacheTtl");
    assertThatThrownBy(excessiveTtl::validatedHealthProbeCacheTtl)
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("cacheTtl");
  }

  @Test
  void toString_withQueryFragmentAndUserinfo_redactsSecretsAndStripsSensitiveParts() {
    var plain =
        propertiesWithUrlAndRoles(
            "jdbc:postgresql://localhost:5432/tayt", "tayt_user", "tayt_admin");
    var sensitive =
        propertiesWithUrlAndRoles(
            "jdbc:postgresql://user:url-pass@localhost:5432/tayt?password=url-secret#frag-secret",
            "tayt_user",
            "tayt_admin");

    assertThat(plain.toString())
        .contains("url=jdbc:postgresql://localhost:5432/tayt,")
        .contains("password=[REDACTED]")
        .doesNotContain("u-secret")
        .doesNotContain("a-secret");
    assertThat(sensitive.toString())
        .contains("url=jdbc:postgresql://[REDACTED]@localhost:5432/tayt,")
        .contains("password=[REDACTED]")
        .doesNotContain("url-pass")
        .doesNotContain("url-secret")
        .doesNotContain("frag-secret");
    assertThat(DatabaseConnectionSettings.sanitizeJdbcUrl("plain-without-scheme#frag"))
        .isEqualTo("plain-without-scheme");
  }

  @Test
  void bind_emptyConfiguration_appliesDefaultAdminMaxPoolSizeOfSix() {
    var binder = new Binder(new MapConfigurationPropertySource(Map.of()));

    var properties = binder.bindOrCreate("tayt.database", DatabaseProperties.class);

    assertThat(properties.admin().maxPoolSize()).isEqualTo(6);
    assertThat(properties.user().maxPoolSize()).isEqualTo(10);
  }

  private static DatabaseProperties.Hikari defaultHikari() {
    return new DatabaseProperties.Hikari(-1L, Duration.ofSeconds(2), Duration.ofSeconds(1));
  }

  private static DatabaseProperties sampleProperties(
      DatabaseProperties.Hikari hikari, Duration queryTimeout, Duration cacheTtl) {
    return new DatabaseProperties(
        "jdbc:postgresql://localhost:5432/tayt",
        new DatabaseProperties.UserPool("tayt_user", "u-secret", 10),
        new DatabaseProperties.AdminPool("tayt_admin", "a-secret", 6),
        hikari,
        queryTimeout,
        new DatabaseProperties.HealthProbe(cacheTtl));
  }

  private static DatabaseProperties propertiesWithUrlAndRoles(
      String url, String userUsername, String adminUsername) {
    return new DatabaseProperties(
        url,
        new DatabaseProperties.UserPool(userUsername, "u-secret", 10),
        new DatabaseProperties.AdminPool(adminUsername, "a-secret", 6),
        defaultHikari(),
        Duration.ofSeconds(2),
        new DatabaseProperties.HealthProbe(Duration.ofSeconds(1)));
  }
}
