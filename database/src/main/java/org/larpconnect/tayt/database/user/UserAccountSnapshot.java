package org.larpconnect.tayt.database.user;

import com.google.errorprone.annotations.Immutable;
import java.util.Locale;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.UserId;

/**
 * Immutable userland snapshot combining internal UUIDv7 {@code id}, external UUIDv4 {@code
 * publicId}, portable profile {@code displayName}, and normalized {@code primaryEmail}.
 *
 * @param id internal UUIDv7 User primary key ({@code tayt_user.users.id})
 * @param publicId external UUIDv4 public identifier ({@code tayt_user.users.public_id})
 * @param displayName portable profile display name ({@code tayt_user.user_profiles.display_name})
 * @param primaryEmail normalized lowercase primary email ({@code tayt_user.user_emails.email})
 */
@Immutable
public record UserAccountSnapshot(
    UserId id, PublicUserId publicId, String displayName, String primaryEmail) {
  /** Validates and normalizes non-blank profile and email attributes. */
  public UserAccountSnapshot {
    displayName = requireNonBlankTrimmed("displayName", displayName);
    primaryEmail = requireNonBlankTrimmed("primaryEmail", primaryEmail).toLowerCase(Locale.ROOT);
  }

  private static String requireNonBlankTrimmed(String fieldName, String value) {
    var trimmed = value.trim();
    if (trimmed.isEmpty()) {
      throw new IllegalArgumentException(fieldName + " must not be blank");
    }
    return trimmed;
  }
}
