package org.larpconnect.tayt.integration.cucumber;

import com.github.dockerjava.api.command.InspectContainerResponse;
import com.github.dockerjava.api.exception.NotModifiedException;
import com.github.dockerjava.api.model.Ports;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import com.google.common.collect.ImmutableSet;
import com.google.errorprone.annotations.concurrent.GuardedBy;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.test.openapi.OpenApiContractValidator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testcontainers.containers.ComposeContainer;
import org.testcontainers.containers.Container;
import org.testcontainers.containers.ContainerState;

final class ServingStackFixture implements AutoCloseable {

  static final String DATABASE_NAME = "tayt";
  static final String DATABASE_ADMIN = "tayt_admin";
  static final String DATABASE_USER = "tayt_user";

  private static final String HAPROXY_SERVICE = "haproxy";
  private static final String FRONTEND_SERVICE = "frontend";
  private static final String SERVER_SERVICE = "server";
  private static final String DATABASE_SERVICE = "database";
  private static final int HAPROXY_PORT = 8080;
  private static final String DRAIN_FILE_PATH = "/tmp/tayt-drain";
  private static final Duration STARTUP_TIMEOUT = Duration.ofMinutes(2);
  private static final Duration CONTAINER_STATE_TIMEOUT = Duration.ofSeconds(15);
  private static final Duration RECOVERY_TIMEOUT = Duration.ofSeconds(30);
  private static final Duration POLL_INTERVAL = Duration.ofMillis(200);
  private static final Pattern HTTP_STATUS_LINE_PATTERN =
      Pattern.compile("HTTP/1\\.[01]\\s+(\\d{3})");
  private static final Pattern INTERNAL_PATH_PATTERN = Pattern.compile("^/[A-Za-z0-9._/-]*$");

  private static final ReentrantLock lifecycleLock = new ReentrantLock();

  @GuardedBy("lifecycleLock")
  private static @Nullable ServingStackFixture activeFixture;

  @GuardedBy("lifecycleLock")
  private static boolean shutdownHookRegistered;

  private final Logger logger = LoggerFactory.getLogger(getClass());
  private final ComposeContainer composeContainer;
  private final ServingStackClient client;
  private final ComposeOidcStubSupport.OidcStubClient oidcStubClient;
  private final ComposeDatabaseSupport.DatabaseCredentials databaseCredentials;

  private ServingStackFixture(
      ComposeContainer composeContainer,
      ServingStackClient client,
      ComposeOidcStubSupport.OidcStubClient oidcStubClient,
      ComposeDatabaseSupport.DatabaseCredentials databaseCredentials) {
    this.composeContainer = composeContainer;
    this.client = client;
    this.oidcStubClient = oidcStubClient;
    this.databaseCredentials = databaseCredentials;
  }

  private static ServingStackFixture create(
      ComposeContainer composeContainer,
      ServingStackClient client,
      ComposeOidcStubSupport.OidcStubClient oidcStubClient,
      ComposeDatabaseSupport.DatabaseCredentials databaseCredentials) {
    return new ServingStackFixture(composeContainer, client, oidcStubClient, databaseCredentials);
  }

  static ServingStackFixture acquire() {
    lifecycleLock.lock();
    try {
      if (activeFixture == null) {
        activeFixture = startNewFixture();
        registerShutdownHookIfNeeded();
      }
      return activeFixture;
    } finally {
      lifecycleLock.unlock();
    }
  }

  static boolean isStarted() {
    lifecycleLock.lock();
    try {
      return activeFixture != null;
    } finally {
      lifecycleLock.unlock();
    }
  }

  static void shutdownIfStarted() {
    @Nullable ServingStackFixture toClose;
    lifecycleLock.lock();
    try {
      toClose = activeFixture;
      activeFixture = null;
    } finally {
      lifecycleLock.unlock();
    }
    if (toClose != null) {
      toClose.close();
    }
  }

  HttpProbeResponse sendRequest(String method, String path) {
    return client.send(method, path);
  }

  HttpProbeResponse sendRequestWithHeaders(
      String method, String path, ImmutableMap<String, String> headers) {
    return client.sendWithHeaders(method, path, headers);
  }

  HttpProbeResponse sendJsonRequest(
      String method, String path, String jsonBody, ImmutableMap<String, String> headers) {
    return client.sendWithJsonBody(method, path, jsonBody, headers);
  }

