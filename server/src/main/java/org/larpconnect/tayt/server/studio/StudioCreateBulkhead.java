package org.larpconnect.tayt.server.studio;

import org.larpconnect.tayt.database.studio.CreateStudioCommand;
import org.larpconnect.tayt.database.studio.CreateStudioOutcome;
import org.larpconnect.tayt.database.studio.StudioRepository;
import org.larpconnect.tayt.server.auth.AdminAuthBulkhead;

/**
 * Request-path bulkhead bounding concurrent {@code POST /api/v1/studios} writes strictly below
 * {@link AdminAuthBulkhead} so bursty Studio creation fails closed with HTTP 503 before it can
 * starve session lookups, OIDC logins/callbacks, or logout revocations.
 */
public interface StudioCreateBulkhead {
  /**
   * Creates a default {@link StudioCreateBulkhead} acquiring its own creation permit before
   * entering {@code adminAuthBulkhead}.
   */
  static StudioCreateBulkhead create(
      AdminAuthBulkhead adminAuthBulkhead, StudioRepository studioRepository) {
    return DefaultStudioCreateBulkhead.create(adminAuthBulkhead, studioRepository);
  }

  /**
   * Executes {@link StudioRepository#createStudio(CreateStudioCommand)} inside both the creation
   * sub-bulkhead and the shared {@link AdminAuthBulkhead}.
   */
  CreateStudioOutcome createStudio(CreateStudioCommand command);
}
