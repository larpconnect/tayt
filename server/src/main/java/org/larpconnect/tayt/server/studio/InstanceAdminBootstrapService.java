package org.larpconnect.tayt.server.studio;

import java.time.Clock;
import org.larpconnect.tayt.database.studio.InstanceAdminRepository;
import org.larpconnect.tayt.server.config.AdminBootstrapSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.TransactionException;

/**
 * Reconciles YAML-configured {@code tayt.admin.bootstrap-emails} additively into {@code
 * tayt_admin.instance_admins} at server startup while tolerating temporary database unavailability
 * under lazy HikariCP pools. Login-time reconciliation runs atomically inside OIDC TX 2 via {@link
 * org.larpconnect.tayt.database.auth.OidcProvisionRequest}.
 */
public final class InstanceAdminBootstrapService {
  private final Logger logger = LoggerFactory.getLogger(InstanceAdminBootstrapService.class);
  private final AdminBootstrapSettings settings;
  private final InstanceAdminRepository instanceAdminRepository;
  private final Clock clock;

  private InstanceAdminBootstrapService(
      AdminBootstrapSettings settings,
      InstanceAdminRepository instanceAdminRepository,
      Clock clock) {
    this.settings = settings;
    this.instanceAdminRepository = instanceAdminRepository;
    this.clock = clock;
  }

  /**
   * Creates a new {@link InstanceAdminBootstrapService}.
   *
   * @param settings validated bootstrap email settings
   * @param instanceAdminRepository {@code tayt_admin.instance_admins} repository
   * @param clock UTC clock for grant timestamps
   * @return configured {@link InstanceAdminBootstrapService}
   */
  public static InstanceAdminBootstrapService create(
      AdminBootstrapSettings settings,
      InstanceAdminRepository instanceAdminRepository,
      Clock clock) {
    return new InstanceAdminBootstrapService(settings, instanceAdminRepository, clock);
  }

  /** Returns the validated {@link AdminBootstrapSettings} governing bootstrap reconciliation. */
  public AdminBootstrapSettings settings() {
    return settings;
  }

  /**
   * Executes idempotent startup reconciliation for all configured {@code
   * tayt.admin.bootstrap-emails}. When PostgreSQL is temporarily unreachable under lazy HikariCP
   * pools, logs a structured ECS warning without aborting context startup.
   */
  public void reconcileAtStartup() {
    if (settings.isEmpty()) {
      return;
    }
    executeStartupReconciliation();
  }

  private void executeStartupReconciliation() {
    try {
      var granted =
          instanceAdminRepository.reconcileBootstrapEmails(
              settings.bootstrapEmails(), clock.instant());
      logger.info(
          "event=admin.bootstrap.startup_reconciled configured_count={} granted_count={}",
          settings.bootstrapEmails().size(),
          granted);
    } catch (DataAccessException | TransactionException ex) {
      logger.warn(
          "event=admin.bootstrap.startup_skipped reason=database_unavailable exception={}",
          ex.getClass().getSimpleName());
    }
  }
}