  ImmutableList<HttpProbeResponse> sendConcurrentGets(String path, int requestCount) {
    return client.sendConcurrentGets(path, requestCount);
  }

  void selectOidcPersona(ComposeOidcStubSupport.OidcPersona persona) {
    oidcStubClient.selectPersona(persona);
  }

  void resetOidcStub() {
    oidcStubClient.reset();
  }

  ServingStackClient httpClient() {
    return client;
  }

  ComposeOidcStubSupport.OidcStubClient oidcStubClient() {
    return oidcStubClient;
  }

  void createDrainFile() {
    var result = execInServer("touch", DRAIN_FILE_PATH);
    assertZeroExit(result, "create drain file " + DRAIN_FILE_PATH);
  }

  void removeDrainFile() {
    var result = execInServer("rm", "-f", DRAIN_FILE_PATH);
    assertZeroExit(result, "remove drain file " + DRAIN_FILE_PATH);
  }

  void stopServerContainer() {
    stopContainer(SERVER_SERVICE);
  }

  void startServerContainer() {
    startContainer(SERVER_SERVICE);
  }

  void stopDatabaseContainer() {
    stopContainer(DATABASE_SERVICE);
  }

  void startDatabaseContainer() {
    startContainer(DATABASE_SERVICE);
  }

  int queryPostgresVersionNumber() {
    var version =
        ComposeDatabaseSupport.queryDatabaseScalar(
            requireServiceContainer(DATABASE_SERVICE),
            DATABASE_USER,
            DATABASE_NAME,
            databaseCredentials.userPassword(),
            "SHOW server_version_num;");
    return Integer.parseInt(version);
  }

  String queryPostgisVersion() {
    return ComposeDatabaseSupport.queryDatabaseScalar(
        requireServiceContainer(DATABASE_SERVICE),
        DATABASE_USER,
        DATABASE_NAME,
        databaseCredentials.userPassword(),
        "SELECT PostGIS_Version();");
  }

  ImmutableSet<String> readServerProcessEnvironmentNames() {
    return ComposeDatabaseSupport.readProcessEnvironmentNames(serverContainer());
  }

  ContainerState databaseContainer() {
    return requireServiceContainer(DATABASE_SERVICE);
  }

  ComposeDatabaseSupport.DatabaseCredentials databaseCredentials() {
    return databaseCredentials;
  }

  private void stopContainer(String serviceName) {
    if (!isContainerRunning(serviceName)) {
      return;
    }
    var container = requireServiceContainer(serviceName);
    var dockerClient = container.getDockerClient();
    try {
      dockerClient.stopContainerCmd(container.getContainerId()).withTimeout(5).exec();
    } catch (NotModifiedException ex) {
      logger.debug(
          "{} container {} was already stopped", serviceName, container.getContainerId(), ex);
    }
    awaitContainerRunningState(serviceName, false);
  }

  private void startContainer(String serviceName) {
    if (isContainerRunning(serviceName)) {
      return;
    }
    var container = requireServiceContainer(serviceName);
    var dockerClient = container.getDockerClient();
    try {
      dockerClient.startContainerCmd(container.getContainerId()).exec();
    } catch (NotModifiedException ex) {
      logger.debug(
          "{} container {} was already running", serviceName, container.getContainerId(), ex);
    }
    awaitContainerRunningState(serviceName, true);
  }

  private boolean isContainerRunning(String serviceName) {
    var container = requireServiceContainer(serviceName);
    var inspection =
        container.getDockerClient().inspectContainerCmd(container.getContainerId()).exec();
    InspectContainerResponse.@Nullable ContainerState state = inspection.getState();
    return state != null && Boolean.TRUE.equals(state.getRunning());
  }

  ImmutableSet<Integer> publishedHostPortsForService(String serviceName) {
    var container = requireServiceContainer(serviceName);
    var inspection =
        container.getDockerClient().inspectContainerCmd(container.getContainerId()).exec();
    var networkSettings = inspection.getNetworkSettings();
    var ports = networkSettings != null ? networkSettings.getPorts() : null;
    var bindings = ports != null ? ports.getBindings() : null;
    if (bindings == null) {
      return ImmutableSet.of();
    }
    var publishedPorts = ImmutableSet.<Integer>builder();
    for (var entry : bindings.entrySet()) {
      if (hasPublishedBinding(entry.getValue())) {
        publishedPorts.add(entry.getKey().getPort());
      }
    }
    return publishedPorts.build();
  }

