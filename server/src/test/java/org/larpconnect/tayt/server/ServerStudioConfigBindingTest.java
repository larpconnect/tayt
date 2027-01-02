package org.larpconnect.tayt.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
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
    var externalYaml =
        writeYaml(
            tempDir,
            "tayt.yaml",
            """
            tayt:
              admin:
                bootstrap-emails: ["  OPS@Example.ORG ", "founder@tayt.dev", "ops@example.org"]
              studios:
                registration:
                  mode: SELF_SERVE
                  max-owned-studios-per-user: 5
                  max-open-requests-per-user: 2
                  invite-ttl: 14d
                max-concurrency: 6
                create: { max-concurrency: 1 }
                invites: { max-concurrency: 1, inspect: { max-concurrency: 1 } }
                requests: { max-concurrency: 1 }
            """);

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
      assertThat(studioSettings.maxOpenRequestsPerUser()).isEqualTo(2);
      assertThat(studioSettings.inviteTtl()).isEqualTo(Duration.ofDays(14));
      assertThat(studioSettings.maxConcurrency()).isEqualTo(6);
      assertThat(studioSettings.createMaxConcurrency()).isEqualTo(1);
      assertThat(studioSettings.invitesMaxConcurrency()).isEqualTo(1);
      assertThat(studioSettings.inviteInspectMaxConcurrency()).isEqualTo(1);
      assertThat(studioSettings.requestsMaxConcurrency()).isEqualTo(1);
    }
  }

  @Test
  void serverStartup_inviteOnlyAndAdminApprovalModes_bindCleanly(@TempDir Path tempDir)
      throws IOException {
    var inviteOnlyYaml =
        writeYaml(
            tempDir,
            "invite-only.yaml",
            """
            tayt:
              studios:
                registration: { mode: INVITE_ONLY, invite-ttl: 1m }
            """);
    try (var context =
        new SpringApplicationBuilder(ServerApplication.class)
            .web(WebApplicationType.SERVLET)
            .properties("TAYT_CONFIG_FILE=" + inviteOnlyYaml)
            .run("--server.port=0", "--management.server.port=0")) {
      var studioSettings = context.getBean(StudioRegistrationSettings.class);
      assertThat(studioSettings.mode()).isEqualTo(StudioRegistrationMode.INVITE_ONLY);
      assertThat(studioSettings.inviteTtl()).isEqualTo(Duration.ofMinutes(1));
    }

    var adminApprovalYaml =
        writeYaml(
            tempDir,
            "admin-approval.yaml",
            """
            tayt:
              studios:
                registration: { mode: ADMIN_APPROVAL, max-open-requests-per-user: 2 }
            """);
    try (var context =
        new SpringApplicationBuilder(ServerApplication.class)
            .web(WebApplicationType.SERVLET)
            .properties("TAYT_CONFIG_FILE=" + adminApprovalYaml)
            .run("--server.port=0", "--management.server.port=0")) {
      var studioSettings = context.getBean(StudioRegistrationSettings.class);
      assertThat(studioSettings.mode()).isEqualTo(StudioRegistrationMode.ADMIN_APPROVAL);
      assertThat(studioSettings.maxOpenRequestsPerUser()).isEqualTo(2);
    }
  }

  @Test
  void serverStartup_invalidBootstrapEmailOrUnknownAdminKey_failsFast(@TempDir Path tempDir)
      throws IOException {
    assertStartupFailsWithYaml(
        writeYaml(tempDir, "bad.yaml", "tayt:\n  admin:\n    bootstrap-emails: [\"not-email\"]\n"));
    assertStartupFailsWithYaml(
        writeYaml(tempDir, "blank.yaml", "tayt:\n  admin:\n    bootstrap-emails: [\"   \"]\n"));
    assertStartupFailsWithYaml(
        writeYaml(tempDir, "unk.yaml", "tayt:\n  admin:\n    unexpected-key: true\n"));
  }

  @Test
  void serverStartup_invalidStudioModeQuotaOrUnknownKey_failsFast(@TempDir Path tempDir)
      throws IOException {
    assertStartupFailsWithYaml(
        writeYaml(
            tempDir,
            "unknown-mode.yaml",
            "tayt:\n  studios:\n    registration:\n      mode: CURATED_ONLY\n"));
    assertStartupFailsWithYaml(
        writeYaml(
            tempDir,
            "zero-quota.yaml",
            "tayt:\n  studios:\n    registration:\n      max-owned-studios-per-user: 0\n"));
    assertStartupFailsWithYaml(
        writeYaml(
            tempDir,
            "zero-open.yaml",
            "tayt:\n  studios:\n    registration:\n      max-open-requests-per-user: 0\n"));
    assertStartupFailsWithYaml(
        writeYaml(tempDir, "unknown-studio.yaml", "tayt:\n  studios:\n    unknown-key: 1\n"));
  }

  @Test
  void serverStartup_invalidInviteTtl_failsFast(@TempDir Path tempDir) throws IOException {
    assertStartupFailsWithYaml(
        writeYaml(
            tempDir,
            "short.yaml",
            "tayt:\n  studios:\n    registration:\n      invite-ttl: 59s\n"));
    assertStartupFailsWithYaml(
        writeYaml(
            tempDir, "long.yaml", "tayt:\n  studios:\n    registration:\n      invite-ttl: 91d\n"));
    assertStartupFailsWithYaml(
        writeYaml(
            tempDir,
            "empty.yaml",
            "tayt:\n  studios:\n    registration:\n      invite-ttl: \"\"\n"));
  }

  @Test
  void studioProperties_explicitNullBlocksOrInviteTtl_throwsIllegalArgumentException() {
    var validRegistration =
        new StudioProperties.Registration("ADMIN_ONLY", 3, 1, Duration.ofDays(7));
    var validCreate = new StudioProperties.Create(1);
    var validInspect = new StudioProperties.Invites.Inspect(1);
    var validInvites = new StudioProperties.Invites(1, validInspect);
    var validRequests = new StudioProperties.Requests(1);

    assertThatThrownBy(
            () -> new StudioProperties(null, 3, validCreate, validInvites, validRequests))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("tayt.studios.registration must not be null");
    assertThatThrownBy(
            () -> new StudioProperties(validRegistration, 3, null, validInvites, validRequests))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("tayt.studios.create must not be null");
    assertThatThrownBy(
            () -> new StudioProperties(validRegistration, 3, validCreate, null, validRequests))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("tayt.studios.invites must not be null");
    assertThatThrownBy(
            () -> new StudioProperties(validRegistration, 3, validCreate, validInvites, null))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("tayt.studios.requests must not be null");
    assertThatThrownBy(() -> new StudioProperties.Invites(1, null))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("tayt.studios.invites.inspect must not be null");
    assertThatThrownBy(() -> new StudioProperties.Registration("ADMIN_ONLY", 3, 1, null))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("tayt.studios.registration.invite-ttl must not be null");
  }

  @Test
  void serverStartup_zeroStudioConcurrencyBounds_failsClosed(@TempDir Path tempDir)
      throws IOException {
    assertStartupFailsWithYaml(
        writeYaml(tempDir, "z1.yaml", "tayt:\n  studios:\n    max-concurrency: 0\n"));
    assertStartupFailsWithYaml(
        writeYaml(
            tempDir, "z2.yaml", "tayt:\n  studios:\n    create:\n      max-concurrency: 0\n"));
    assertStartupFailsWithYaml(
        writeYaml(
            tempDir, "z3.yaml", "tayt:\n  studios:\n    invites:\n      max-concurrency: 0\n"));
    assertStartupFailsWithYaml(
        writeYaml(
            tempDir,
            "z4.yaml",
            "tayt:\n  studios:\n    invites:\n      inspect:\n        max-concurrency: 0\n"));
    assertStartupFailsWithYaml(
        writeYaml(
            tempDir, "z5.yaml", "tayt:\n  studios:\n    requests:\n      max-concurrency: 0\n"));
  }

  private static Path writeYaml(Path dir, String name, String yaml) throws IOException {
    var path = dir.resolve(name);
    Files.writeString(path, yaml, StandardCharsets.UTF_8);
    return path;
  }

  @Test
  void serverStartup_excessiveStudioConcurrencyCeilings_failsClosed() {
    assertStartupFailsWithIllegalState(
        "tayt.studios.max-concurrency (10) must be at least 1 and strictly less than"
            + " tayt.database.user.max-pool-size (10)",
        "--tayt.studios.max-concurrency=10");
    assertStartupFailsWithIllegalState(
        "tayt.studios.create.max-concurrency (5) must be at least 1 and strictly less than"
            + " tayt.auth.admin.max-concurrency (5)",
        "--tayt.studios.create.max-concurrency=5");
    assertStartupFailsWithIllegalState(
        "tayt.studios.invites.max-concurrency (5) must be at least 1 and strictly less than"
            + " tayt.auth.admin.max-concurrency (5)",
        "--tayt.studios.invites.max-concurrency=5");
    assertStartupFailsWithIllegalState(
        "tayt.studios.invites.inspect.max-concurrency (5) must be at least 1 and strictly less"
            + " than tayt.auth.admin.max-concurrency (5)",
        "--tayt.studios.invites.inspect.max-concurrency=5");
    assertStartupFailsWithIllegalState(
        "tayt.studios.requests.max-concurrency (5) must be at least 1 and strictly less"
            + " than tayt.auth.admin.max-concurrency (5)",
        "--tayt.studios.requests.max-concurrency=5");
    assertStartupFailsWithIllegalState(
        "Combined Studio admin sub-bulkhead concurrency ("
            + "tayt.studios.create.max-concurrency=2 + tayt.studios.invites.max-concurrency=1"
            + " + tayt.studios.invites.inspect.max-concurrency=1"
            + " + tayt.studios.requests.max-concurrency=1 = 5) must be strictly less than"
            + " tayt.auth.admin.max-concurrency (5)",
        "--tayt.studios.create.max-concurrency=2");
  }

  private static void assertStartupFailsWithIllegalState(
      String expectedRootMessage, String extraArg) {
    assertThatThrownBy(() ->
            new SpringApplicationBuilder(ServerApplication.class)
                .web(WebApplicationType.SERVLET)
                .run("--server.port=0", "--management.server.port=0", extraArg))
        .hasRootCauseInstanceOf(IllegalStateException.class)
        .hasRootCauseMessage(expectedRootMessage);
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
