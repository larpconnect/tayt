package org.larpconnect.tayt.api.profile;

import com.google.errorprone.annotations.Immutable;
import org.larpconnect.tayt.common.id.PublicUserId;

/**
 * Validated AIP-122 target user segment from {@code /api/v1/users/{user}/...}, distinguishing the
 * programmatic {@code me} alias from an explicit RFC 9562 UUIDv4 {@link PublicUserId}.
 */
@Immutable
public sealed interface UserResourceTarget
    permits UserResourceTarget.Me, UserResourceTarget.ByPublicId {

  /** Programmatic {@code users/me} alias targeting the authenticated caller. */
  @Immutable
  record Me() implements UserResourceTarget {}

  /**
   * Explicit external RFC 9562 UUIDv4 {@code public_id} target.
   *
   * @param publicUserId validated external UUIDv4 user identifier
   */
  @Immutable
  record ByPublicId(PublicUserId publicUserId) implements UserResourceTarget {}
}
