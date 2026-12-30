package org.larpconnect.tayt.server.studio;

import java.time.Instant;
import java.util.Optional;
import org.larpconnect.tayt.common.id.StudioInviteId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.studio.CreateStudioInviteCommand;
import org.larpconnect.tayt.database.studio.CreateStudioInviteOutcome;
import org.larpconnect.tayt.database.studio.RevokeStudioInviteOutcome;
import org.larpconnect.tayt.database.studio.StudioInvitePageResult;
import org.larpconnect.tayt.database.studio.StudioInviteRepository;
import org.larpconnect.tayt.server.auth.AdminAuthBulkhead;
import org.springframework.resilience.annotation.ConcurrencyLimit;

/**
 * Default {@link StudioInviteBulkhead} enforcing a class-level {@link ConcurrencyLimit} permit cap
 * strictly below {@code tayt.auth.admin.max-concurrency} before delegating into {@link
 * AdminAuthBulkhead}.
 */
@ConcurrencyLimit(
    limitString = "${tayt.studios.invites.max-concurrency:1}",
    policy = ConcurrencyLimit.ThrottlePolicy.REJECT)
final class DefaultStudioInviteBulkhead implements StudioInviteBulkhead {
  private final AdminAuthBulkhead adminAuthBulkhead;
  private final StudioInviteRepository studioInviteRepository;

  private DefaultStudioInviteBulkhead(
      AdminAuthBulkhead adminAuthBulkhead, StudioInviteRepository studioInviteRepository) {
    this.adminAuthBulkhead = adminAuthBulkhead;
    this.studioInviteRepository = studioInviteRepository;
  }

  static DefaultStudioInviteBulkhead create(
      AdminAuthBulkhead adminAuthBulkhead, StudioInviteRepository studioInviteRepository) {
    return new DefaultStudioInviteBulkhead(adminAuthBulkhead, studioInviteRepository);
  }

  @Override
  public CreateStudioInviteOutcome createInvite(CreateStudioInviteCommand command) {
    return adminAuthBulkhead.execute(() -> studioInviteRepository.createInvite(command));
  }

  @Override
  public StudioInvitePageResult listInvites(
      UserId actorUserId, int pageSize, Optional<String> pageToken, Instant now) {
    return adminAuthBulkhead.execute(
        () -> studioInviteRepository.listInvites(actorUserId, pageSize, pageToken, now));
  }

  @Override
  public RevokeStudioInviteOutcome revokeInvite(
      UserId actorUserId, StudioInviteId inviteId, Instant revokedAt) {
    return adminAuthBulkhead.execute(
        () -> studioInviteRepository.revokeInvite(actorUserId, inviteId, revokedAt));
  }
}
