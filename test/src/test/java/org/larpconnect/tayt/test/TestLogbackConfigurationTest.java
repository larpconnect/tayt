package org.larpconnect.tayt.test;

import static com.google.common.collect.ImmutableList.toImmutableList;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.encoder.PatternLayoutEncoder;
import ch.qos.logback.classic.joran.JoranConfigurator;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.ConsoleAppender;
import ch.qos.logback.core.joran.spi.JoranException;
import ch.qos.logback.core.read.ListAppender;
import ch.qos.logback.core.status.Status;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;

final class TestLogbackConfigurationTest {
  private static final String LOGBACK_TEST_RESOURCE = "/logback-test.xml";
  private static final String TRACE_ID = "4bf92f3577b34da6a3ce929d0e0e4736";
  private static final String SPAN_ID = "00f067aa0ba902b7";
  private static final Pattern PLAIN_TEXT_LINE_WITHOUT_MDC =
      Pattern.compile(
          "^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}(?:Z|[+-]\\d{2}:\\d{2})"
              + " INFO  \\[[^\\]]+\\] \\S+ - plain text event$");
  private static final Pattern PLAIN_TEXT_LINE_WITH_MDC =
      Pattern.compile(
          "^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}(?:Z|[+-]\\d{2}:\\d{2})"
              + " INFO  \\[[^\\]]+\\] \\["
              + TRACE_ID
              + "-"
              + SPAN_ID
              + "\\] \\S+ - correlated event$");
  private static final Pattern PLAIN_TEXT_LINE_WITH_TRACE_ONLY =
      Pattern.compile(
          "^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}(?:Z|[+-]\\d{2}:\\d{2})"
              + " INFO  \\[[^\\]]+\\] \\["
              + TRACE_ID
              + "\\] \\S+ - trace only event$");
  private static final Pattern PLAIN_TEXT_LINE_WITH_SPAN_ONLY =
      Pattern.compile(
          "^\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}\\.\\d{3}(?:Z|[+-]\\d{2}:\\d{2})"
              + " INFO  \\[[^\\]]+\\] \\["
              + SPAN_ID
              + "\\] \\S+ - span only event$");

  @Test
  void slf4jBinding_testClasspath_bindsToLogbackWithOnlyLogbackTestXml() {
    assertThat(LoggerFactory.getILoggerFactory()).isInstanceOf(LoggerContext.class);
    assertThat(TestLogbackConfigurationTest.class.getResource(LOGBACK_TEST_RESOURCE)).isNotNull();
    assertThat(TestLogbackConfigurationTest.class.getResource("/logback.xml")).isNull();
  }

  @Test
  void logbackTestXml_isolatedContext_configuresRootInfoConsolePatternEncoderWithoutWarnings()
      throws JoranException {
    var context = configureIsolatedContext();
    try {
      var warningsAndErrors =
          context.getStatusManager().getCopyOfStatusList().stream()
              .filter(status -> status.getLevel() >= Status.WARN)
              .collect(toImmutableList());
      var rootLogger = context.getLogger(Logger.ROOT_LOGGER_NAME);
      var appender = rootLogger.getAppender("CONSOLE");

      assertThat(warningsAndErrors).isEmpty();
      assertThat(rootLogger.getLevel()).isEqualTo(Level.INFO);
      assertThat(appender).isInstanceOf(ConsoleAppender.class);
      var consoleAppender = (ConsoleAppender<ILoggingEvent>) appender;
      assertThat(consoleAppender.getTarget()).isEqualTo("System.out");
      assertThat(consoleAppender.getEncoder()).isInstanceOf(PatternLayoutEncoder.class);
    } finally {
      context.stop();
    }
  }

  @Test
  void formatEvent_emptyMdc_emitsSingleLinePlainTextWithoutEmptyCorrelationToken()
      throws JoranException {
    var context = configureIsolatedContext();
    MDC.clear();
    try {
      var encoded = formatInfoEvent(context, "plain text event");
      var line = stripTrailingLineSeparator(encoded);

      assertThat(encoded).endsWith(System.lineSeparator());
      assertThat(line)
          .doesNotStartWith("{")
          .doesNotContain("\n")
          .doesNotContain("\r")
          .doesNotContain("[-]")
          .matches(PLAIN_TEXT_LINE_WITHOUT_MDC);
    } finally {
      MDC.clear();
      context.stop();
    }
  }

