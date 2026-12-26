package org.larpconnect.tayt.server.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;

@ExtendWith(MockitoExtension.class)
final class AuthExpiredRecordCleanupJobTest {
  private static final Instant NOW = Instant.parse("2026-12-25T12:00:00Z");
  private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

  @Mock private AdminAuthRepository adminAuthRepository;
  private Logger jobLogger;
  private ListAppender<ILoggingEvent> appender;

  @BeforeEach
  void setUp() {
    jobLogger = (Logger) LoggerFactory.getLogger(AuthExpiredRecordCleanupJob.class);
    appender = new ListAppender<>();
    appender.start();
    jobLogger.addAppender(appender);
  }

  @AfterEach
  void tearDown() {
    jobLogger.detachAppender(appender);
    appender.stop();
  }

  @Test
  void pruneExpiredRecords_batchSmallerThanLimit_stopsEarly() {
    when(adminAuthRepository.pruneExpiredAuthorizationRequests(
            eq(NOW), eq(AuthExpiredRecordCleanupJob.BATCH_SIZE)))
        .thenReturn(0);
    when(adminAuthRepository.pruneExpiredSessions(
            eq(NOW), eq(AuthExpiredRecordCleanupJob.BATCH_SIZE)))
        .thenReturn(12);
    var job = AuthExpiredRecordCleanupJob.create(adminAuthRepository, FIXED_CLOCK);

    job.pruneExpiredRecords();

    verify(adminAuthRepository, times(1))
        .pruneExpiredAuthorizationRequests(NOW, AuthExpiredRecordCleanupJob.BATCH_SIZE);
    verify(adminAuthRepository, times(1))
        .pruneExpiredSessions(NOW, AuthExpiredRecordCleanupJob.BATCH_SIZE);
  }

  @Test
  void pruneExpiredRecords_fullBatches_loopsUpToMaxBatchesPerRun() {
    when(adminAuthRepository.pruneExpiredAuthorizationRequests(
            eq(NOW), eq(AuthExpiredRecordCleanupJob.BATCH_SIZE)))
        .thenReturn(
            AuthExpiredRecordCleanupJob.BATCH_SIZE, AuthExpiredRecordCleanupJob.BATCH_SIZE, 17);
    when(adminAuthRepository.pruneExpiredSessions(
            eq(NOW), eq(AuthExpiredRecordCleanupJob.BATCH_SIZE)))
        .thenReturn(AuthExpiredRecordCleanupJob.BATCH_SIZE);
    var job = AuthExpiredRecordCleanupJob.create(adminAuthRepository, FIXED_CLOCK);

    job.pruneExpiredRecords();

    verify(adminAuthRepository, times(3))
        .pruneExpiredAuthorizationRequests(NOW, AuthExpiredRecordCleanupJob.BATCH_SIZE);
    verify(adminAuthRepository, times(AuthExpiredRecordCleanupJob.MAX_BATCHES_PER_RUN))
        .pruneExpiredSessions(NOW, AuthExpiredRecordCleanupJob.BATCH_SIZE);
  }

  @Test
  void pruneExpiredRecords_authorizationRequestsFailure_stillPrunesSessionsAndLogsSqlState() {
    when(adminAuthRepository.pruneExpiredAuthorizationRequests(
            eq(NOW), eq(AuthExpiredRecordCleanupJob.BATCH_SIZE)))
        .thenThrow(
            new DataAccessResourceFailureException(
                "sensitive db detail", new SQLException("lock timeout", "55P03")));
    when(adminAuthRepository.pruneExpiredSessions(
            eq(NOW), eq(AuthExpiredRecordCleanupJob.BATCH_SIZE)))
        .thenReturn(5);
    var job = AuthExpiredRecordCleanupJob.create(adminAuthRepository, FIXED_CLOCK);

    assertThatCode(job::pruneExpiredRecords).doesNotThrowAnyException();

    verify(adminAuthRepository, times(1))
        .pruneExpiredSessions(NOW, AuthExpiredRecordCleanupJob.BATCH_SIZE);
    assertThat(warnMessages())
        .singleElement()
        .asString()
        .contains("table=oauth_authorization_requests")
        .contains("exception=DataAccessResourceFailureException")
        .contains("sqlState=55P03")
        .doesNotContain("sensitive db detail")
        .doesNotContain("lock timeout");
  }

  @Test
  void pruneExpiredRecords_sessionsFailure_completesAfterAuthRequestsAndSanitizesSqlState() {
    when(adminAuthRepository.pruneExpiredAuthorizationRequests(
            eq(NOW), eq(AuthExpiredRecordCleanupJob.BATCH_SIZE)))
        .thenReturn(3);
    when(adminAuthRepository.pruneExpiredSessions(
            eq(NOW), eq(AuthExpiredRecordCleanupJob.BATCH_SIZE)))
        .thenThrow(
            new DataAccessResourceFailureException(
                "db temporarily unavailable", new SQLException("bad state", "bad\nstate")));
    var job = AuthExpiredRecordCleanupJob.create(adminAuthRepository, FIXED_CLOCK);

    assertThatCode(job::pruneExpiredRecords).doesNotThrowAnyException();

    verify(adminAuthRepository, times(1))
        .pruneExpiredAuthorizationRequests(NOW, AuthExpiredRecordCleanupJob.BATCH_SIZE);
    assertThat(warnMessages())
        .singleElement()
        .asString()
        .contains("table=user_sessions")
        .contains("exception=DataAccessResourceFailureException")
        .contains("sqlState=none");
  }

  @Test
  void extractSanitizedSqlState_missingNullOrNestedCauses_returnsExpectedSqlState() {
    var noSqlCause = new DataAccessResourceFailureException("no sql cause");
    var nullSqlState =
        new DataAccessResourceFailureException(
            "null state", new SQLException("msg", (String) null));
    var nestedSqlCause =
        new DataAccessResourceFailureException(
            "outer", new SQLException("outer sql", "08001", new SQLException("root sql", "08006")));

    assertThat(AuthExpiredRecordCleanupJob.extractSanitizedSqlState(noSqlCause)).isEqualTo("none");
    assertThat(AuthExpiredRecordCleanupJob.extractSanitizedSqlState(nullSqlState))
        .isEqualTo("none");
    assertThat(AuthExpiredRecordCleanupJob.extractSanitizedSqlState(nestedSqlCause))
        .isEqualTo("08006");
  }

  private List<String> warnMessages() {
    return appender.list.stream()
        .filter(event -> event.getLevel() == Level.WARN)
        .map(ILoggingEvent::getFormattedMessage)
        .toList();
  }
}
