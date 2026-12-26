package org.larpconnect.tayt.integration.cucumber;

import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testcontainers.containers.ComposeContainer;
import org.testcontainers.containers.output.Slf4jLogConsumer;
import org.testcontainers.containers.wait.strategy.Wait;

final class ComposeOidcStubSupport {

  static final String OIDC_STUB_SERVICE = "oidc-stub";
  static final int OIDC_STUB_PORT = 9000;
  static final String OIDC_STUB_ISSUER_URI = "http://oidc-stub:9000";
  static final String HAPROXY_PUBLIC_BASE_URL = "http://haproxy:8080";

  private static final String GOOGLE_CLIENT_ID_ENV = "TAYT_AUTH_GOOGLE_CLIENT_ID";
  private static final String GOOGLE_CLIENT_SECRET_ENV = "TAYT_AUTH_GOOGLE_CLIENT_SECRET";
  private static final String GOOGLE_ISSUER_URI_ENV = "TAYT_AUTH_GOOGLE_ISSUER_URI";
  private static final String PUBLIC_BASE_URL_ENV = "TAYT_PUBLIC_BASE_URL";
  private static final ImmutableList<String> OPTIONAL_AUTH_ENV_VARS =
      ImmutableList.of(
          GOOGLE_CLIENT_ID_ENV,
          GOOGLE_CLIENT_SECRET_ENV,
          GOOGLE_ISSUER_URI_ENV,
          PUBLIC_BASE_URL_ENV);
  private static final String OIDC_OVERRIDE_RELATIVE_PATH =
      "integration/src/test/resources/oidc/compose.oidc-stub.yaml";
  private static final long COMPOSE_CONFIG_TIMEOUT_SECONDS = 30;
  private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(5);
  private static final Duration REQUEST_TIMEOUT = Duration.ofSeconds(10);

  private ComposeOidcStubSupport() {}

  static OidcCredentials generateCredentials() {
    var suffix = ComposeDatabaseSupport.generateEphemeralPassword();
    var secret = ComposeDatabaseSupport.generateEphemeralPassword();
    return new OidcCredentials("tayt-stub-client-" + suffix, secret);
  }

  static Path resolveOidcOverrideFile(Path composeFile) {
    @Nullable Path repoRoot = composeFile.getParent();
    if (repoRoot == null) {
      throw new IllegalStateException("Compose file has no parent directory: " + composeFile);
    }
    var overrideFile = repoRoot.resolve(OIDC_OVERRIDE_RELATIVE_PATH).toAbsolutePath().normalize();
    if (!Files.isRegularFile(overrideFile)) {
      throw new IllegalStateException("OIDC Compose override file not found: " + overrideFile);
    }
    return overrideFile;
  }