  int probeServerInternalHttpStatus(int port, String path) {
    if (port <= 0 || !INTERNAL_PATH_PATTERN.matcher(path).matches()) {
      throw new IllegalArgumentException(
          "Invalid internal probe target port=" + port + ", path=" + path);
    }
    var command =
        "exec 3<>/dev/tcp/127.0.0.1/"
            + port
            + " && printf 'GET "
            + path
            + " HTTP/1.1\\r\\nHost: localhost\\r\\nConnection: close\\r\\n\\r\\n' >&3"
            + " && head -n 1 <&3";
    var result = execInServer("/bin/bash", "-c", command);
    assertZeroExit(result, "probe internal endpoint 127.0.0.1:" + port + path);
    var matcher = HTTP_STATUS_LINE_PATTERN.matcher(result.getStdout());
    if (!matcher.find()) {
      throw new IllegalStateException(
          String.format(
              "Unexpected internal HTTP status line from 127.0.0.1:%d%s: stdout='%s', stderr='%s'",
              port, path, result.getStdout(), result.getStderr()));
    }
    @Nullable String codeText = matcher.group(1);
    if (codeText == null) {
      throw new IllegalStateException("Missing HTTP status code in line: " + result.getStdout());
    }
    return Integer.parseInt(codeText);
  }

  HttpProbeResponse awaitHealthzStatus(int expectedStatus, Duration timeout) {
    return pollForStatus(
        "GET /healthz", () -> sendRequest("GET", "/healthz"), expectedStatus, timeout);
  }

  void restoreHealthyBaseline() {
    startDatabaseContainer();
    startServerContainer();
    removeDrainFile();
    verifyHealthyStatus(awaitHealthzStatus(200, RECOVERY_TIMEOUT));
  }

  @Override
  public void close() {
    try (client;
        oidcStubClient) {
      logger.info("Closing serving stack HTTP clients");
    } finally {
      logger.info("Stopping shared Compose serving stack");
      composeContainer.stop();
    }
  }

  private static HttpProbeResponse pollForStatus(
      String targetDescription,
      Supplier<HttpProbeResponse> probe,
      int expectedStatus,
      Duration timeout) {
    var deadline = Instant.now().plus(timeout);
    @Nullable HttpProbeResponse lastResponse = null;
    @Nullable RuntimeException lastError = null;
    while (Instant.now().isBefore(deadline)) {
      try {
        var response = probe.get();
        if (response.statusCode() == expectedStatus) {
          return response;
        }
        lastResponse = response;
        lastError = null;
      } catch (IllegalStateException ex) {
        lastError = ex;
      }
      sleepPollingInterval();
    }
    var diagnostics =
        lastResponse != null
            ? "last status=" + lastResponse.statusCode() + ", body=" + lastResponse.body()
            : "last error=" + (lastError != null ? lastError.getMessage() : "none");
    var prefix = "Timed out waiting for " + targetDescription + " status " + expectedStatus;
    var message = prefix + " (" + diagnostics + ")";
    if (lastResponse == null && lastError != null) {
      throw new AssertionError(message, lastError);
    }
    throw new AssertionError(message);
  }

  private static void verifyHealthyStatus(HttpProbeResponse response) {
    var status = OpenApiContractValidator.extractJsonStringField(response.body(), "status");
    if (!Optional.of("UP").equals(status)) {
      throw new IllegalStateException(
          "Serving stack failed to return UP after baseline restoration: " + response.body());
    }
  }

  private Container.ExecResult execInServer(String... command) {
    var server = requireServiceContainer(SERVER_SERVICE);
    try {
      return server.execInContainer(command);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted executing command inside server container", ex);
    } catch (IOException ex) {
      throw new IllegalStateException("Failed executing command inside server container", ex);
    }
  }

  private ContainerState requireServiceContainer(String serviceName) {
    return composeContainer
        .getContainerByServiceName(serviceName)
        .orElseThrow(
            () -> new IllegalStateException("Compose service container not found: " + serviceName));
  }

