package org.larpconnect.tayt.integration.cucumber;

import com.github.dockerjava.api.model.Capability;
import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;
import java.io.IOException;
import java.util.List;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.testcontainers.containers.Container;
import org.testcontainers.containers.ContainerState;

final class ComposeFrontendInspector {

  private static final Pattern INTERNAL_PATH_PATTERN = Pattern.compile("^/[A-Za-z0-9._/-]*$");
  private static final Pattern HTTP_STATUS_LINE_PATTERN =
      Pattern.compile("HTTP/1\\.[01]\\s+(\\d{3})");

  private ComposeFrontendInspector() {}

  static FrontendRuntimeHardening inspectRuntimeHardening(ContainerState frontendContainer) {
    var inspection =
        frontendContainer
            .getDockerClient()
            .inspectContainerCmd(frontendContainer.getContainerId())
            .exec();
    var hostConfig = inspection.getHostConfig();
    var readonlyRootfs = hostConfig != null && Boolean.TRUE.equals(hostConfig.getReadonlyRootfs());
    var droppedCapabilities =
        extractDroppedCapabilities(hostConfig != null ? hostConfig.getCapDrop() : null);
    var securityOptions =
        extractSecurityOptions(hostConfig != null ? hostConfig.getSecurityOpts() : null);
    var uid =
        Integer.parseInt(execFrontendCommand(frontendContainer, "id", "-u").getStdout().trim());
    var gid =
        Integer.parseInt(execFrontendCommand(frontendContainer, "id", "-g").getStdout().trim());
    return new FrontendRuntimeHardening(
        uid, gid, readonlyRootfs, droppedCapabilities, securityOptions);
  }

  static int probeInternalHttpStatus(ContainerState frontendContainer, int port, String path) {
    if (port <= 0 || !INTERNAL_PATH_PATTERN.matcher(path).matches()) {
      throw new IllegalArgumentException(
          "Invalid internal probe target port=" + port + ", path=" + path);
    }
    var url = "http://127.0.0.1:" + port + path;
    var result =
        execFrontendCommand(
            frontendContainer,
            "/bin/sh",
            "-c",
            "env -u http_proxy -u HTTP_PROXY wget -S -O /dev/null '" + url + "' 2>&1 || true");
    var combinedOutput = result.getStdout() + "\n" + result.getStderr();
    var matcher = HTTP_STATUS_LINE_PATTERN.matcher(combinedOutput);
    if (!matcher.find()) {
      throw new IllegalStateException(
          "Unexpected internal HTTP status output from " + url + ": " + combinedOutput);
    }
    @Nullable String statusText = matcher.group(1);
    if (statusText == null) {
      throw new IllegalStateException("Missing HTTP status code in output: " + combinedOutput);
    }
    return Integer.parseInt(statusText);
  }

  private static ImmutableList<String> extractDroppedCapabilities(
      @Nullable Capability @Nullable [] capDrop) {
    if (capDrop == null) {
      return ImmutableList.of();
    }
    var builder = ImmutableList.<String>builder();
    for (@Nullable Capability capability : capDrop) {
      if (capability != null) {
        builder.add(capability.name());
      }
    }
    return builder.build();
  }

  private static ImmutableList<String> extractSecurityOptions(@Nullable List<String> securityOpts) {
    if (securityOpts == null) {
      return ImmutableList.of();
    }
    return ImmutableList.copyOf(securityOpts);
  }

  private static Container.ExecResult execFrontendCommand(
      ContainerState frontendContainer, String... command) {
    try {
      return frontendContainer.execInContainer(command);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(
          "Interrupted executing command inside frontend container", ex);
    } catch (IOException ex) {
      throw new IllegalStateException("Failed executing command inside frontend container", ex);
    }
  }

  @Immutable
  record FrontendRuntimeHardening(
      int uid,
      int gid,
      boolean readonlyRootfs,
      ImmutableList<String> droppedCapabilities,
      ImmutableList<String> securityOptions) {}
}