  static ComposeContainer buildComposeContainer(
      Path composeFile,
      Logger startupLogger,
      ComposeDatabaseSupport.DatabaseCredentials databaseCredentials,
      OidcCredentials oidcCredentials,
      Duration startupTimeout) {
    var overrideFile = resolveOidcOverrideFile(composeFile);
    var container =
        new ComposeContainer(composeFile.toFile(), overrideFile.toFile())
            .withBuild(true)
            .withRemoveVolumes(true)
            .withEnv("TAYT_HTTP_PORT", "0")
            .withEnv(
                ComposeDatabaseSupport.SUPERUSER_PASSWORD_ENV,
                databaseCredentials.superuserPassword())
            .withEnv(
                ComposeDatabaseSupport.MIGRATION_PASSWORD_ENV,
                databaseCredentials.migrationPassword())
            .withEnv(ComposeDatabaseSupport.ADMIN_PASSWORD_ENV, databaseCredentials.adminPassword())
            .withEnv(ComposeDatabaseSupport.USER_PASSWORD_ENV, databaseCredentials.userPassword())
            .withEnv(GOOGLE_CLIENT_ID_ENV, oidcCredentials.clientId())
            .withEnv(GOOGLE_CLIENT_SECRET_ENV, oidcCredentials.clientSecret())
            .withEnv(GOOGLE_ISSUER_URI_ENV, OIDC_STUB_ISSUER_URI)
            .withEnv(PUBLIC_BASE_URL_ENV, HAPROXY_PUBLIC_BASE_URL)
            .withLogConsumer("haproxy", new Slf4jLogConsumer(startupLogger).withPrefix("haproxy"))
            .withLogConsumer("frontend", new Slf4jLogConsumer(startupLogger).withPrefix("frontend"))
            .withLogConsumer("server", new Slf4jLogConsumer(startupLogger).withPrefix("server"))
            .withLogConsumer("database", new Slf4jLogConsumer(startupLogger).withPrefix("database"))
            .withLogConsumer(
                OIDC_STUB_SERVICE,
                new Slf4jLogConsumer(startupLogger).withPrefix(OIDC_STUB_SERVICE))
            .withExposedService(
                "haproxy",
                8080,
                Wait.forHttp("/healthz").forStatusCode(200).withStartupTimeout(startupTimeout))
            .withExposedService(
                OIDC_STUB_SERVICE,
                OIDC_STUB_PORT,
                Wait.forHttp("/.well-known/openid-configuration")
                    .forStatusCode(200)
                    .withStartupTimeout(startupTimeout));
    container = forwardEnvIfPresent(container, "EXTRA_CA_CERT_PEM");
    return forwardEnvIfPresent(container, "MAVEN_CENTRAL_MIRROR_URL");
  }

