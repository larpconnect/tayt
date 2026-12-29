package org.larpconnect.tayt.server.studio;

import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.studio.StudioPageResult;
import org.larpconnect.tayt.database.studio.StudioRecord;
import org.larpconnect.tayt.database.studio.StudioRepository;
import org.springframework.resilience.annotation.ConcurrencyLimit;

/**
 * Default {@link StudioReadBulkhead} sharing one class-level {@link ConcurrencyLimit} permit pool
 * across all authenticated {@code GET /api/v1/studios} and {@code GET /api/v1/studios/{studio}}
 * reads on {@code tayt_user}.
 */
@ConcurrencyLimit(
    limitString = "${tayt.studios.max-concurrency:3}",
    policy = ConcurrencyLimit.ThrottlePolicy.REJECT)
final class DefaultStudioReadBulkhead implements StudioReadBulkhead {
  private final StudioRepository delegate;

  private DefaultStudioReadBulkhead(StudioRepository delegate) {
    this.delegate = delegate;
  }

  static DefaultStudioReadBulkhead create(StudioRepository delegate) {
    return new DefaultStudioReadBulkhead(delegate);
  }

  @Override
  public StudioPageResult listStudios(
      UserId viewerUserId, boolean mineOnly, int pageSize, @Nullable String pageToken) {
    return delegate.listStudios(viewerUserId, mineOnly, pageSize, pageToken);
  }

  @Override
  public Optional<StudioRecord> findStudioByPublicId(UserId viewerUserId, PublicStudioId publicId) {
    return delegate.findStudioByPublicId(viewerUserId, publicId);
  }

  @Override
  public Optional<StudioRecord> findStudioByAlias(UserId viewerUserId, StudioAlias alias) {
    return delegate.findStudioByAlias(viewerUserId, alias);
  }
}
