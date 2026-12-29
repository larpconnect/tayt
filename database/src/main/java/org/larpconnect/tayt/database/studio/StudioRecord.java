package org.larpconnect.tayt.database.studio;

import com.google.errorprone.annotations.Immutable;
import java.time.Instant;
import java.util.Optional;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioId;

/**
 * Immutable Studio projection combining {@code tayt_user.studios}, optional {@code 1:0..1} {@code
 * tayt_user.studio_descriptions}, and the viewer's own-row {@code tayt_user.studio_admins} status.
 *
 * @param id internal UUIDv7 Studio primary key ({@code tayt_user.studios.id})
 * @param publicId external UUIDv4 public identifier ({@code tayt_user.studios.public_id})
 * @param alias validated non-UUID {@code [a-z]} kebab-case alias ({@code tayt_user.studios.alias})
 * @param displayName trimmed single-line Studio display name ({@code
 *     tayt_user.studios.display_name})
 * @param description optional {@code \n}-normalized Studio description ({@code
 *     tayt_user.studio_descriptions.description})
 * @param viewerIsStudioAdmin whether the viewing User is a Studio Admin for this Studio
 * @param createTime Studio creation timestamp ({@code tayt_user.studios.created_at})
 * @param updateTime greatest update timestamp across {@code studios} and {@code
 *     studio_descriptions}
 */
@Immutable
public record StudioRecord(
    StudioId id,
    PublicStudioId publicId,
    StudioAlias alias,
    String displayName,
    Optional<String> description,
    boolean viewerIsStudioAdmin,
    Instant createTime,
    Instant updateTime) {
  /** Validates display name, optional description, and timestamp ordering invariants. */
  public StudioRecord {
    displayName = StudioDatabaseSupport.normalizeDisplayName(displayName);
    description = StudioDatabaseSupport.normalizeOptionalDescription(description);
    StudioDatabaseSupport.requireUpdateTimeNotBeforeCreateTime(createTime, updateTime);
  }
}
