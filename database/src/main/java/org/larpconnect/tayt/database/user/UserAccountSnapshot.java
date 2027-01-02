package org.larpconnect.tayt.database.user;

import com.google.errorprone.annotations.Immutable;
import java.util.Locale;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.UserId;

/**
 * Immutable userland snapshot combining internal UUIDv7 {@code id}, external UUIDv4 {@code
 * publicId}, portable profile {@code displayName}, normalized {@code primaryEmail}, {@code
 * onboardingCompleted} status, own-row {@code instanceAdmin} privilege, {@code ownedStudioCount},
 * and {@code openRequestCount}.
 *
 * @param id internal UUIDv7 User primary key ({@code tayt_user.users.id})
 * @param publicId external UUIDv4 public identifier ({@code tayt_user.users.public_id})
 * @param displayName portable profile display name ({@code tayt_user.user_profiles.display_name})
 * @param primaryEmail normalized lowercase primary email ({@code tayt_user.user_emails.email})
 * @param onboardingCompleted whether a row exists in {@code tayt_admin.user_onboarding_completions}
 * @param instanceAdmin whether an own-row grant exists in {@code tayt_admin.instance_admins}
 * @param ownedStudioCount count of own-row Studio ownership grants in {@code
 *     tayt_user.studio_admins}
 * @param openRequestCount count of own-row open Studio requests in {@code
 *     tayt_admin.studio_request_open_aliases}
 */
@Immutable
public record UserAccountSnapshot(
    UserId id,
    PublicUserId publicId,
    String displayName,
    String primaryEmail,
    boolean onboardingCompleted,
    boolean instanceAdmin,
    int ownedStudioCount,
    int openRequestCount) {
  /**
   * Validates and normalizes non-blank profile/email attributes and non-negative studio and open
   * request counts.
   */
  public UserAccountSnapshot {
    displayName = UserDatabaseSupport.requireNonBlankStripped("displayName", displayName);
    primaryEmail =
        UserDatabaseSupport.requireNonBlankStripped("primaryEmail", primaryEmail)
            .toLowerCase(Locale.ROOT);
    ownedStudioCount =
        UserDatabaseSupport.requireNonNegativeCount("ownedStudioCount", ownedStudioCount);
    openRequestCount =
        UserDatabaseSupport.requireNonNegativeCount("openRequestCount", openRequestCount);
  }
}
