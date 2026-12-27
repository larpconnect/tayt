package org.larpconnect.tayt.database.user;

import com.google.errorprone.annotations.Immutable;
import java.util.Locale;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.UserId;

/**
 * Immutable userland snapshot combining internal UUIDv7 {@code id}, external UUIDv4 {@code
 * publicId}, portable profile {@code displayName}, normalized {@code primaryEmail}, and {@code
 * onboardingCompleted} status.
 *
 * @param id internal UUIDv7 User primary key ({@code tayt_user.users.id})
 * @param publicId external UUIDv4 public identifier ({@code tayt_user.users.public_id})
 * @param displayName portable profile display name ({@code tayt_user.user_profiles.display_name})
 * @param primaryEmail normalized lowercase primary email ({@code tayt_user.user_emails.email})
 * @param onboardingCompleted whether a row exists in {@code tayt_admin.user_onboarding_completions}
 */
@Immutable
public record UserAccountSnapshot(
    UserId id,
    PublicUserId publicId,
    String displayName,
    String primaryEmail,
    boolean onboardingCompleted) {
  /** Validates and normalizes non-blank profile and email attributes. */
  public UserAccountSnapshot {
    displayName = UserDatabaseSupport.requireNonBlankStripped("displayName", displayName);
    primaryEmail =
        UserDatabaseSupport.requireNonBlankStripped("primaryEmail", primaryEmail)
            .toLowerCase(Locale.ROOT);
  }
}
