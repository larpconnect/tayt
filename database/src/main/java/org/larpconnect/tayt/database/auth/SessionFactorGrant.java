package org.larpconnect.tayt.database.auth;

import com.google.errorprone.annotations.Immutable;
import java.time.Instant;

/**
 * Immutable persistence value representing one authentication factor grant recorded in {@code
 * tayt_admin.user_session_factors}.
 *
 * @param factor trimmed non-blank factor identifier (for example, {@code
 *     FACTOR_AUTHORIZATION_CODE}, max 100 characters)
 * @param issuedAt UTC timestamp when the authentication factor was granted
 */
@Immutable
public record SessionFactorGrant(String factor, Instant issuedAt) {
  /** Trims and validates {@code factor} against the {@code V4} column constraints. */
  public SessionFactorGrant {
    factor = AuthDatabaseSupport.requireFactorName("factor", factor);
  }
}
