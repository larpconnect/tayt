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
 * {@code @AdminDatabase} Studio creation, including optional single-use invite redemption.
 *
 * @param actorUserId internal UUIDv7 identifier of the authenticated User invoking creation
 * @param studioId fresh internal UUIDv7 primary key for the new Studio
 * @param publicStudioId fresh external UUIDv4 public identifier for the new Studio
 * @param displayName trimmed single-line Studio display name ({@code 1..120} characters)
 * @param alias validated non-UUID {@code [a-z]} kebab-case Studio alias
 * @param description optional multi-line Studio description (blank treated as absent)
 * @param ownerEmail optional normalized lowercase email designating an existing verified owner
 *     (permitted only for Instance Admins and mutually exclusive with {@code
 *     inviteTokenHashBase64Url})
 * @param inviteTokenHashBase64Url optional canonical unpadded Base64URL encoding of a 32-byte
 *     {@code SHA-256} Studio invite token digest (mutually exclusive with {@code ownerEmail})
 * @param allowSelfServe whether uninvited self-serve creation is enabled for onboarded regular
 *     Users ({@code true} for {@code SELF_SERVE}, {@code false} for {@code ADMIN_ONLY} and {@code
 *     INVITE_ONLY})
 * @param maxOwnedStudiosPerUser positive per-User Studio ownership limit for uninvited regular
 *     Users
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
    Optional<String> inviteTokenHashBase64Url,
    boolean allowSelfServe,
    int maxOwnedStudiosPerUser,
    Instant now) {
  /**
   * Normalizes display name, optional description, owner email, invite token digest, and positive
   * ownership quota while rejecting combined {@code ownerEmail} and {@code
   * inviteTokenHashBase64Url}.
   */
  public CreateStudioCommand {
    displayName = StudioDatabaseSupport.normalizeDisplayName(displayName);
    description = StudioDatabaseSupport.normalizeOptionalDescription(description);
    ownerEmail = StudioDatabaseSupport.normalizeOptionalEmail("ownerEmail", ownerEmail);
    inviteTokenHashBase64Url =
        StudioInviteDatabaseSupport.normalizeOptionalSha256Base64Url(
            "inviteTokenHashBase64Url", inviteTokenHashBase64Url);
    StudioDatabaseSupport.requireNotBothOwnerEmailAndInviteToken(
        ownerEmail, inviteTokenHashBase64Url);
    maxOwnedStudiosPerUser =
        StudioDatabaseSupport.requirePositiveInt("maxOwnedStudiosPerUser", maxOwnedStudiosPerUser);
  }

  /** Returns a string representation with any invite token digest redacted. */
  @Override
  public String toString() {
    return "CreateStudioCommand[actorUserId="
        + actorUserId
        + ", studioId="
        + studioId
        + ", publicStudioId="
        + publicStudioId
        + ", displayName="
        + displayName
        + ", alias="
        + alias
        + ", description="
        + description
        + ", ownerEmail="
        + ownerEmail
        + ", inviteTokenHashBase64Url="
        + inviteTokenHashBase64Url.map(ignored -> "[REDACTED]")
        + ", allowSelfServe="
        + allowSelfServe
        + ", maxOwnedStudiosPerUser="
        + maxOwnedStudiosPerUser
        + ", now="
        + now
        + "]";
  }
}
