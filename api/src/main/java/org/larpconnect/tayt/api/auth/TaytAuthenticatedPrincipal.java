package org.larpconnect.tayt.api.auth;

import com.google.errorprone.annotations.Immutable;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.UserId;
import org.springframework.security.core.AuthenticatedPrincipal;

/**
 * Immutable authenticated principal populated on the Spring Security {@code SecurityContext} by
 * {@code :server} and injected into {@code :api} controllers via {@code @AuthenticationPrincipal}.
 *
 * @param userId internal UUIDv7 identifier used exclusively for server-side database queries and
 *     RLS context binding (never exposed externally)
 * @param publicId external UUIDv4 identifier safe for public API resource names and {@link
 *     #getName()}
 */
@Immutable
public record TaytAuthenticatedPrincipal(UserId userId, PublicUserId publicId)
    implements AuthenticatedPrincipal {
  /**
   * Returns the external UUIDv4 {@link PublicUserId} string so framework logs and principal lookups
   * never expose the internal UUIDv7 {@code users.id}.
   */
  @Override
  public String getName() {
    return publicId.value().toString();
  }
}
