package org.larpconnect.tayt.database.studio;

import com.google.errorprone.annotations.Immutable;
import java.time.Instant;
import java.util.Optional;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioId;
import org.larpconnect.tayt.common.id.UserId;

/**
 * Immutable command carrying all validated inputs and policy parameters for atomic
 * {@code @AdminDatabase} Studio creation.
 *
 * @param actorUserId internal UUIDv7 identifier of the authenticated User invoking creation
 * @param studioId fresh internal UUIDv7 primary key for the new Studio
 * @param publicStudioId fresh external UUIDv4 public identifier for the new Studio
 * @param displayName trimmed single-line Studio display name ({@code 1..120} characters)
 * @param alias validated non-UUID {@code [a-z]} kebab-case Studio alias
 * @param description optional multi-line Studio description (blank treated as absent)
 * @param ownerEmail optional normalized lowercase email designating an existing verified owner
 *     (permitted only for Instance Admins)
 * @param allowSelfServe whether self-serve creation is enabled for onboarded regular Users
 * @param maxOwnedStudiosPerUser positive per-User Studio ownership limit for regular Users
 * @param now UTC creation timestamp applied to persisted rows
 */
@Immutable
public record CreateStudioCommand(
    UserId actorUserId,
    StudioId studioId,
    PublicStudioId publicStudioId,
    String displayName,
    StudioAlias alias,
    Optional<String> description,
    Optional<String> ownerEmail,
    boolean allowSelfServe,
    int maxOwnedStudiosPerUser,
    Instant now) {
  /** Normalizes display name, description, optional owner email, and positive ownership quota. */
  public CreateStudioCommand {
    displayName = StudioDatabaseSupport.normalizeDisplayName(displayName);
    description = StudioDatabaseSupport.normalizeOptionalDescription(description);
    ownerEmail = StudioDatabaseSupport.normalizeOptionalEmail("ownerEmail", ownerEmail);
    maxOwnedStudiosPerUser =
        StudioDatabaseSupport.requirePositiveInt("maxOwnedStudiosPerUser", maxOwnedStudiosPerUser);
  }
}
