package org.larpconnect.tayt.database.studio;

import com.google.errorprone.annotations.Immutable;
import java.time.Instant;
import java.util.Optional;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioRequestId;
import org.larpconnect.tayt.common.id.UserId;

/**
 * Immutable command carrying validated inputs and quota settings for atomic {@code @AdminDatabase}
 * Studio approval request submission.
 *
 * @param actorUserId internal UUIDv7 identifier of the authenticated requesting User
 * @param requestId fresh RFC 9562 UUIDv7 primary key for the new Studio request
 * @param displayName trimmed single-line Studio display name ({@code 1..120} characters)
 * @param alias validated non-UUID {@code [a-z]} kebab-case requested Studio alias
 * @param description optional {@code \n}-normalized public Studio description ({@code <= 2000}
 *     characters; blank treated as absent)
 * @param requestNote optional {@code \n}-normalized note to Instance Admins ({@code <= 1000}
 *     characters; blank treated as absent)
 * @param registrationMode active Studio registration mode (must be {@link
 *     StudioCreationMode#ADMIN_APPROVAL} to allow submission)
 * @param maxOpenRequestsPerUser positive per-User open Studio request cap
 * @param maxOwnedStudiosPerUser positive per-User combined owned Studio + open request cap
 * @param now UTC submission timestamp applied to persisted rows
 */
@Immutable
public record CreateStudioRequestCommand(
    UserId actorUserId,
    StudioRequestId requestId,
    String displayName,
    StudioAlias alias,
    Optional<String> description,
    Optional<String> requestNote,
    StudioCreationMode registrationMode,
    int maxOpenRequestsPerUser,
    int maxOwnedStudiosPerUser,
    Instant now) {
  /** Normalizes display name, optional description/note, and positive quota caps. */
  public CreateStudioRequestCommand {
    displayName = StudioDatabaseSupport.normalizeDisplayName(displayName);
    description = StudioDatabaseSupport.normalizeOptionalDescription(description);
    requestNote = StudioRequestDatabaseSupport.normalizeOptionalRequestNote(requestNote);
    maxOpenRequestsPerUser =
        StudioDatabaseSupport.requirePositiveInt("maxOpenRequestsPerUser", maxOpenRequestsPerUser);
    maxOwnedStudiosPerUser =
        StudioDatabaseSupport.requirePositiveInt("maxOwnedStudiosPerUser", maxOwnedStudiosPerUser);
  }
}
