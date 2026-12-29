package org.larpconnect.tayt.server.studio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.larpconnect.tayt.database.studio.InstanceAdminRepository;
import org.larpconnect.tayt.server.config.AdminBootstrapSettings;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessResourceFailureException;

@ExtendWith(MockitoExtension.class)
final class InstanceAdminBootstrapServiceTest {
  private static final Instant NOW = Instant.parse("2026-12-29T01:00:00Z");
  private static final Clock FIXED_CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

  @Mock private InstanceAdminRepository instanceAdminRepository;
  private ListAppender<ILoggingEvent> logAppender = new ListAppender<>();

  @BeforeEach
  void attachLogAppender() {
    logAppender = new ListAppender<>();
    logAppender.start();
    serviceLogger().addAppender(logAppender);
  }

  @AfterEach
  void detachLogAppender() {
    serviceLogger().detachAppender(logAppender);
    logAppender.stop();
  }

  @Test
  void reconcileAtStartup_emptyBootstrapEmails_skipsDatabaseAndExposesSettings() {
    var settings = AdminBootstrapSettings.empty();
    var service = createService(settings);

    service.reconcileAtStartup();

    assertThat(service.settings()).isEqualTo(settings);
    verifyNoInteractions(instanceAdminRepository);
    assertThat(logAppender.list).isEmpty();
  }

  @Test
  void reconcileAtStartup_configuredEmails_reconcilesIdempotentlyAndLogsCounts() {
    var settings =
        AdminBootstrapSettings.fromRawEmails(
            ImmutableList.of("OPS@example.org", "founder@example.org"));
    when(instanceAdminRepository.reconcileBootstrapEmails(
            ImmutableSet.of("ops@example.org", "founder@example.org"), NOW))
        .thenReturn(1);
    var service = createService(settings);

    service.reconcileAtStartup();

    verify(instanceAdminRepository)
        .reconcileBootstrapEmails(ImmutableSet.of("ops@example.org", "founder@example.org"), NOW);
    assertThat(logAppender.list)
        .anySatisfy(event -> {
          assertThat(event.getLevel()).isEqualTo(Level.INFO);
          assertThat(event.getFormattedMessage())
              .contains("event=admin.bootstrap.startup_reconciled")
              .contains("configured_count=2")
              .contains("granted_count=1")
              .doesNotContain("ops@example.org");
        });
  }

  @Test
  void reconcileAtStartup_databaseUnavailable_logsStructuredWarningWithoutAbortingStartup() {
    var settings = AdminBootstrapSettings.fromRawEmails(ImmutableList.of("ops@example.org"));
    when(instanceAdminRepository.reconcileBootstrapEmails(ImmutableSet.of("ops@example.org"), NOW))
        .thenThrow(new DataAccessResourceFailureException("PostgreSQL unavailable"));
    var service = createService(settings);

    service.reconcileAtStartup();

    assertThat(logAppender.list)
        .anySatisfy(event -> {
          assertThat(event.getLevel()).isEqualTo(Level.WARN);
          assertThat(event.getFormattedMessage())
              .contains("event=admin.bootstrap.startup_skipped")
              .contains("reason=database_unavailable")
              .contains("DataAccessResourceFailureException");
        });
  }

  private InstanceAdminBootstrapService createService(AdminBootstrapSettings settings) {
    return InstanceAdminBootstrapService.create(settings, instanceAdminRepository, FIXED_CLOCK);
  }

  private static Logger serviceLogger() {
    return (Logger) LoggerFactory.getLogger(InstanceAdminBootstrapService.class);
  }
}
