package org.larpconnect.tayt.api.studio;

import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;

/**
 * Port interface decoupling the {@code :api} {@code /api/v1/studios} endpoints from {@code :server}
 * policy enforcement, concurrency bulkheads, and {@code :database} repositories.
 */
public interface StudioService {
  /**
   * Creates a new multi-tenant Studio under the active registration mode, onboarding gate,
   * ownership quota, and optional Instance Admin {@code ownerEmail} delegation.
   */
  CreateStudioResult createStudio(
      TaytAuthenticatedPrincipal principal, CreateStudioCommand command);

  /**
   * Lists Studios visible to the authenticated caller with optional {@code mine} filtering and
   * AIP-158 cursor pagination on {@code @Primary} {@code tayt_user} RLS.
   */
  ListStudiosResult listStudios(
      TaytAuthenticatedPrincipal principal, StudioPageRequest pageRequest);

  /**
   * Retrieves a single Studio by either its external RFC 9562 UUIDv4 {@code public_id} or its
   * non-UUID {@code StudioAlias} on {@code @Primary} {@code tayt_user} RLS.
   */
  GetStudioResult fetchStudio(TaytAuthenticatedPrincipal principal, StudioResourceTarget target);
}
