package org.larpconnect.tayt.integration.cucumber;

import static com.google.common.base.Preconditions.checkState;

import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;
import com.google.errorprone.annotations.concurrent.GuardedBy;
import java.io.IOException;
import java.time.Duration;
import java.util.concurrent.locks.ReentrantLock;

final class ComposeStudioConfigSupport {

  static final String DEFAULT_BOOTSTRAP_ADMIN_EMAIL = "ops@example.org";
  static final String ADMIN_ONLY_MODE = "ADMIN_ONLY";
  static final String SELF_SERVE_MODE = "SELF_SERVE";
  static final int DEFAULT_MAX_OWNED_STUDIOS = 3;

  private static final String SERVER_YAML_PATH = "/etc/tayt/tayt.yaml";
  private static final Duration RESTART_TIMEOUT = Duration.ofSeconds(30);
  private static final StudioServerConfig DEFAULT_CONFIG =
      new StudioServerConfig(
          ADMIN_ONLY_MODE,
          DEFAULT_MAX_OWNED_STUDIOS,
          ImmutableList.of(DEFAULT_BOOTSTRAP_ADMIN_EMAIL));

  private static final ReentrantLock configLock = new ReentrantLock();

  @GuardedBy("configLock")
  private static StudioServerConfig activeConfig = DEFAULT_CONFIG;

  private ComposeStudioConfigSupport() {}

  static void ensureConfig(ServingStackFixture fixture, StudioServerConfig desiredConfig) {
    configLock.lock();
    try {
      if (activeConfig.equals(desiredConfig)) {
        return;
      }
      writeAndRestartServer(fixture, desiredConfig);
      activeConfig = desiredConfig;
    } finally {
      configLock.unlock();
    }
  }

  static void restartServerKeepingActiveConfig(ServingStackFixture fixture) {
    configLock.lock();
    try {
      restartAndAwaitHealthy(fixture);
    } finally {
      configLock.unlock();
    }
  }

  static void restoreDefaultConfigIfModified(ServingStackFixture fixture) {
    ensureConfig(fixture, DEFAULT_CONFIG);
  }

  static StudioServerConfig adminOnlyConfig(String bootstrapEmail) {
    return new StudioServerConfig(
        ADMIN_ONLY_MODE, DEFAULT_MAX_OWNED_STUDIOS, ImmutableList.of(bootstrapEmail));
  }

  static StudioServerConfig selfServeConfig(int maxOwnedStudiosPerUser) {
    return new StudioServerConfig(
        SELF_SERVE_MODE, maxOwnedStudiosPerUser, ImmutableList.of(DEFAULT_BOOTSTRAP_ADMIN_EMAIL));
  }

  private static void writeAndRestartServer(
      ServingStackFixture fixture, StudioServerConfig config) {
    var yamlContent = renderServerYaml(fixture.oidcStubClient().clientId(), config);
    writeServerYaml(fixture, yamlContent);
    restartAndAwaitHealthy(fixture);
  }

  private static void restartAndAwaitHealthy(ServingStackFixture fixture) {
    fixture.stopServerContainer();
    fixture.startServerContainer();
    fixture.awaitHealthzStatus(200, RESTART_TIMEOUT);
  }

  private static void writeServerYaml(ServingStackFixture fixture, String yamlContent) {
    try {
      var result =
          fixture
              .serverContainer()
              .execInContainer(
                  "/bin/sh", "-c", "printf '%s' \"$1\" > " + SERVER_YAML_PATH, "sh", yamlContent);
      checkState(
          result.getExitCode() == 0,
          "Writing %s failed (exit=%s, stdout='%s', stderr='%s')",
          SERVER_YAML_PATH,
          result.getExitCode(),
          result.getStdout(),
          result.getStderr());
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted writing " + SERVER_YAML_PATH, ex);
    } catch (IOException ex) {
      throw new IllegalStateException("Failed writing " + SERVER_YAML_PATH, ex);
    }
  }

  static String renderServerYaml(String oidcClientId, StudioServerConfig config) {
    var yaml = new StringBuilder();
    yaml.append("tayt:\n");
    yaml.append("  public-base-url: \"").append(ComposeOidcStubSupport.HAPROXY_PUBLIC_BASE_URL);
    yaml.append("\"\n");
    yaml.append("  auth:\n");
    yaml.append("    google:\n");
    yaml.append("      client-id: \"").append(escapeDoubleQuotedYaml(oidcClientId)).append("\"\n");
    yaml.append("      issuer-uri: \"").append(ComposeOidcStubSupport.OIDC_STUB_ISSUER_URI);
    yaml.append("\"\n");
    yaml.append("  admin:\n");
    appendBootstrapEmails(yaml, config.bootstrapEmails());
    yaml.append("  studios:\n");
    yaml.append("    registration:\n");
    yaml.append("      mode: ").append(config.registrationMode()).append("\n");
    yaml.append("      max-owned-studios-per-user: ")
        .append(config.maxOwnedStudiosPerUser())
        .append("\n");
    return yaml.toString();
  }

  private static void appendBootstrapEmails(
      StringBuilder yaml, ImmutableList<String> bootstrapEmails) {
    if (bootstrapEmails.isEmpty()) {
      yaml.append("    bootstrap-emails: []\n");
      return;
    }
    yaml.append("    bootstrap-emails:\n");
    for (var email : bootstrapEmails) {
      yaml.append("      - \"").append(escapeDoubleQuotedYaml(email)).append("\"\n");
    }
  }

  private static String escapeDoubleQuotedYaml(String value) {
    return value
        .replace("\\", "\\\\")
        .replace("\"", "\\\"")
        .replace("\n", "\\n")
        .replace("\r", "\\r");
  }

  @Immutable
  record StudioServerConfig(
      String registrationMode, int maxOwnedStudiosPerUser, ImmutableList<String> bootstrapEmails) {}
}
