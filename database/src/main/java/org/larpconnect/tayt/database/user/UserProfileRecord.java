package org.larpconnect.tayt.database.user;

import com.google.errorprone.annotations.Immutable;
import java.time.Instant;
import java.util.Optional;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.UserId;

/**
 * Immutable projection of a User's portable profile joining {@code tayt_user.users}, {@code
 * tayt_user.user_profiles}, and optional {@code 1:0..1} projections {@code
 * tayt_user.user_profile_pronouns} and {@code tayt_user.user_profile_backgrounds}.
 *
 * @param userId internal UUIDv7 User primary key ({@code tayt_user.users.id})
 * @param publicId external UUIDv4 public identifier ({@code tayt_user.users.public_id})
 * @param displayName portable profile display name ({@code tayt_user.user_profiles.display_name})
 * @param pronouns optional pronouns ({@code tayt_user.user_profile_pronouns.pronouns})
 * @param background optional {@code \n}-normalized background bio ({@code
 *     tayt_user.user_profile_backgrounds.background})
 * @param updateTime greatest {@code updated_at} timestamp across {@code user_profiles}, {@code
 *     user_profile_pronouns}, and {@code user_profile_backgrounds}
 */
@Immutable
public record UserProfileRecord(
    UserId userId,
    PublicUserId publicId,
    String displayName,
    Optional<String> pronouns,
    Optional<String> background,
    Instant updateTime) {
  /** Validates and normalizes non-blank profile attributes. */
  public UserProfileRecord {
    displayName = UserDatabaseSupport.requireNonBlankStripped("displayName", displayName);
    pronouns = UserDatabaseSupport.normalizeOptionalReadText("pronouns", pronouns);
    background = UserDatabaseSupport.normalizeOptionalReadText("background", background);
  }
}