  private void awaitContainerRunningState(String serviceName, boolean expectedRunning) {
    var deadline = Instant.now().plus(CONTAINER_STATE_TIMEOUT);
    while (Instant.now().isBefore(deadline)) {
      if (isContainerRunning(serviceName) == expectedRunning) {
        return;
      }
      sleepPollingInterval();
    }
    throw new AssertionError(
        "Timed out waiting for " + serviceName + " container running state=" + expectedRunning);
  }

  private static boolean hasPublishedBinding(Ports.Binding @Nullable [] bindingArray) {
    if (bindingArray == null) {
      return false;
    }
    for (Ports.@Nullable Binding binding : bindingArray) {
      if (binding != null) {
        @Nullable String hostPort = binding.getHostPortSpec();
        if (hostPort != null && !hostPort.isBlank()) {
          return true;
        }
      }
    }
    return false;
  }

  private static void assertZeroExit(Container.ExecResult result, String actionDescription) {
    if (result.getExitCode() != 0) {
      throw new IllegalStateException(
          String.format(
              "Failed to %s (exit=%d, stdout='%s', stderr='%s')",
              actionDescription, result.getExitCode(), result.getStdout(), result.getStderr()));
    }
  }

  private static void sleepPollingInterval() {
    try {
      Thread.sleep(POLL_INTERVAL);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while polling serving stack state", ex);
    }
  }

  ContainerState haproxyContainer() {
    return requireServiceContainer(HAPROXY_SERVICE);
  }

  ContainerState frontendContainer() {
    return requireServiceContainer(FRONTEND_SERVICE);
  }

  ContainerState serverContainer() {
    return requireServiceContainer(SERVER_SERVICE);
  }

  private static ServingStackFixture startNewFixture() {
    var composeFile = resolveComposeFile();
    var databaseCredentials = ComposeDatabaseSupport.generateCredentials();
    var oidcCredentials = ComposeOidcStubSupport.generateCredentials();
    var startupLogger = LoggerFactory.getLogger(ServingStackFixture.class);
    var container =
        ComposeOidcStubSupport.buildComposeContainer(
            composeFile, startupLogger, databaseCredentials, oidcCredentials, STARTUP_TIMEOUT);
    try {
      container.start();
      var host = container.getServiceHost(HAPROXY_SERVICE, HAPROXY_PORT);
      var port = container.getServicePort(HAPROXY_SERVICE, HAPROXY_PORT);
      var stackClient = ServingStackClient.forEndpoint(host, port);
      var oidcHost =
          container.getServiceHost(
              ComposeOidcStubSupport.OIDC_STUB_SERVICE, ComposeOidcStubSupport.OIDC_STUB_PORT);
      var oidcPort =
          container.getServicePort(
              ComposeOidcStubSupport.OIDC_STUB_SERVICE, ComposeOidcStubSupport.OIDC_STUB_PORT);
      var stubClient =
          ComposeOidcStubSupport.OidcStubClient.forEndpoint(
              oidcHost, oidcPort, oidcCredentials.clientId());
      pollForStatus("GET /", () -> stackClient.send("GET", "/"), 200, RECOVERY_TIMEOUT);
      return create(container, stackClient, stubClient, databaseCredentials);
    } catch (RuntimeException failure) {
      stopAfterStartupFailure(container, failure);
      throw failure;
    }
  }

  private static void stopAfterStartupFailure(
      ComposeContainer container, RuntimeException failure) {
    try {
      container.stop();
    } catch (RuntimeException stopFailure) {
      failure.addSuppressed(stopFailure);
    }
  }

  static Path resolveComposeFile() {
    var direct = Path.of("compose.yaml").toAbsolutePath().normalize();
    if (Files.isRegularFile(direct)) {
      return direct;
    }
    var parent = Path.of("..", "compose.yaml").toAbsolutePath().normalize();
    if (Files.isRegularFile(parent)) {
      return parent;
    }
    throw new IllegalStateException(
        "Unable to locate compose.yaml relative to working directory"
            + " (checked compose.yaml and ../compose.yaml)");
  }

  @GuardedBy("lifecycleLock")
  private static void registerShutdownHookIfNeeded() {
    if (!shutdownHookRegistered) {
      Runtime.getRuntime()
          .addShutdownHook(
              Thread.ofPlatform()
                  .name("tayt-compose-shutdown")
                  .unstarted(ServingStackFixture::shutdownIfStarted));
      shutdownHookRegistered = true;
    }
  }
}
