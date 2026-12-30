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
              invite-ttl: 14d
            max-concurrency: 6
            create:
              max-concurrency: 1
            invites:
              max-concurrency: 1
              inspect:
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
      assertThat(studioSettings.inviteTtl()).isEqualTo(Duration.ofDays(14));
      assertThat(studioSettings.maxConcurrency()).isEqualTo(6);
      assertThat(studioSettings.createMaxConcurrency()).isEqualTo(1);
      assertThat(studioSettings.invitesMaxConcurrency()).isEqualTo(1);
      assertThat(studioSettings.inviteInspectMaxConcurrency()).isEqualTo(1);
    }
  }

  @Test
  void serverStartup_inviteOnlyMode_bindsCleanly(@TempDir Path tempDir) throws IOException {
    var inviteOnlyYaml = tempDir.resolve("invite-only.yaml");
    Files.writeString(
        inviteOnlyYaml,
        """
        tayt:
          studios:
            registration:
              mode: INVITE_ONLY
              invite-ttl: 1m
        """,
        StandardCharsets.UTF_8);

    try (var context =
        new SpringApplicationBuilder(ServerApplication.class)
            .web(WebApplicationType.SERVLET)
            .properties("TAYT_CONFIG_FILE=" + inviteOnlyYaml)
            .run("--server.port=0", "--management.server.port=0")) {
      var studioSettings = context.getBean(StudioRegistrationSettings.class);

      assertThat(studioSettings.mode()).isEqualTo(StudioRegistrationMode.INVITE_ONLY);
      assertThat(studioSettings.allowSelfServe()).isFalse();
      assertThat(studioSettings.inviteTtl()).isEqualTo(Duration.ofMinutes(1));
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
    var unimplementedModeYaml = tempDir.resolve("admin-approval-mode.yaml");
    Files.writeString(
        unimplementedModeYaml,
        """
        tayt:
          studios:
            registration:
              mode: ADMIN_APPROVAL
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
  void serverStartup_invalidInviteTtl_failsFast(@TempDir Path tempDir) throws IOException {
    var shortInviteTtlYaml = tempDir.resolve("short-invite-ttl.yaml");
    Files.writeString(
        shortInviteTtlYaml,
        """
        tayt:
          studios:
            registration:
              invite-ttl: 59s
        """,
        StandardCharsets.UTF_8);
    var longInviteTtlYaml = tempDir.resolve("long-invite-ttl.yaml");
    Files.writeString(
        longInviteTtlYaml,
        """
        tayt:
          studios:
            registration:
              invite-ttl: 91d
        """,
        StandardCharsets.UTF_8);
    var emptyInviteTtlYaml = tempDir.resolve("empty-invite-ttl.yaml");
    Files.writeString(
        emptyInviteTtlYaml,
        """
        tayt:
          studios:
            registration:
              invite-ttl: ""
        """,
        StandardCharsets.UTF_8);

    assertStartupFailsWithYaml(shortInviteTtlYaml);
    assertStartupFailsWithYaml(longInviteTtlYaml);
    assertStartupFailsWithYaml(emptyInviteTtlYaml);
  }

  @Test
  void studioProperties_explicitNullBlocksOrInviteTtl_throwsIllegalArgumentException() {
    var validRegistration = new StudioProperties.Registration("ADMIN_ONLY", 3, Duration.ofDays(7));
    var validCreate = new StudioProperties.Create(1);
    var validInspect = new StudioProperties.Invites.Inspect(1);
    var validInvites = new StudioProperties.Invites(1, validInspect);

    assertThatThrownBy(() -> new StudioProperties(null, 3, validCreate, validInvites))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("tayt.studios.registration must not be null");
    assertThatThrownBy(() -> new StudioProperties(validRegistration, 3, null, validInvites))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("tayt.studios.create must not be null");
    assertThatThrownBy(() -> new StudioProperties(validRegistration, 3, validCreate, null))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("tayt.studios.invites must not be null");
    assertThatThrownBy(() -> new StudioProperties.Invites(1, null))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("tayt.studios.invites.inspect must not be null");
    assertThatThrownBy(() -> new StudioProperties.Registration("ADMIN_ONLY", 3, null))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessage("tayt.studios.registration.invite-ttl must not be null");
  }

  @Test
  void serverStartup_zeroStudioConcurrencyBounds_failsClosed(@TempDir Path tempDir)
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
    var zeroInvitesConcurrencyYaml = tempDir.resolve("zero-invites-concurrency.yaml");
    Files.writeString(
        zeroInvitesConcurrencyYaml,
        """
        tayt:
          studios:
            invites:
              max-concurrency: 0
        """,
        StandardCharsets.UTF_8);
    var zeroInspectConcurrencyYaml = tempDir.resolve("zero-inspect-concurrency.yaml");
    Files.writeString(
        zeroInspectConcurrencyYaml,
        """
        tayt:
          studios:
            invites:
              inspect:
                max-concurrency: 0
        """,
        StandardCharsets.UTF_8);

    assertStartupFailsWithYaml(zeroConcurrencyYaml);
    assertStartupFailsWithYaml(zeroCreateConcurrencyYaml);
    assertStartupFailsWithYaml(zeroInvitesConcurrencyYaml);
    assertStartupFailsWithYaml(zeroInspectConcurrencyYaml);
  }

  @Test
  void serverStartup_excessiveStudioConcurrencyCeilings_failsClosed() {
    assertStartupFailsWithIllegalState(
        "tayt.studios.max-concurrency (10) must be at least 1 and strictly less than"
            + " tayt.database.user.max-pool-size (10)",
        "--tayt.studios.max-concurrency=10");
    assertStartupFailsWithIllegalState(
        "tayt.studios.create.max-concurrency (4) must be at least 1 and strictly less than"
            + " tayt.auth.admin.max-concurrency (4)",
        "--tayt.studios.create.max-concurrency=4");
    assertStartupFailsWithIllegalState(
        "tayt.studios.invites.max-concurrency (4) must be at least 1 and strictly less than"
            + " tayt.auth.admin.max-concurrency (4)",
        "--tayt.studios.invites.max-concurrency=4");
    assertStartupFailsWithIllegalState(
        "tayt.studios.invites.inspect.max-concurrency (4) must be at least 1 and strictly less"
            + " than tayt.auth.admin.max-concurrency (4)",
        "--tayt.studios.invites.inspect.max-concurrency=4");
    assertStartupFailsWithIllegalState(
        "Combined Studio admin sub-bulkhead concurrency ("
            + "tayt.studios.create.max-concurrency=2 + tayt.studios.invites.max-concurrency=1"
            + " + tayt.studios.invites.inspect.max-concurrency=1 = 4) must be strictly less than"
            + " tayt.auth.admin.max-concurrency (4)",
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
