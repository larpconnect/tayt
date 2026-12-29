package org.larpconnect.tayt.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.larpconnect.tayt.api.auth.StudioRegistrationMode;
import org.larpconnect.tayt.server.config.AdminBootstrapSettings;
import org.larpconnect.tayt.server.config.StudioRegistrationSettings;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;

final class ServerStudioConfigBindingTest {
  @Test
  void adminProperties_nullAndEmptyLists_defaultToEmptySettings() {
    @Nullable List<String> nullList = null;

    assertThat(new AdminProperties(nullList).bootstrapEmails()).isEmpty();
    assertThat(new AdminProperties(List.of()).toAdminBootstrapSettings().isEmpty()).isTrue();
  }

  @Test
  void serverStartup_externalYamlAdminAndStudioOverrides_bindsAndToleratesUnreachableDb(
      @TempDir Path tempDir) throws IOException {
    var externalYaml = tempDir.resolve("tayt.yaml");
    Files.writeString(
        externalYaml,
        """
        tayt:
          admin:
            bootstrap-emails:
              - "  OPS@Example.ORG "
              - "founder@tayt.dev"
              - "ops@example.org"
          studios:
            registration:
              mode: SELF_SERVE
              max-owned-studios-per-user: 5
            max-concurrency: 6
            create:
              max-concurrency: 1
        """,
        StandardCharsets.UTF_8);

    try (var context =
        new SpringApplicationBuilder(ServerApplication.class)
            .web(WebApplicationType.SERVLET)
            .properties("TAYT_CONFIG_FILE=" + externalYaml)
            .run(
                "--server.port=0",
                "--management.server.port=0",
                "--tayt.database.hikari.connection-timeout=500ms",
                "--tayt.database.hikari.validation-timeout=250ms")) {
      var adminBootstrap = context.getBean(AdminBootstrapSettings.class);
      var studioSettings = context.getBean(StudioRegistrationSettings.class);

      assertThat(adminBootstrap.bootstrapEmails())
          .containsExactlyInAnyOrder("ops@example.org", "founder@tayt.dev");
      assertThat(studioSettings.mode()).isEqualTo(StudioRegistrationMode.SELF_SERVE);
      assertThat(studioSettings.maxOwnedStudiosPerUser()).isEqualTo(5);
      assertThat(studioSettings.maxConcurrency()).isEqualTo(6);
      assertThat(studioSettings.createMaxConcurrency()).isEqualTo(1);
    }
  }

  @Test
  void serverStartup_invalidBootstrapEmailOrUnknownAdminKey_failsFast(@TempDir Path tempDir)
      throws IOException {
    var badEmailYaml = tempDir.resolve("bad-email.yaml");
    Files.writeString(
        badEmailYaml,
        """
        tayt:
          admin:
            bootstrap-emails:
              - "not-an-email"
        """,
        StandardCharsets.UTF_8);
    var blankEmailYaml = tempDir.resolve("blank-email.yaml");
    Files.writeString(
        blankEmailYaml,
        """
        tayt:
          admin:
            bootstrap-emails:
              - "   "
        """,
        StandardCharsets.UTF_8);
    var unknownAdminKeyYaml = tempDir.resolve("unknown-admin-key.yaml");
    Files.writeString(
        unknownAdminKeyYaml,
        """
        tayt:
          admin:
            unexpected-key: true
        """,
        StandardCharsets.UTF_8);

    assertStartupFailsWithYaml(badEmailYaml);
    assertStartupFailsWithYaml(blankEmailYaml);
    assertStartupFailsWithYaml(unknownAdminKeyYaml);
  }

  @Test
  void serverStartup_invalidStudioModeQuotaOrUnknownKey_failsFast(@TempDir Path tempDir)
      throws IOException {
    var unimplementedModeYaml = tempDir.resolve("invite-mode.yaml");
    Files.writeString(
        unimplementedModeYaml,
        """
        tayt:
          studios:
            registration:
              mode: INVITE_ONLY
        """,
        StandardCharsets.UTF_8);
    var zeroQuotaYaml = tempDir.resolve("zero-quota.yaml");
    Files.writeString(
        zeroQuotaYaml,
        """
        tayt:
          studios:
            registration:
              max-owned-studios-per-user: 0
        """,
        StandardCharsets.UTF_8);
    var unknownStudioKeyYaml = tempDir.resolve("unknown-studio-key.yaml");
    Files.writeString(
        unknownStudioKeyYaml,
        """
        tayt:
          studios:
            unknown-key: 1
        """,
        StandardCharsets.UTF_8);

    assertStartupFailsWithYaml(unimplementedModeYaml);
    assertStartupFailsWithYaml(zeroQuotaYaml);
    assertStartupFailsWithYaml(unknownStudioKeyYaml);
  }

  @Test
  void studioProperties_explicitNullRegistrationOrCreate_throwsIllegalArgumentException() {
    var validRegistration = new StudioProperties.Registration("ADMIN_ONLY", 3);
    var validCreate = new StudioProperties.Create(2);

    assertThatThrownBy(() -> new StudioProperties(null, 3, validCreate))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("tayt.studios.registration must not be null");
    assertThatThrownBy(() -> new StudioProperties(validRegistration, 3, null))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("tayt.studios.create must not be null");
  }

  @Test
  void serverStartup_invalidStudioConcurrencyBounds_failsClosed(@TempDir Path tempDir)
      throws IOException {
    var zeroConcurrencyYaml = tempDir.resolve("zero-concurrency.yaml");
    Files.writeString(
        zeroConcurrencyYaml,
        """
        tayt:
          studios:
            max-concurrency: 0
        """,
        StandardCharsets.UTF_8);
    assertStartupFailsWithYaml(zeroConcurrencyYaml);

    var zeroCreateConcurrencyYaml = tempDir.resolve("zero-create-concurrency.yaml");
    Files.writeString(
        zeroCreateConcurrencyYaml,
        """
        tayt:
          studios:
            create:
              max-concurrency: 0
        """,
        StandardCharsets.UTF_8);
    assertStartupFailsWithYaml(zeroCreateConcurrencyYaml);

    assertThatThrownBy(() ->
            new SpringApplicationBuilder(ServerApplication.class)
                .web(WebApplicationType.SERVLET)
                .run(
                    "--server.port=0",
                    "--management.server.port=0",
                    "--tayt.studios.max-concurrency=10"))
        .hasRootCauseInstanceOf(IllegalStateException.class)
        .hasRootCauseMessage(
            "tayt.studios.max-concurrency (10) must be at least 1 and strictly less than"
                + " tayt.database.user.max-pool-size (10)");

    assertThatThrownBy(() ->
            new SpringApplicationBuilder(ServerApplication.class)
                .web(WebApplicationType.SERVLET)
                .run(
                    "--server.port=0",
                    "--management.server.port=0",
                    "--tayt.studios.create.max-concurrency=4"))
        .hasRootCauseInstanceOf(IllegalStateException.class)
        .hasRootCauseMessage(
            "tayt.studios.create.max-concurrency (4) must be at least 1 and strictly less than"
                + " tayt.auth.admin.max-concurrency (4)");
  }

  private static void assertStartupFailsWithYaml(Path yamlPath) {
    assertThatThrownBy(() ->
            new SpringApplicationBuilder(ServerApplication.class)
                .web(WebApplicationType.SERVLET)
                .properties("TAYT_CONFIG_FILE=" + yamlPath)
                .run("--server.port=0", "--management.server.port=0"))
        .isInstanceOf(Exception.class);
  }
}
