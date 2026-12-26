package org.larpconnect.tayt.database.auth;

import com.google.errorprone.annotations.Immutable;
import java.time.Instant;
import org.larpconnect.tayt.common.id.UserId;

/**
 * Immutable projection of an active session row in {@code tayt_admin.user_sessions}.
 *
 * @param userId internal UUIDv7 identifier of the authenticated User
 * @param createdAt session creation timestamp
 * @param expiresAt session expiration timestamp
 */
@Immutable
public record UserSessionRecord(UserId userId, Instant createdAt, Instant expiresAt) {
  /** Validates that {@code expiresAt} is strictly after {@code createdAt}. */
  public UserSessionRecord {
    AuthDatabaseSupport.requireExpiryAfterCreated(createdAt, expiresAt);
  }
}
