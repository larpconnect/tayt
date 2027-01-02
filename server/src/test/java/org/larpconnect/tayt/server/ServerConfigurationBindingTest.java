package org.larpconnect.tayt.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.larpconnect.tayt.api.auth.AuthHttpSettings;
import org.larpconnect.tayt.api.auth.StudioRegistrationMode;
import org.larpconnect.tayt.api.studio.StudioInviteService;
import org.larpconnect.tayt.api.studio.StudioRequestService;
import org.larpconnect.tayt.database.DatabaseProperties;
import org.larpconnect.tayt.database.pool.DatabaseConnectionSettings;
import org.larpconnect.tayt.server.auth.GoogleOidcSettings;
import org.larpconnect.tayt.server.config.AdminBootstrapSettings;
import org.larpconnect.tayt.server.config.StudioRegistrationSettings;
import org.larpconnect.tayt.server.studio.StudioInviteBulkhead;
import org.larpconnect.tayt.server.studio.StudioInviteInspectBulkhead;
import org.larpconnect.tayt.server.studio.StudioRequestBulkhead;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

final class ServerConfigurationBindingTest {
  @Test
  void healthProperties_validAndBlankDrainFile_validatesAndTrims(@TempDir Path tempDir) {
    var expectedDrainPath = tempDir.resolve("tayt-drain");
    var properties = new HealthProperties(" " + expectedDrainPath + " ");

    assertThat(properties.drainFilePath()).isEqualTo(expectedDrainPath);
    assertThatThrownBy(() -> new HealthProperties("   "))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("drain-file");
  }

  @Test
  void googleOidcProperties_toString_redactsClientSecretAndIssuerCredentials() {
    var properties =
        new GoogleOidcProperties(
            "client-id-123",
            "super-secret-value",
            "https://user:issuer-secret@idp.example.com?tok=qsecret",
            Duration.ofMinutes(10),
            Duration.ofSeconds(5),
            Duration.ofSeconds(5));

    assertThat(properties.toString())
        .contains("clientId=client-id-123")
        .contains("clientSecret=[REDACTED]")
        .contains("issuerUri=https://idp.example.com")
        .doesNotContain("super-secret-value")
        .doesNotContain("issuer-secret")
        .doesNotContain("qsecret");
  }

  @Test
  void serverStartup_absentDefaultExternalPaths_startsWithApplicationYamlDefaults() {
    try (var context =
        new SpringApplicationBuilder(ServerApplication.class)
            .web(WebApplicationType.SERVLET)
            .run("--server.port=0", "--management.server.port=0")) {
      var authHttp = context.getBean(AuthHttpSettings.class);
      var googleOidc = context.getBean(GoogleOidcSettings.class);
      var database = context.getBean(DatabaseConnectionSettings.class);
      var adminBootstrap = context.getBean(AdminBootstrapSettings.class);
      var studioRegistration = context.getBean(StudioRegistrationSettings.class);

      assertThat(authHttp.publicBaseUrl()).isEqualTo(URI.create("http://localhost:8080"));
      assertThat(googleOidc.isConfigured()).isFalse();
      assertThat(googleOidc.issuerUri()).isEqualTo(GoogleOidcSettings.DEFAULT_ISSUER_URI);
      assertThat(database.connectionTimeoutMs()).isEqualTo(2000L);
      assertThat(database.validationTimeoutMs()).isEqualTo(1000L);
      assertThat(database.queryTimeoutSeconds()).isEqualTo(2);
      assertThat(database.adminMaxPoolSize()).isEqualTo(6);
      assertThat(adminBootstrap.bootstrapEmails()).isEmpty();
      assertThat(studioRegistration.mode()).isEqualTo(StudioRegistrationMode.ADMIN_ONLY);
      assertThat(studioRegistration.maxOwnedStudiosPerUser()).isEqualTo(3);
      assertThat(studioRegistration.maxOpenRequestsPerUser()).isEqualTo(1);
      assertThat(studioRegistration.inviteTtl()).isEqualTo(Duration.ofDays(7));
      assertThat(studioRegistration.maxConcurrency()).isEqualTo(3);
      assertThat(studioRegistration.createMaxConcurrency()).isEqualTo(1);
      assertThat(studioRegistration.invitesMaxConcurrency()).isEqualTo(1);
      assertThat(studioRegistration.inviteInspectMaxConcurrency()).isEqualTo(1);
      assertThat(studioRegistration.requestsMaxConcurrency()).isEqualTo(1);
      assertThat(context.getBean(StudioInviteBulkhead.class)).isNotNull();
      assertThat(context.getBean(StudioInviteInspectBulkhead.class)).isNotNull();
      assertThat(context.getBean(StudioInviteService.class)).isNotNull();
      assertThat(context.getBean(StudioRequestBulkhead.class)).isNotNull();
      assertThat(context.getBean(StudioRequestService.class)).isNotNull();
    }
  }

