package org.larpconnect.tayt.server.studio;

import java.time.Instant;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.studio.InspectStudioInviteOutcome;
import org.larpconnect.tayt.database.studio.StudioInviteRepository;
import org.larpconnect.tayt.server.auth.AdminAuthBulkhead;
import org.springframework.resilience.annotation.ConcurrencyLimit;

/**
 * Default {@link StudioInviteInspectBulkhead} enforcing a class-level {@link ConcurrencyLimit}
 * permit cap strictly below {@code tayt.auth.admin.max-concurrency} before delegating into {@link
 * AdminAuthBulkhead}.
 */
@ConcurrencyLimit(
    limitString = "${tayt.studios.invites.inspect.max-concurrency:1}",
    policy = ConcurrencyLimit.ThrottlePolicy.REJECT)
final class DefaultStudioInviteInspectBulkhead implements StudioInviteInspectBulkhead {
  private final AdminAuthBulkhead adminAuthBulkhead;
  private final StudioInviteRepository studioInviteRepository;

  private DefaultStudioInviteInspectBulkhead(
      AdminAuthBulkhead adminAuthBulkhead, StudioInviteRepository studioInviteRepository) {
    this.adminAuthBulkhead = adminAuthBulkhead;
    this.studioInviteRepository = studioInviteRepository;
  }

  static DefaultStudioInviteInspectBulkhead create(
      AdminAuthBulkhead adminAuthBulkhead, StudioInviteRepository studioInviteRepository) {
    return new DefaultStudioInviteInspectBulkhead(adminAuthBulkhead, studioInviteRepository);
  }

  @Override
  public InspectStudioInviteOutcome inspectInvite(
      UserId callerUserId, String tokenHashBase64Url, Instant now) {
    return adminAuthBulkhead.execute(
        () -> studioInviteRepository.inspectInvite(callerUserId, tokenHashBase64Url, now));
  }
}
