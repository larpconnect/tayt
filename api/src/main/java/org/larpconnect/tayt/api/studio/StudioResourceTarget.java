package org.larpconnect.tayt.api.studio;

import com.google.errorprone.annotations.Immutable;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.StudioAlias;

/**
 * Validated AIP-122 target Studio identifier from {@code /api/v1/studios/{studio}}, unambiguously
 * distinguishing an external RFC 9562 UUIDv4 {@link PublicStudioId} from a non-UUID lowercase
 * kebab-case {@link StudioAlias}.
 */
@Immutable
public sealed interface StudioResourceTarget
    permits StudioResourceTarget.ByPublicId, StudioResourceTarget.ByAlias {

  /**
   * External RFC 9562 UUIDv4 {@code public_id} Studio target.
   *
   * @param publicStudioId validated external UUIDv4 Studio identifier
   */
  @Immutable
  record ByPublicId(PublicStudioId publicStudioId) implements StudioResourceTarget {}

  /**
   * Unique non-UUID lowercase kebab-case {@link StudioAlias} target.
   *
   * @param alias validated non-UUID Studio alias
   */
  @Immutable
  record ByAlias(StudioAlias alias) implements StudioResourceTarget {}
}
