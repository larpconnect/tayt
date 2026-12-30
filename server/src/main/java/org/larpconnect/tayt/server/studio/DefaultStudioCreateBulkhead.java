package org.larpconnect.tayt.server.studio;

import org.larpconnect.tayt.database.studio.CreateStudioCommand;
import org.larpconnect.tayt.database.studio.CreateStudioOutcome;
import org.larpconnect.tayt.database.studio.StudioRepository;
import org.larpconnect.tayt.server.auth.AdminAuthBulkhead;
import org.springframework.resilience.annotation.ConcurrencyLimit;

/**
 * Default {@link StudioCreateBulkhead} enforcing a class-level {@link ConcurrencyLimit} permit cap
 * strictly below {@code tayt.auth.admin.max-concurrency} before delegating into {@link
 * AdminAuthBulkhead}.
 */
@ConcurrencyLimit(
    limitString = "${tayt.studios.create.max-concurrency:1}",
    policy = ConcurrencyLimit.ThrottlePolicy.REJECT)
final class DefaultStudioCreateBulkhead implements StudioCreateBulkhead {
  private final AdminAuthBulkhead adminAuthBulkhead;
  private final StudioRepository studioRepository;

  private DefaultStudioCreateBulkhead(
      AdminAuthBulkhead adminAuthBulkhead, StudioRepository studioRepository) {
    this.adminAuthBulkhead = adminAuthBulkhead;
    this.studioRepository = studioRepository;
  }

  static DefaultStudioCreateBulkhead create(
      AdminAuthBulkhead adminAuthBulkhead, StudioRepository studioRepository) {
    return new DefaultStudioCreateBulkhead(adminAuthBulkhead, studioRepository);
  }

  @Override
  public CreateStudioOutcome createStudio(CreateStudioCommand command) {
    return adminAuthBulkhead.execute(() -> studioRepository.createStudio(command));
  }
}