  static ComposeDatabaseSupport.CommandOutcome runComposeConfigWithoutOidcCredentials(
      Path composeFile) {
    @Nullable Path stderrFile = null;
    try {
      stderrFile = Files.createTempFile("tayt-compose-no-oidc-", ".err");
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
      configureDatabaseOnlyEnvironment(builder.environment());
      var process = builder.start();
      if (!process.waitFor(COMPOSE_CONFIG_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
        process.destroyForcibly();
        throw new IllegalStateException(
            "Timed out running docker compose config after "
                + COMPOSE_CONFIG_TIMEOUT_SECONDS
                + "s");
      }
      var stderr = Files.readString(stderrFile, StandardCharsets.UTF_8);
      return new ComposeDatabaseSupport.CommandOutcome(process.exitValue(), stderr);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while running docker compose config", ex);
    } catch (IOException ex) {
      throw new IllegalStateException("Failed to execute docker compose config", ex);
    } finally {
      deleteTempFileQuietly(stderrFile);
    }
  }

  private static void configureDatabaseOnlyEnvironment(Map<String, String> environment) {
    for (var passwordVar : ComposeDatabaseSupport.REQUIRED_PASSWORD_VARS) {
      environment.put(passwordVar, ComposeDatabaseSupport.generateEphemeralPassword());
    }
    for (var optionalAuthVar : OPTIONAL_AUTH_ENV_VARS) {
      environment.remove(optionalAuthVar);
    }
  }

  private static ComposeContainer forwardEnvIfPresent(
      ComposeContainer container, String variableName) {
    @Nullable String value = System.getenv(variableName);
    return value != null && !value.isBlank() ? container.withEnv(variableName, value) : container;
  }

  private static void deleteTempFileQuietly(@Nullable Path tempFile) {
    if (tempFile == null) {
      return;
    }
    try {
      Files.deleteIfExists(tempFile);
    } catch (IOException ex) {
      LoggerFactory.getLogger(ComposeOidcStubSupport.class)
          .warn("Failed to clean up temporary file {}", tempFile, ex);
    }
  }

  static final class OidcStubClient implements AutoCloseable {

    private final HttpClient httpClient;
    private final String baseUrl;

    private OidcStubClient(HttpClient httpClient, String baseUrl) {
      this.httpClient = httpClient;
      this.baseUrl = baseUrl;
    }

    static OidcStubClient forEndpoint(String host, int port) {
      var httpClient =
          HttpClient.newBuilder()
              .version(HttpClient.Version.HTTP_1_1)
              .connectTimeout(CONNECT_TIMEOUT)
              .followRedirects(HttpClient.Redirect.NEVER)
              .build();
      return create(httpClient, "http://" + host + ":" + port);
    }

    private static OidcStubClient create(HttpClient httpClient, String baseUrl) {
      return new OidcStubClient(httpClient, baseUrl);
    }

    void selectPersona(OidcPersona persona) {
      var form =
          "sub="
              + encode(persona.subject())
              + "&email="
              + encode(persona.email())
              + "&name="
              + encode(persona.displayName())
              + "&email_verified="
              + persona.emailVerified()
              + "&tamper_nonce="
              + persona.tamperNonce()
              + "&token_http_status="
              + persona.tokenHttpStatus();
      postForm("/__test/persona", form);
    }

    URI followAuthorize(URI authorizeUri) {
      var rawUri = authorizeUri.toString();
      if (!rawUri.startsWith(OIDC_STUB_ISSUER_URI + "/authorize?")) {
        throw new IllegalArgumentException(
            "Expected authorize URI targeting " + OIDC_STUB_ISSUER_URI + " but got: " + rawUri);
      }
      var targetUri =
          URI.create(baseUrl + authorizeUri.getRawPath() + "?" + authorizeUri.getRawQuery());
      var request = HttpRequest.newBuilder().uri(targetUri).timeout(REQUEST_TIMEOUT).GET().build();
      try {
        var response =
            httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() != 302) {
          throw new IllegalStateException(
              "OIDC stub /authorize returned HTTP "
                  + response.statusCode()
                  + ": "
                  + response.body());
        }
        var location =
            response
                .headers()
                .firstValue("location")
                .orElseThrow(() ->
                    new IllegalStateException(
                        "OIDC stub /authorize 302 response missing Location header"));
        return URI.create(location);
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException("Interrupted calling OIDC stub /authorize", ex);
      } catch (IOException ex) {
        throw new IllegalStateException("Failed calling OIDC stub /authorize", ex);
      }
    }

    void reset() {
      postForm("/__test/reset", "");
    }

    private void postForm(String path, String formBody) {
      var request =
          HttpRequest.newBuilder()
              .uri(URI.create(baseUrl + path))
              .timeout(REQUEST_TIMEOUT)
              .header("Content-Type", "application/x-www-form-urlencoded")
              .POST(HttpRequest.BodyPublishers.ofString(formBody, StandardCharsets.UTF_8))
              .build();
      try {
        var response =
            httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() != 200) {
          throw new IllegalStateException(
              "OIDC stub control endpoint "
                  + path
                  + " returned HTTP "
                  + response.statusCode()
                  + ": "
                  + response.body());
        }
      } catch (InterruptedException ex) {
        Thread.currentThread().interrupt();
        throw new IllegalStateException("Interrupted calling OIDC stub " + path, ex);
      } catch (IOException ex) {
        throw new IllegalStateException("Failed calling OIDC stub " + path, ex);
      }
    }

    private static String encode(String value) {
      return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    @Override
    public void close() {
      httpClient.close();
    }
  }

  @Immutable
  record OidcCredentials(String clientId, String clientSecret) {
    @Override
    public String toString() {
      return "OidcCredentials[clientId=" + clientId + ", clientSecret=[REDACTED]]";
    }
  }

  @Immutable
  record OidcPersona(
      String subject,
      String email,
      String displayName,
      boolean emailVerified,
      boolean tamperNonce,
      int tokenHttpStatus) {

    OidcPersona(
        String subject,
        String email,
        String displayName,
        boolean emailVerified,
        boolean tamperNonce) {
      this(subject, email, displayName, emailVerified, tamperNonce, 200);
    }
  }
}
