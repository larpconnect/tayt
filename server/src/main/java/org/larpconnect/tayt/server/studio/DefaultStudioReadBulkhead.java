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
import org.springframework.resilience.annotation.ConcurrencyLimit;

/**
 * Default {@link StudioReadBulkhead} sharing one class-level {@link ConcurrencyLimit} permit pool
 * across all authenticated {@code GET /api/v1/studios}, {@code GET /api/v1/studios/{studio}}, and
 * {@code GET /api/v1/studioRequests?mine=true} reads on {@code tayt_user}.
 */
@ConcurrencyLimit(
    limitString = "${tayt.studios.max-concurrency:3}",
    policy = ConcurrencyLimit.ThrottlePolicy.REJECT)
final class DefaultStudioReadBulkhead implements StudioReadBulkhead {
  private final StudioRepository studioRepository;
  private final StudioRequestRepository studioRequestRepository;

  private DefaultStudioReadBulkhead(
      StudioRepository studioRepository, StudioRequestRepository studioRequestRepository) {
    this.studioRepository = studioRepository;
    this.studioRequestRepository = studioRequestRepository;
  }

  static DefaultStudioReadBulkhead create(
      StudioRepository studioRepository, StudioRequestRepository studioRequestRepository) {
    return new DefaultStudioReadBulkhead(studioRepository, studioRequestRepository);
  }

  @Override
  public StudioPageResult listStudios(
      UserId viewerUserId, boolean mineOnly, int pageSize, @Nullable String pageToken) {
    return studioRepository.listStudios(viewerUserId, mineOnly, pageSize, pageToken);
  }

  @Override
  public Optional<StudioRecord> findStudioByPublicId(UserId viewerUserId, PublicStudioId publicId) {
    return studioRepository.findStudioByPublicId(viewerUserId, publicId);
  }

  @Override
  public Optional<StudioRecord> findStudioByAlias(UserId viewerUserId, StudioAlias alias) {
    return studioRepository.findStudioByAlias(viewerUserId, alias);
  }

  @Override
  public StudioRequestOwnPageResult listOwnStudioRequests(
      UserId viewerUserId,
      Optional<StudioRequestStatus> statusFilter,
      int pageSize,
      Optional<String> pageToken) {
    return studioRequestRepository.listOwnRequests(viewerUserId, statusFilter, pageSize, pageToken);
  }
}