  @Test
  void serverStartup_explicitMissingExternalPaths_failsClosed(@TempDir Path tempDir) {
    assertThatThrownBy(() ->
            new SpringApplicationBuilder(ServerApplication.class)
                .web(WebApplicationType.SERVLET)
                .properties("TAYT_CONFIG_FILE=" + tempDir.resolve("missing.yaml"))
                .run("--server.port=0", "--management.server.port=0"))
        .hasRootCauseInstanceOf(IllegalStateException.class)
        .hasRootCauseMessage(
            "Configured TAYT_CONFIG_FILE does not exist or is not readable: "
                + tempDir.resolve("missing.yaml"));

    assertThatThrownBy(() ->
            new SpringApplicationBuilder(ServerApplication.class)
                .web(WebApplicationType.SERVLET)
                .properties("TAYT_SECRETS_DIR=" + tempDir.resolve("missing-secrets"))
                .run("--server.port=0", "--management.server.port=0"))
        .hasRootCauseInstanceOf(IllegalStateException.class)
        .hasRootCauseMessage(
            "Configured TAYT_SECRETS_DIR does not exist or is not a readable directory: "
                + tempDir.resolve("missing-secrets"));
  }

  @Test
  void serverStartup_layeredYamlConfigtreeEnvAndCli_appliesExpectedPrecedence(@TempDir Path tempDir)
      throws IOException {
    var externalYaml = tempDir.resolve("tayt.yaml");
    var secretsDir = Files.createDirectory(tempDir.resolve("secrets"));
    var customDrain = tempDir.resolve("custom-drain");
    writeLayeredConfigFiles(externalYaml, secretsDir, customDrain);
    var environment = new StandardEnvironment();
    environment
        .getPropertySources()
        .addFirst(
            new SystemEnvironmentPropertySource(
                "testEnv", Map.of("TAYT_DATABASE_QUERY_TIMEOUT", "6s")));

    try (var context =
        new SpringApplicationBuilder(ServerApplication.class)
            .web(WebApplicationType.SERVLET)
            .environment(environment)
            .properties(
                // Spring properties substitute ${TAYT_CONFIG_FILE} and ${TAYT_SECRETS_DIR}.
                "TAYT_CONFIG_FILE=" + externalYaml, "TAYT_SECRETS_DIR=" + secretsDir)
            .run(
                "--server.port=0",
                "--management.server.port=0",
                "--tayt.public-base-url=https://cli.example.com")) {
      assertLayeredBindings(context, customDrain);
    }
  }

  @Test
  void serverStartup_invalidYamlWithSecrets_failsFastWithoutLeakingSecrets(@TempDir Path tempDir)
      throws IOException {
    var invalidYaml = tempDir.resolve("invalid.yaml");
    var secretsDir = Files.createDirectory(tempDir.resolve("secrets"));
    Files.writeString(
        invalidYaml,
        """
        tayt:
          public-base-url: "ftp://user:url-cred-secret@invalid.example.com?tok=qsecret"
          auth:
            google:
              client-id: "valid-client-id"
        """,
        StandardCharsets.UTF_8);
    Files.writeString(
        secretsDir.resolve("tayt.auth.google.client-secret"),
        "super-secret-oidc-value",
        StandardCharsets.UTF_8);

    assertThatThrownBy(() ->
            new SpringApplicationBuilder(ServerApplication.class)
                .web(WebApplicationType.SERVLET)
                .properties("TAYT_CONFIG_FILE=" + invalidYaml, "TAYT_SECRETS_DIR=" + secretsDir)
                .run("--server.port=0", "--management.server.port=0"))
        .hasRootCauseInstanceOf(IllegalArgumentException.class)
        .hasRootCauseMessage(
            "publicBaseUrl must be an absolute http(s) URI with a host: ftp://invalid.example.com")
        .satisfies(ex ->
            assertNoSecretsInThrowableChain(
                ex, "url-cred-secret", "qsecret", "super-secret-oidc-value"));
  }

  @Test
  void serverStartup_unknownLeafKeyOrEmptyDuration_failsFast(@TempDir Path tempDir)
      throws IOException {
    var unknownKeyYaml = tempDir.resolve("unknown-key.yaml");
    Files.writeString(
        unknownKeyYaml,
        """
        tayt:
          health:
            unknown-key: true
        """,
        StandardCharsets.UTF_8);
    var emptyDurationYaml = tempDir.resolve("empty-duration.yaml");
    Files.writeString(
        emptyDurationYaml,
        """
        tayt:
          database:
            query-timeout: ""
        """,
        StandardCharsets.UTF_8);

    assertThatThrownBy(() ->
            new SpringApplicationBuilder(ServerApplication.class)
                .web(WebApplicationType.SERVLET)
                .properties("TAYT_CONFIG_FILE=" + unknownKeyYaml)
                .run("--server.port=0", "--management.server.port=0"))
        .isInstanceOf(Exception.class);

    assertThatThrownBy(() ->
            new SpringApplicationBuilder(ServerApplication.class)
                .web(WebApplicationType.SERVLET)
                .properties("TAYT_CONFIG_FILE=" + emptyDurationYaml)
                .run("--server.port=0", "--management.server.port=0"))
        .isInstanceOf(Exception.class);
  }

