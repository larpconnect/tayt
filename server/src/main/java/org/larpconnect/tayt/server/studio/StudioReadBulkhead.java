package org.larpconnect.tayt.server.studio;

import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.studio.StudioPageResult;
import org.larpconnect.tayt.database.studio.StudioRecord;
import org.larpconnect.tayt.database.studio.StudioRepository;
import org.larpconnect.tayt.database.studio.StudioRequestOwnPageResult;
import org.larpconnect.tayt.database.studio.StudioRequestRepository;
import org.larpconnect.tayt.database.studio.StudioRequestStatus;

/**
 * Shared request-path bulkhead wrapping {@code @Primary} {@code tayt_user} RLS Studio directory and
 * own-request reads behind a single class-level {@code @ConcurrencyLimit} permit pool sized
 * strictly below the 10-connection {@code tayt_user} HikariCP pool so {@code GET /api/v1/studios},
 * {@code GET /api/v1/studios/{studio}}, and {@code GET /api/v1/studioRequests?mine=true} share one
 * combined read concurrency cap.
 */
public interface StudioReadBulkhead {
  /**
   * Creates a default {@link StudioReadBulkhead} delegating {@code tayt_user} RLS reads to {@code
   * studioRepository} and {@code studioRequestRepository}.
   */
  static StudioReadBulkhead create(
      StudioRepository studioRepository, StudioRequestRepository studioRequestRepository) {
    return DefaultStudioReadBulkhead.create(studioRepository, studioRequestRepository);
  }

  /** Lists visible Studios for {@code viewerUserId} under {@code tayt_user} RLS. */
  StudioPageResult listStudios(
      UserId viewerUserId, boolean mineOnly, int pageSize, @Nullable String pageToken);

  /** Looks up a single Studio by external UUIDv4 {@code publicId} under {@code tayt_user} RLS. */
  Optional<StudioRecord> findStudioByPublicId(UserId viewerUserId, PublicStudioId publicId);

  /** Looks up a single Studio by canonical {@code alias} under {@code tayt_user} RLS. */
  Optional<StudioRecord> findStudioByAlias(UserId viewerUserId, StudioAlias alias);

  /**
   * Lists the authenticated viewer's own Studio approval requests ({@code mine=true}) under {@code
   * tayt_user} own-row RLS.
   */
  StudioRequestOwnPageResult listOwnStudioRequests(
      UserId viewerUserId,
      Optional<StudioRequestStatus> statusFilter,
      int pageSize,
      Optional<String> pageToken);
}
