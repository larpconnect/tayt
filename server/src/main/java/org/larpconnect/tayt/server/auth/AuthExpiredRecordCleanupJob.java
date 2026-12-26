package org.larpconnect.tayt.server.auth;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.util.function.BiFunction;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Bounded background cleanup job pruning expired {@code oauth_authorization_requests} and {@code
 * user_sessions} rows outside the hot request path.
 */
public final class AuthExpiredRecordCleanupJob {
  static final int BATCH_SIZE = 500;
  static final int MAX_BATCHES_PER_RUN = 10;

  private static final String TABLE_AUTHORIZATION_REQUESTS = "oauth_authorization_requests";
  private static final String TABLE_USER_SESSIONS = "user_sessions";
  private static final String NO_SQL_STATE = "none";
  private static final Pattern SQL_STATE_PATTERN = Pattern.compile("^[0-9A-Z]{5}$");

  private final Logger logger = LoggerFactory.getLogger(AuthExpiredRecordCleanupJob.class);
  private final AdminAuthRepository adminAuthRepository;
  private final Clock clock;

  private AuthExpiredRecordCleanupJob(AdminAuthRepository adminAuthRepository, Clock clock) {
    this.adminAuthRepository = adminAuthRepository;
    this.clock = clock;
  }

  /** Creates a new {@link AuthExpiredRecordCleanupJob}. */
  public static AuthExpiredRecordCleanupJob create(
      AdminAuthRepository adminAuthRepository, Clock clock) {
    return new AuthExpiredRecordCleanupJob(adminAuthRepository, clock);
  }

  /** Prunes up to {@link #MAX_BATCHES_PER_RUN} capped batches of expired auth records. */
  @Scheduled(
      fixedDelayString = "${tayt.auth.cleanup.interval:PT5M}",
      initialDelayString = "${tayt.auth.cleanup.initial-delay:PT1M}")
  public void pruneExpiredRecords() {
    var now = clock.instant();
    var authDeleted =
        pruneTableSafely(
            TABLE_AUTHORIZATION_REQUESTS,
            now,
            adminAuthRepository::pruneExpiredAuthorizationRequests);
    var sessionDeleted =
        pruneTableSafely(TABLE_USER_SESSIONS, now, adminAuthRepository::pruneExpiredSessions);
    if (authDeleted > 0 || sessionDeleted > 0) {
      logger.debug(
          "event=auth.cleanup.completed authRequestsDeleted={} sessionsDeleted={}",
          authDeleted,
          sessionDeleted);
    }
  }

  private int pruneTableSafely(
      String tableName, Instant now, BiFunction<Instant, Integer, Integer> batchDeleter) {
    try {
      return pruneBatches(now, batchDeleter);
    } catch (DataAccessException ex) {
      logger.warn(
          "event=auth.cleanup.failed table={} exception={} sqlState={}",
          tableName,
          ex.getClass().getSimpleName(),
          extractSanitizedSqlState(ex));
      return 0;
    }
  }

  static String extractSanitizedSqlState(Throwable throwable) {
    var sqlState = NO_SQL_STATE;
    @Nullable Throwable current = throwable;
    while (current != null) {
      if (current instanceof SQLException sqlEx) {
        var candidate = sqlEx.getSQLState();
        if (isValidSqlState(candidate)) {
          sqlState = candidate;
        }
      }
      current = current.getCause();
    }
    return sqlState;
  }

  private static boolean isValidSqlState(@Nullable String sqlState) {
    return sqlState != null && SQL_STATE_PATTERN.matcher(sqlState).matches();
  }

  private static int pruneBatches(Instant now, BiFunction<Instant, Integer, Integer> batchDeleter) {
    var totalDeleted = 0;
    for (var batch = 0; batch < MAX_BATCHES_PER_RUN; batch++) {
      var deleted = batchDeleter.apply(now, BATCH_SIZE);
      totalDeleted += deleted;
      if (deleted < BATCH_SIZE) {
        break;
      }
    }
    return totalDeleted;
  }
}