  @Test
  void serverStartup_forbiddenMigrationKeyOrExcessiveConcurrency_failsClosed() {
    var envWithSuperuser = new StandardEnvironment();
    envWithSuperuser
        .getPropertySources()
        .addFirst(
            new SystemEnvironmentPropertySource(
                "testEnv", Map.of("TAYT_DATABASE_SUPERUSER_PASSWORD", "never-leak-superuser-pw")));

    assertThatThrownBy(() ->
            new SpringApplicationBuilder(ServerApplication.class)
                .web(WebApplicationType.SERVLET)
                .environment(envWithSuperuser)
                .run("--server.port=0", "--management.server.port=0"))
        .hasRootCauseInstanceOf(IllegalStateException.class)
        .hasRootCauseMessage(
            "Forbidden migration or superuser configuration key present in server environment: "
                + "TAYT_DATABASE_SUPERUSER_PASSWORD")
        .satisfies(ex -> assertNoSecretsInThrowableChain(ex, "never-leak-superuser-pw"));

    assertThatThrownBy(() ->
            new SpringApplicationBuilder(ServerApplication.class)
                .web(WebApplicationType.SERVLET)
                .run(
                    "--server.port=0",
                    "--management.server.port=0",
                    "--tayt.database.admin.max-pool-size=4",
                    "--tayt.auth.admin.max-concurrency=4"))
        .hasRootCauseInstanceOf(IllegalStateException.class)
        .hasRootCauseMessage(
            "tayt.auth.admin.max-concurrency (4) must be at least 1 and strictly less than"
                + " tayt.database.admin.max-pool-size (4)");
  }

  private static void assertLayeredBindings(
      ConfigurableApplicationContext context, Path customDrain) {
    var authHttp = context.getBean(AuthHttpSettings.class);
    var googleOidc = context.getBean(GoogleOidcSettings.class);
    var googleOidcProps = context.getBean(GoogleOidcProperties.class);
    var database = context.getBean(DatabaseConnectionSettings.class);
    var databaseProps = context.getBean(DatabaseProperties.class);
    var healthProperties = context.getBean(HealthProperties.class);

    assertThat(authHttp.publicBaseUrl()).isEqualTo(URI.create("https://cli.example.com"));
    assertThat(authHttp.secureCookie()).isTrue();
    assertThat(googleOidc.isConfigured()).isTrue();
    assertThat(googleOidc.clientId()).isEqualTo("yaml-google-client-id");
    assertThat(googleOidc.clientSecret()).isEqualTo("secret-tree-google-secret");
    assertThat(googleOidc.issuerUri()).isEqualTo(URI.create("https://issuer.example.com"));
    assertThat(database.userPassword()).isEqualTo("secret-tree-user-password");
    assertThat(database.connectionTimeoutMs()).isEqualTo(3000L);
    assertThat(database.validationTimeoutMs()).isEqualTo(1500L);
    assertThat(database.queryTimeoutSeconds()).isEqualTo(6);
    assertThat(healthProperties.drainFilePath()).isEqualTo(customDrain);
    assertThat(googleOidc.toString()).doesNotContain("secret-tree-google-secret");
    assertThat(googleOidcProps.toString()).doesNotContain("secret-tree-google-secret");
    assertThat(database.toString()).doesNotContain("secret-tree-user-password");
    assertThat(databaseProps.toString()).doesNotContain("secret-tree-user-password");
  }

  private static void assertNoSecretsInThrowableChain(Throwable throwable, String... secrets) {
    Throwable current = throwable;
    while (current != null) {
      var message = current.getMessage();
      if (message != null) {
        for (var secret : secrets) {
          assertThat(message).doesNotContain(secret);
        }
      }
      current = current.getCause();
    }
  }

  private static void writeLayeredConfigFiles(Path externalYaml, Path secretsDir, Path customDrain)
      throws IOException {
    var yamlContent =
        """
        tayt:
          public-base-url: "https://yaml.example.com"
          health:
            drain-file: "{{DRAIN_PATH}}"
          database:
            query-timeout: 4s
            hikari:
              connection-timeout: 3s
              validation-timeout: 1500ms
            user:
              password: "yaml-user-password"
          auth:
            google:
              client-id: "yaml-google-client-id"
              client-secret: "yaml-google-secret-overridden"
              issuer-uri: "https://issuer.example.com"
        """
            .replace("{{DRAIN_PATH}}", customDrain.toString());
    Files.writeString(externalYaml, yamlContent, StandardCharsets.UTF_8);
    // Google OIDC secrets are trimmed by GoogleOidcSettings; DB passwords remain verbatim.
    Files.writeString(
        secretsDir.resolve("tayt.auth.google.client-secret"),
        "secret-tree-google-secret\n",
        StandardCharsets.UTF_8);
    Files.writeString(
        secretsDir.resolve("tayt.database.user.password"),
        "secret-tree-user-password",
        StandardCharsets.UTF_8);
  }
}
