package org.larpconnect.tayt.server;

import static com.google.common.collect.ImmutableList.toImmutableList;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.ConsoleAppender;
import ch.qos.logback.core.status.Status;
import com.google.common.collect.ImmutableList;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.slf4j.Logger;
import org.slf4j.MDC;
import org.springframework.core.env.Environment;
import org.springframework.mock.env.MockEnvironment;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class StructuredLoggingConfigTest {
  private static final JsonMapper jsonMapper = JsonMapper.builder().build();
  private static final String LOGGER_NAME = "org.larpconnect.tayt.server.ObservabilityCheck";

  @Test
  void logbackSpringXml_withEcsFormat_emitsSingleLineEcsJsonWithServiceMdcAndKeyValues()
      throws Exception {
    var output = new ByteArrayOutputStream();
    var context = configureIsolatedContext("ecs", output);
    try {
      var logger = context.getLogger(LOGGER_NAME);
      logger.info("Server started cleanly");
      logWithMdcAndKeyValues(logger);
      logger.info("After MDC cleared");
      assertNoLogbackErrors(context);
    } finally {
      context.stop();
    }

    var lines = parseLines(output);
    assertThat(lines).hasSize(3);
    assertEcsBaseFields(jsonMapper.readTree(lines.get(0)), "INFO", "Server started cleanly");

    var mdcNode = jsonMapper.readTree(lines.get(1));
    assertEcsBaseFields(mdcNode, "INFO", "Validated browser session");
    assertThat(mdcNode.path("traceId").asString()).isEqualTo("4bf92f3577b34da6a3ce929d0e0e4736");
    assertThat(mdcNode.path("spanId").asString()).isEqualTo("00f067aa0ba902b7");
    assertThat(mdcNode.path("event").asString()).isEqualTo("auth.session.checked");
    assertThat(mdcNode.path("http_status").asInt()).isEqualTo(200);

    var clearedNode = jsonMapper.readTree(lines.get(2));
    assertEcsBaseFields(clearedNode, "INFO", "After MDC cleared");
    assertThat(clearedNode.has("traceId")).isFalse();
    assertThat(clearedNode.has("spanId")).isFalse();
  }

  @Test
  void logbackSpringXml_withThrowable_emitsSingleLineStructuredErrorFields() throws Exception {
    var output = new ByteArrayOutputStream();
    var context = configureIsolatedContext("ecs", output);
    try {
      var logger = context.getLogger(LOGGER_NAME);
      logger.error(
          "Upstream provider failure",
          new IllegalStateException(
              "Token endpoint timed out", new SimulatedIoException("timeout")));
      assertNoLogbackErrors(context);
    } finally {
      context.stop();
    }

    var lines = parseLines(output);
    assertThat(lines).hasSize(1);
    var errorNode = jsonMapper.readTree(lines.get(0));
    assertEcsBaseFields(errorNode, "ERROR", "Upstream provider failure");
    assertThat(errorNode.path("error").path("type").asString())
        .isEqualTo(IllegalStateException.class.getName());
    assertThat(errorNode.path("error").path("message").asString())
        .isEqualTo("Token endpoint timed out");
    assertThat(errorNode.path("error").path("stack_trace").asString())
        .contains("IllegalStateException: Token endpoint timed out")
        .contains("SimulatedIoException: timeout");
  }

  @Test
  void logbackSpringXml_withoutExplicitFormatProperty_defaultsToEcsRootInfo() throws Exception {
    var output = new ByteArrayOutputStream();
    var context = configureIsolatedContext("", output);
    try {
      var root = context.getLogger(Logger.ROOT_LOGGER_NAME);
      assertThat(root.getLevel()).isEqualTo(Level.INFO);

      var logger = context.getLogger(LOGGER_NAME);
      logger.debug("Debug message filtered out");
      logger.info("Default ECS format active");
      assertNoLogbackErrors(context);
    } finally {
      context.stop();
    }

    var lines = parseLines(output);
    assertThat(lines).hasSize(1);
    assertEcsBaseFields(jsonMapper.readTree(lines.get(0)), "INFO", "Default ECS format active");
  }

  private static void logWithMdcAndKeyValues(Logger logger) {
    MDC.put("traceId", "4bf92f3577b34da6a3ce929d0e0e4736");
    MDC.put("spanId", "00f067aa0ba902b7");
    try {
      logger
          .atInfo()
          .addKeyValue("event", "auth.session.checked")
          .addKeyValue("http_status", 200)
          .log("Validated browser session");
    } finally {
      MDC.clear();
    }
  }

  private static LoggerContext configureIsolatedContext(
      String structuredFormat, ByteArrayOutputStream output) throws Exception {
    var context = new LoggerContext();
    context.setMDCAdapter(MDC.getMDCAdapter());
    var environment = new MockEnvironment().withProperty("spring.application.name", "tayt-server");
    context.putObject(Environment.class.getName(), environment);
    if (!structuredFormat.isEmpty()) {
      context.putProperty("CONSOLE_LOG_STRUCTURED_FORMAT", structuredFormat);
    }
    var configurator = new JoranConfigurator();
    configurator.setContext(context);
    var configUrl =
        requireNonNull(
            StructuredLoggingConfigTest.class.getResource("/logback-spring.xml"),
            "server/src/main/resources/logback-spring.xml must be on classpath");
    configurator.doConfigure(configUrl);
    context.start();
    assertNoLogbackErrors(context);

    var root = context.getLogger(Logger.ROOT_LOGGER_NAME);
    var appender = (ConsoleAppender<ILoggingEvent>) root.getAppender("CONSOLE");
    assertThat(appender).isNotNull();
    assertThat(appender.isStarted()).isTrue();
    appender.setOutputStream(output);
    return context;
  }

  private static void assertNoLogbackErrors(LoggerContext context) {
    var problems =
        context.getStatusManager().getCopyOfStatusList().stream()
            .filter(status -> status.getLevel() >= Status.WARN)
            .map(Object::toString)
            .collect(toImmutableList());
    assertThat(problems).as("Logback warnings/errors").isEmpty();
  }

  private static ImmutableList<String> parseLines(ByteArrayOutputStream output) {
    var raw = output.toString(StandardCharsets.UTF_8);
    assertThat(raw).endsWith(System.lineSeparator());
    return raw.lines().collect(toImmutableList());
  }

  private static void assertEcsBaseFields(
      JsonNode node, String expectedLevel, String expectedMessage) {
    assertThat(node.path("@timestamp").asString()).isNotBlank();
    assertThat(node.path("ecs").path("version").asString()).isNotBlank();
    assertThat(node.path("service").path("name").asString()).isEqualTo("tayt-server");
    assertThat(node.path("log").path("level").asString()).isEqualTo(expectedLevel);
    assertThat(node.path("log").path("logger").asString()).isEqualTo(LOGGER_NAME);
    assertThat(node.path("process").path("thread").path("name").asString()).isNotBlank();
    assertThat(node.path("message").asString()).isEqualTo(expectedMessage);
  }

  private static final class SimulatedIoException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    private SimulatedIoException(String message) {
      super(message);
    }
  }
}
