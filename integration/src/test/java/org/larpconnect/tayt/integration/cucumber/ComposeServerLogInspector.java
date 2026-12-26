package org.larpconnect.tayt.integration.cucumber;

import static com.google.common.collect.ImmutableList.toImmutableList;
import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.testcontainers.containers.ContainerState;
import org.testcontainers.containers.output.OutputFrame;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class ComposeServerLogInspector {

  static final String EXPECTED_SERVICE_NAME = "tayt-server";
  static final Pattern TRACE_ID_PATTERN = Pattern.compile("^[0-9a-f]{32}$");
  static final Pattern SPAN_ID_PATTERN = Pattern.compile("^[0-9a-f]{16}$");
  static final String ZERO_TRACE_ID = "00000000000000000000000000000000";
  static final String ZERO_SPAN_ID = "0000000000000000";

  private static final String MIGRATION_COMPLETION_MARKER = "Database migration completed:";
  private static final Duration POLL_INTERVAL = Duration.ofMillis(100);
  private static final Pattern PLAIN_TEXT_MDC_PATTERN =
      Pattern.compile("\\[[0-9a-f]{32}-[0-9a-f]{16}\\]");
  private static final ImmutableList<String> OTLP_ENDPOINT_MARKERS =
      ImmutableList.of(
          "localhost:4317",
          "localhost:4318",
          "127.0.0.1:4317",
          "127.0.0.1:4318",
          "failed to export spans",
          "failed to export metrics",
          "failed to export logs");
  private static final ImmutableList<String> OTLP_ERROR_MARKERS =
      ImmutableList.of("connectexception", "connection refused", "failed to export");
  private static final JsonMapper jsonMapper = JsonMapper.builder().build();

  private ComposeServerLogInspector() {}

  static String fetchServerStdout(ContainerState serverContainer) {
    return serverContainer.getLogs(OutputFrame.OutputType.STDOUT);
  }

  static ServerLogInspection inspectCurrentServerStdout(ContainerState serverContainer) {
    return inspectServerStdout(fetchServerStdout(serverContainer));
  }

  static ServerLogInspection inspectServerStdout(String rawStdout) {
    var nonBlankLines =
        rawStdout.lines().filter(line -> !line.isBlank()).collect(toImmutableList());
    var migrationEndIndex = findLastMigrationCompletionIndex(nonBlankLines);
    assertThat(migrationEndIndex)
        .as("pre-launch :migration completion marker in server container stdout")
        .isGreaterThanOrEqualTo(0);

    var preMigrationLines = ImmutableList.copyOf(nonBlankLines.subList(0, migrationEndIndex + 1));
    var postMigrationLines =
        ImmutableList.copyOf(nonBlankLines.subList(migrationEndIndex + 1, nonBlankLines.size()));
    assertThat(postMigrationLines)
        .as(":server stdout lines emitted after pre-launch :migration completes")
        .isNotEmpty();

    var activeServerRecords =
        postMigrationLines.stream()
            .map(ComposeServerLogInspector::parseAndValidateEcsLine)
            .collect(toImmutableList());
    var earlierServerRecords =
        preMigrationLines.stream()
            .filter(line -> line.startsWith("{"))
            .map(ComposeServerLogInspector::parseAndValidateEcsLine)
            .collect(toImmutableList());

    return new ServerLogInspection(
        preMigrationLines, earlierServerRecords, activeServerRecords, rawStdout);
  }

  static void assertAllActiveServerLinesValidEcs(
      ServerLogInspection inspection, String expectedServiceName) {
    assertThat(inspection.activeServerRecords())
        .as("parsed post-migration :server ECS JSON records")
        .isNotEmpty();
    for (var record : inspection.activeServerRecords()) {
      assertEcsRecordMetadata(record, expectedServiceName);
    }
    for (var record : inspection.earlierServerRecords()) {
      assertEcsRecordMetadata(record, expectedServiceName);
    }
  }

  static void assertNoOtlpErrorsOrTestLogbackFallback(ServerLogInspection inspection) {
    for (var record : inspection.allServerRecords()) {
      assertNotOtlpExportError(record);
    }
    assertThat(inspection.rawStdout().toLowerCase(Locale.ROOT))
        .as("raw server stdout must not contain logback-test.xml references")
        .doesNotContain("logback-test.xml");
    for (var line : inspection.preMigrationLines()) {
      if (!line.startsWith("{")) {
        assertPlainTextLineIsNotServerFallback(line);
      }
    }
  }

  static CorrelatedLogResult awaitCorrelatedRecord(
      ContainerState serverContainer,
      String expectedTraceId,
      String expectedLevel,
      String inboundParentSpanId,
      Duration timeout) {
    var deadline = Instant.now().plus(timeout);
    @Nullable ServerLogInspection lastInspection = null;
    @Nullable AssertionError lastError = null;
    while (Instant.now().isBefore(deadline)) {
      try {
        var inspection = inspectCurrentServerStdout(serverContainer);
        lastInspection = inspection;
        var matches = findCorrelatedRecords(inspection.activeServerRecords(), expectedTraceId);
        var matchingLevel =
            matches.stream()
                .filter(record -> expectedLevel.equalsIgnoreCase(record.level()))
                .collect(toImmutableList());
        if (!matchingLevel.isEmpty()) {
          verifyCorrelatedRecord(
              matchingLevel.getFirst(), expectedTraceId, expectedLevel, inboundParentSpanId);
          return new CorrelatedLogResult(inspection, matchingLevel.getFirst());
        }
        lastError = null;
      } catch (AssertionError transientError) {
        lastError = transientError;
      }
      sleepPollInterval();
    }
    var count = lastInspection == null ? 0 : lastInspection.activeServerRecords().size();
    var message =
        "Timed out waiting for ECS JSON "
            + expectedLevel
            + " log record with traceId="
            + expectedTraceId
            + " across "
            + count
            + " active :server records";
    throw lastError == null ? new AssertionError(message) : new AssertionError(message, lastError);
  }

  static ImmutableList<EcsLogRecord> findCorrelatedRecords(
      ImmutableList<EcsLogRecord> records, String traceId) {
    return records.stream()
        .filter(record -> traceId.equals(record.traceId()))
        .collect(toImmutableList());
  }

  static void assertNoSecretLeakage(
      ServerLogInspection inspection, ImmutableList<String> forbiddenSecrets) {
    for (var secret : forbiddenSecrets) {
      if (!secret.isBlank()) {
        assertThat(inspection.rawStdout().contains(secret))
            .as("server container stdout must not leak sensitive credential or cookie value")
            .isFalse();
      }
    }
  }

  private static int findLastMigrationCompletionIndex(ImmutableList<String> lines) {
    var lastIndex = -1;
    for (var index = 0; index < lines.size(); index++) {
      var line = lines.get(index);
      if (!line.startsWith("{") && line.contains(MIGRATION_COMPLETION_MARKER)) {
        lastIndex = index;
      }
    }
    return lastIndex;
  }

  private static EcsLogRecord parseAndValidateEcsLine(String line) {
    final JsonNode node;
    try {
      node = jsonMapper.readTree(line);
    } catch (JacksonException ex) {
      throw new AssertionError("Post-migration :server stdout line is not valid JSON: " + line, ex);
    }
    assertThat(node.isObject())
        .as("Post-migration :server stdout line must be a JSON object: %s", line)
        .isTrue();
    assertThat(node.has("message") && node.path("message").isString())
        .as("ECS JSON record must include string 'message' field: %s", line)
        .isTrue();

    return new EcsLogRecord(
        line,
        readRequiredText(node, "@timestamp", line),
        readRequiredNestedText(node, "ecs", "version", line),
        readRequiredNestedText(node, "service", "name", line),
        readRequiredNestedText(node, "log", "level", line),
        readRequiredNestedText(node, "log", "logger", line),
        readOptionalText(node.path("process").path("thread"), "name"),
        node.path("message").asString(),
        readOptionalText(node, "traceId"),
        readOptionalText(node, "spanId"),
        readOptionalText(node.path("error"), "type"),
        readOptionalText(node.path("error"), "message"));
  }

  private static void assertEcsRecordMetadata(EcsLogRecord record, String expectedServiceName) {
    assertThat(record.timestamp()).as("ECS @timestamp").isNotBlank();
    assertThat(record.ecsVersion()).as("ECS ecs.version").isNotBlank();
    assertThat(record.serviceName())
        .as("ECS service.name in line: %s", record.rawLine())
        .isEqualTo(expectedServiceName);
    assertThat(record.level()).as("ECS log.level").isNotBlank();
    assertThat(record.logger()).as("ECS log.logger").isNotBlank();
  }

  private static void verifyCorrelatedRecord(
      EcsLogRecord record,
      String expectedTraceId,
      String expectedLevel,
      String inboundParentSpanId) {
    assertEcsRecordMetadata(record, EXPECTED_SERVICE_NAME);
    assertThat(record.level()).as("correlated ECS log.level").isEqualToIgnoringCase(expectedLevel);
    assertThat(record.traceId()).as("correlated ECS traceId").isEqualTo(expectedTraceId);
    assertThat(record.spanId())
        .as("correlated ECS spanId")
        .isNotNull()
        .matches(SPAN_ID_PATTERN)
        .isNotEqualTo(ZERO_SPAN_ID)
        .isNotEqualTo(inboundParentSpanId);
  }

  private static void assertNotOtlpExportError(EcsLogRecord record) {
    var lowered = record.rawLine().toLowerCase(Locale.ROOT);
    for (var marker : OTLP_ENDPOINT_MARKERS) {
      assertThat(lowered)
          .as("ECS JSON log must not report OTLP export error (%s): %s", marker, record.rawLine())
          .doesNotContain(marker);
    }
    var loggerLower = record.logger().toLowerCase(Locale.ROOT);
    if (loggerLower.contains("opentelemetry.exporter") || loggerLower.contains("otlp")) {
      assertThat(record.level())
          .as("OTLP exporter logger must not emit WARN/ERROR: %s", record.rawLine())
          .isNotIn("WARN", "ERROR");
    }
    if (lowered.contains("otlp")) {
      for (var errMarker : OTLP_ERROR_MARKERS) {
        assertThat(lowered)
            .as("OTLP log line must not indicate connection/export failure: %s", record.rawLine())
            .doesNotContain(errMarker);
      }
    }
  }

  private static void assertPlainTextLineIsNotServerFallback(String line) {
    assertThat(PLAIN_TEXT_MDC_PATTERN.matcher(line).find())
        .as("plain-text line must not be logback-test.xml MDC output: %s", line)
        .isFalse();
    assertThat(line)
        .as("plain-text line must not originate from :server: %s", line)
        .doesNotContain("org.larpconnect.tayt.server")
        .doesNotContain("o.l.t.server.");
  }

  private static String readRequiredText(JsonNode node, String field, String rawLine) {
    var child = node.path(field);
    assertThat(child.isString() && !child.asString().isBlank())
        .as("ECS JSON record missing non-blank '%s': %s", field, rawLine)
        .isTrue();
    return child.asString();
  }

  private static String readRequiredNestedText(
      JsonNode node, String parent, String childField, String rawLine) {
    var child = node.path(parent).path(childField);
    assertThat(child.isString() && !child.asString().isBlank())
        .as("ECS JSON record missing non-blank '%s.%s': %s", parent, childField, rawLine)
        .isTrue();
    return child.asString();
  }

  private static @Nullable String readOptionalText(JsonNode node, String field) {
    var child = node.path(field);
    return child.isString() ? child.asString() : null;
  }

  private static void sleepPollInterval() {
    try {
      Thread.sleep(POLL_INTERVAL);
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted while polling server container stdout logs", ex);
    }
  }

  @Immutable
  record EcsLogRecord(
      String rawLine,
      String timestamp,
      String ecsVersion,
      String serviceName,
      String level,
      String logger,
      @Nullable String threadName,
      String message,
      @Nullable String traceId,
      @Nullable String spanId,
      @Nullable String errorType,
      @Nullable String errorMessage) {}

  @Immutable
  record ServerLogInspection(
      ImmutableList<String> preMigrationLines,
      ImmutableList<EcsLogRecord> earlierServerRecords,
      ImmutableList<EcsLogRecord> activeServerRecords,
      String rawStdout) {

    ImmutableList<EcsLogRecord> allServerRecords() {
      return ImmutableList.<EcsLogRecord>builder()
          .addAll(earlierServerRecords)
          .addAll(activeServerRecords)
          .build();
    }
  }

  @Immutable
  record CorrelatedLogResult(ServerLogInspection inspection, EcsLogRecord matchedRecord) {}
}
