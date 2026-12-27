package org.larpconnect.tayt.database.auth;

import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;
import java.time.Instant;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.UserId;

/**
 * Immutable projection of an active session row in {@code tayt_admin.user_sessions} joined with its
 * User external UUIDv4 identifier and persisted {@code tayt_admin.user_session_factors}.
 *
 * @param userId internal UUIDv7 identifier of the authenticated User
 * @param publicUserId external UUIDv4 identifier of the authenticated User
 * @param createdAt session creation timestamp
 * @param expiresAt session expiration timestamp
 * @param factors immutable list of distinct authentication factor grants for this session
 */
@Immutable
public record UserSessionRecord(
    UserId userId,
    PublicUserId publicUserId,
    Instant createdAt,
    Instant expiresAt,
    ImmutableList<SessionFactorGrant> factors) {
  /** Validates session lifetime and factor uniqueness. */
  public UserSessionRecord {
    AuthDatabaseSupport.requireExpiryAfterCreated(createdAt, expiresAt);
    AuthDatabaseSupport.requireUniqueFactors(factors);
  }
}
