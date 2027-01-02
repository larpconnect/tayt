package org.larpconnect.tayt.integration.cucumber;

import static com.google.common.collect.ImmutableSet.toImmutableSet;

import com.google.common.base.Splitter;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.jspecify.annotations.Nullable;
import org.slf4j.LoggerFactory;
import org.testcontainers.containers.ContainerState;

final class ComposeDatabaseSupport {
  static final String SUPERUSER_PASSWORD_ENV = "TAYT_DATABASE_SUPERUSER_PASSWORD";
  static final String MIGRATION_PASSWORD_ENV = "TAYT_DATABASE_MIGRATION_PASSWORD";
  static final String ADMIN_PASSWORD_ENV = "TAYT_DATABASE_ADMIN_PASSWORD";
  static final String USER_PASSWORD_ENV = "TAYT_DATABASE_USER_PASSWORD";
  static final ImmutableList<String> REQUIRED_PASSWORD_VARS =
      ImmutableList.of(
          SUPERUSER_PASSWORD_ENV, MIGRATION_PASSWORD_ENV, ADMIN_PASSWORD_ENV, USER_PASSWORD_ENV);
  static final String PSQL_TIMEOUT_OPTIONS = "-c statement_timeout=30000 -c lock_timeout=10000";

  private static final int PASSWORD_BYTES = 32;
  private static final long COMPOSE_CONFIG_TIMEOUT_SECONDS = 30;
  private static final String COMPOSE_FILE_NAME = "compose.yaml";
  private static final String COMPOSE_ERR_PREFIX = "tayt-compose-config-";
  private static final SecureRandom secureRandom = new SecureRandom();

  private ComposeDatabaseSupport() {}

  static String generateEphemeralPassword() {
    var bytes = new byte[PASSWORD_BYTES];
    secureRandom.nextBytes(bytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  static DatabaseCredentials generateCredentials() {
    return new DatabaseCredentials(
        generateEphemeralPassword(),
        generateEphemeralPassword(),
        generateEphemeralPassword(),
        generateEphemeralPassword());
  }

  static CommandOutcome runComposeConfigWithPasswordState(
      Path composeFile, String targetVar, @Nullable String overrideValue) {
    if (!REQUIRED_PASSWORD_VARS.contains(targetVar)) {
      throw new IllegalArgumentException(
          "Unknown Compose database password variable: " + targetVar);
    }
    return runComposeConfig(
        composeFile,
        environment -> configurePasswordEnvironment(environment, targetVar, overrideValue));
  }

  static CommandOutcome runComposeConfig(
      Path composeFile, Consumer<Map<String, String>> environmentConfigurer) {
    var composeDirectory = requireComposeDirectory(composeFile);
    @Nullable Path stderrFile = null;
    try {
      stderrFile = Files.createTempFile(COMPOSE_ERR_PREFIX, ".err");
      var builder = createComposeConfigProcessBuilder(composeDirectory, stderrFile);
      environmentConfigurer.accept(builder.environment());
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

  private static ProcessBuilder createComposeConfigProcessBuilder(
      Path composeDirectory, Path stderrFile) {
    var builder =
        new ProcessBuilder(
            "docker", "compose", "-f", COMPOSE_FILE_NAME, "--env-file", "/dev/null", "config");
    builder.directory(composeDirectory.toFile());
    builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
    builder.redirectError(stderrFile.toFile());
    return builder;
  }

  private static Path requireComposeDirectory(Path composeFile) {
    var normalized = composeFile.toAbsolutePath().normalize();
    @Nullable Path fileName = normalized.getFileName();
    @Nullable Path parent = normalized.getParent();
    if (parent == null
        || fileName == null
        || !COMPOSE_FILE_NAME.equals(fileName.toString())
        || !Files.isRegularFile(normalized)) {
      throw new IllegalArgumentException(
          "Expected regular " + COMPOSE_FILE_NAME + " file: " + composeFile);
    }
    return parent;
  }

  private static void configurePasswordEnvironment(
      Map<String, String> environment, String targetVar, @Nullable String overrideValue) {
    for (var variableName : REQUIRED_PASSWORD_VARS) {
      if (variableName.equals(targetVar)) {
        if (overrideValue == null) {
          environment.remove(variableName);
        } else {
          environment.put(variableName, overrideValue);
        }
      } else {
        environment.put(variableName, generateEphemeralPassword());
      }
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

  static ImmutableSet<String> readProcessEnvironmentNames(ContainerState container) {
    try {
      var result =
          container.execInContainer(
              "/bin/sh", "-c", "tr '\\0' '\\n' < /proc/1/environ | cut -d= -f1");
      if (result.getExitCode() != 0) {
        throw new IllegalStateException(
            "Reading PID 1 environment variable names failed (exit="
                + result.getExitCode()
                + ", stderr='"
                + result.getStderr()
                + "')");
      }
      return Splitter.on('\n')
          .omitEmptyStrings()
          .trimResults()
          .splitToStream(result.getStdout())
          .collect(toImmutableSet());
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted reading PID 1 environment variable names", ex);
    } catch (IOException ex) {
      throw new IllegalStateException("Failed reading PID 1 environment variable names", ex);
    }
  }

  static String queryDatabaseScalar(
      ContainerState databaseContainer,
      String databaseUser,
      String databaseName,
      String password,
      String sql) {
    var outcome = execPsql(databaseContainer, databaseUser, databaseName, password, sql);
    if (outcome.exitCode() != 0) {
      throw new IllegalStateException(
          "Database query '"
              + sql
              + "' failed (exit="
              + outcome.exitCode()
              + ", stdout='"
              + outcome.stdout()
              + "', stderr='"
              + outcome.stderr()
              + "')");
    }
    return outcome.stdout().trim();
  }

  static PsqlOutcome execPsql(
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
              "PGOPTIONS=" + PSQL_TIMEOUT_OPTIONS,
              "psql",
              "-v",
              "ON_ERROR_STOP=1",
              "-h",
              "127.0.0.1",
              "-U",
              databaseUser,
              "-d",
              databaseName,
              "-tAc",
              sql);
      return new PsqlOutcome(result.getExitCode(), result.getStdout(), result.getStderr());
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted executing psql inside database container", ex);
    } catch (IOException ex) {
      throw new IllegalStateException("Failed executing psql inside database container", ex);
    }
  }

  record DatabaseCredentials(
      String superuserPassword,
      String migrationPassword,
      String adminPassword,
      String userPassword) {
    @Override
    public String toString() {
      return "DatabaseCredentials["
          + "superuserPassword=[REDACTED]"
          + ", migrationPassword=[REDACTED]"
          + ", adminPassword=[REDACTED]"
          + ", userPassword=[REDACTED]"
          + "]";
    }
  }

  record CommandOutcome(int exitCode, String stderr) {}

  record PsqlOutcome(int exitCode, String stdout, String stderr) {}
}
