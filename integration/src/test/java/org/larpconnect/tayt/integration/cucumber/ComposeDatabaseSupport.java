package org.larpconnect.tayt.integration.cucumber;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.slf4j.LoggerFactory;
import org.testcontainers.containers.ContainerState;

final class ComposeDatabaseSupport {
  private static final int PASSWORD_BYTES = 32;
  private static final long COMPOSE_CONFIG_TIMEOUT_SECONDS = 30;
  private static final SecureRandom SECURE_RANDOM = new SecureRandom();

  private ComposeDatabaseSupport() {}

  static String generateEphemeralPassword() {
    var bytes = new byte[PASSWORD_BYTES];
    SECURE_RANDOM.nextBytes(bytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  static CommandOutcome runComposeConfigWithoutPassword(
      Path composeFile, @Nullable String emptyOverride) {
    @Nullable Path stderrFile = null;
    try {
      stderrFile = Files.createTempFile("tayt-compose-config-", ".err");
      var builder =
          new ProcessBuilder(
              "docker",
              "compose",
              "-f",
              composeFile.toString(),
              "--env-file",
              "/dev/null",
              "config");
      builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
      builder.redirectError(stderrFile.toFile());
      if (emptyOverride == null) {
        builder.environment().remove("TAYT_DATABASE_PASSWORD");
      } else {
        builder.environment().put("TAYT_DATABASE_PASSWORD", emptyOverride);
      }
      var process = builder.start();
      if (!process.waitFor(COMPOSE_CONFIG_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
        process.destroyForcibly();
        throw new IllegalStateException(
            "Timed out running docker compose config after "
                + COMPOSE_CONFIG_TIMEOUT_SECONDS
                + "s");
      }
      var stderr = Files.readString(stderrFile, StandardCharsets.UTF_8);
      return new CommandOutcome(process.exitValue(), stderr);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while running docker compose config", ex);
    } catch (IOException ex) {
      throw new IllegalStateException("Failed to execute docker compose config", ex);
    } finally {
      deleteTempFileQuietly(stderrFile);
    }
  }

  private static void deleteTempFileQuietly(@Nullable Path tempFile) {
    if (tempFile == null) {
      return;
    }
    try {
      Files.deleteIfExists(tempFile);
    } catch (IOException ex) {
      // Best-effort cleanup inside finally so primary failures are never masked.
      LoggerFactory.getLogger(ComposeDatabaseSupport.class)
          .warn("Failed to clean up temporary file {}", tempFile, ex);
    }
  }

  static String queryDatabaseScalar(
      ContainerState databaseContainer,
      String databaseUser,
      String databaseName,
      String password,
      String sql) {
    try {
      var result =
          databaseContainer.execInContainer(
              "env",
              "PGPASSWORD=" + password,
              "psql",
              "-h",
              "127.0.0.1",
              "-U",
              databaseUser,
              "-d",
              databaseName,
              "-tAc",
              sql);
      if (result.getExitCode() != 0) {
        throw new IllegalStateException(
            "Database query '"
                + sql
                + "' failed (exit="
                + result.getExitCode()
                + ", stdout='"
                + result.getStdout()
                + "', stderr='"
                + result.getStderr()
                + "')");
      }
      return result.getStdout().trim();
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted executing psql inside database container", ex);
    } catch (IOException ex) {
      throw new IllegalStateException("Failed executing psql inside database container", ex);
    }
  }

  record CommandOutcome(int exitCode, String stderr) {}
}