  @Test
  void formatEvent_populatedMdc_emitsSingleLinePlainTextWithTraceAndSpanCorrelation()
      throws JoranException {
    var context = configureIsolatedContext();
    MDC.clear();
    try {
      MDC.put("traceId", TRACE_ID);
      MDC.put("spanId", SPAN_ID);
      var encoded = formatInfoEvent(context, "correlated event");
      var line = stripTrailingLineSeparator(encoded);

      assertThat(encoded).endsWith(System.lineSeparator());
      assertThat(line)
          .doesNotStartWith("{")
          .doesNotContain("\n")
          .doesNotContain("\r")
          .contains("[" + TRACE_ID + "-" + SPAN_ID + "]")
          .matches(PLAIN_TEXT_LINE_WITH_MDC);
    } finally {
      MDC.clear();
      context.stop();
    }
  }

  @Test
  void formatEvent_traceIdOnly_emitsCorrelationTokenWithoutDanglingHyphen() throws JoranException {
    var context = configureIsolatedContext();
    MDC.clear();
    try {
      MDC.put("traceId", TRACE_ID);
      var encoded = formatInfoEvent(context, "trace only event");
      var line = stripTrailingLineSeparator(encoded);

      assertThat(encoded).endsWith(System.lineSeparator());
      assertThat(line)
          .doesNotContain("[-")
          .doesNotContain("-]")
          .matches(PLAIN_TEXT_LINE_WITH_TRACE_ONLY);
    } finally {
      MDC.clear();
      context.stop();
    }
  }

  @Test
  void formatEvent_spanIdOnly_emitsCorrelationTokenWithoutDanglingHyphen() throws JoranException {
    var context = configureIsolatedContext();
    MDC.clear();
    try {
      MDC.put("spanId", SPAN_ID);
      var encoded = formatInfoEvent(context, "span only event");
      var line = stripTrailingLineSeparator(encoded);

      assertThat(encoded).endsWith(System.lineSeparator());
      assertThat(line)
          .doesNotContain("[-")
          .doesNotContain("-]")
          .matches(PLAIN_TEXT_LINE_WITH_SPAN_ONLY);
    } finally {
      MDC.clear();
      context.stop();
    }
  }

  private LoggerContext configureIsolatedContext() throws JoranException {
    var resource =
        requireNonNull(
            TestLogbackConfigurationTest.class.getResource(LOGBACK_TEST_RESOURCE),
            "logback-test.xml must exist on the test classpath");
    var context = new LoggerContext();
    context.setMDCAdapter(MDC.getMDCAdapter());
    var configurator = new JoranConfigurator();
    configurator.setContext(context);
    configurator.doConfigure(resource);
    return context;
  }

  private String formatInfoEvent(LoggerContext context, String message) {
    var listAppender = new ListAppender<ILoggingEvent>();
    listAppender.setContext(context);
    listAppender.start();

    var logger = context.getLogger(TestLogbackConfigurationTest.class);
    logger.setAdditive(false);
    logger.addAppender(listAppender);
    logger.info(message);

    assertThat(listAppender.list).hasSize(1);
    var rootLogger = context.getLogger(Logger.ROOT_LOGGER_NAME);
    var consoleAppender =
        (ConsoleAppender<ILoggingEvent>)
            requireNonNull(rootLogger.getAppender("CONSOLE"), "CONSOLE appender must be defined");
    var encodedBytes = consoleAppender.getEncoder().encode(listAppender.list.getFirst());
    return new String(encodedBytes, StandardCharsets.UTF_8);
  }

  private String stripTrailingLineSeparator(String encoded) {
    var separator = System.lineSeparator();
    return encoded.endsWith(separator)
        ? encoded.substring(0, encoded.length() - separator.length())
        : encoded;
  }
}
