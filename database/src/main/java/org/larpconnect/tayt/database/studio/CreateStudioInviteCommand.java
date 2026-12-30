package org.larpconnect.tayt.database.studio;

import com.google.errorprone.annotations.Immutable;
import java.time.Instant;
import java.util.Optional;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.StudioInviteId;
import org.larpconnect.tayt.common.id.UserId;

/**
 * Immutable validated command for minting a single-use Studio magic-link invite inside {@code
 * tayt_admin}.
 *
 * <p>Stores the 32-byte {@code SHA-256} token digest as a canonical unpadded Base64URL string for
 * strict immutability and redacts it from {@link #toString()}.
 *
 * @param inviteId fresh RFC 9562 UUIDv7 identifier for {@code tayt_admin.studio_invites.id}
 * @param tokenHashBase64Url canonical unpadded Base64URL encoding of the 32-byte {@code SHA-256}
 *     digest of the raw invite token
 * @param createdByUserId internal UUIDv7 identifier of the Instance Admin minting the invite
 * @param restrictedEmail optional normalized lowercase verified email restriction
 * @param label optional trimmed single-line administrative label ({@code 1..255} characters; blank
 *     treated as absent)
 * @param createTime UTC creation timestamp
 * @param expireTime UTC expiry timestamp strictly after {@code createTime}
 */
@Immutable
public record CreateStudioInviteCommand(
    StudioInviteId inviteId,
    String tokenHashBase64Url,
    UserId createdByUserId,
    Optional<String> restrictedEmail,
    Optional<String> label,
    Instant createTime,
    Instant expireTime) {
  /** Validates the token digest, optional attributes, and expiry ordering. */
  public CreateStudioInviteCommand {
    tokenHashBase64Url =
        StudioInviteDatabaseSupport.requireSha256Base64Url(
            "tokenHashBase64Url", tokenHashBase64Url);
    restrictedEmail =
        StudioDatabaseSupport.normalizeOptionalEmail("restrictedEmail", restrictedEmail);
    label = StudioInviteDatabaseSupport.normalizeOptionalLabel(label);
    StudioInviteDatabaseSupport.requireExpireTimeAfterCreateTime(createTime, expireTime);
  }

  /**
   * Decodes the canonical Base64URL token digest into a fresh 32-byte array for {@code BYTEA}
   * parameter binding.
   *
   * @return defensive 32-byte {@code SHA-256} token digest copy
   */
  public byte[] tokenHashBytes() {
    return TokenDigests.decodeBase64Url(tokenHashBase64Url);
  }

  /**
   * Returns a string representation with {@code tokenHashBase64Url}, {@code restrictedEmail}, and
   * {@code label} redacted.
   */
  @Override
  public String toString() {
    return "CreateStudioInviteCommand[inviteId="
        + inviteId
        + ", tokenHashBase64Url=[REDACTED]"
        + ", createdByUserId="
        + createdByUserId
        + ", restrictedEmail="
        + restrictedEmail.map(ignored -> "[REDACTED]")
        + ", label="
        + label.map(ignored -> "[REDACTED]")
        + ", createTime="
        + createTime
        + ", expireTime="
        + expireTime
        + "]";
  }
}
