package org.larpconnect.tayt.database.studio;

import com.google.errorprone.annotations.Immutable;
import java.time.Instant;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.StudioId;
import org.larpconnect.tayt.common.id.StudioRequestId;
import org.larpconnect.tayt.common.id.UserId;

/**
 * Immutable command carrying validated identifiers and timestamp for unconditional Instance Admin
 * Studio request approval on {@code @AdminDatabase}.
 *
 * @param actorUserId internal UUIDv7 identifier of the acting Instance Admin
 * @param requestId RFC 9562 UUIDv7 identifier of the {@code PENDING} Studio request to approve
 * @param studioId fresh internal UUIDv7 primary key for the materialized {@code tayt_user.studios}
 *     row
 * @param publicStudioId fresh external UUIDv4 public identifier for the materialized Studio
 * @param now UTC approval timestamp applied to the materialized Studio and approval audit rows
 */
@Immutable
public record ApproveStudioRequestCommand(
    UserId actorUserId,
    StudioRequestId requestId,
    StudioId studioId,
    PublicStudioId publicStudioId,
    Instant now) {}
