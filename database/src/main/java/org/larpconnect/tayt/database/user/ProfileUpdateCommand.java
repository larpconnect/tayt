package org.larpconnect.tayt.database.user;

import com.google.errorprone.annotations.Immutable;
import java.util.Optional;

/**
 * Immutable masked profile mutation command applied atomically across {@code
 * tayt_user.user_profiles}, {@code tayt_user.user_profile_pronouns}, and {@code
 * tayt_user.user_profile_backgrounds}.
 *
 * @param displayName optional trimmed single-line display name ({@code 1..200} characters) when
 *     masked for update
 * @param pronouns three-state mutation for optional single-line pronouns ({@code 1..100} characters
 *     when set)
 * @param background three-state mutation for optional {@code \n}-normalized multi-line background
 *     bio ({@code 1..2000} characters when set)
 */
@Immutable
public record ProfileUpdateCommand(
    Optional<String> displayName, OptionalTextMutation pronouns, OptionalTextMutation background) {
  /** Validates and normalizes masked display name, pronouns, and background mutations. */
  public ProfileUpdateCommand {
    displayName = UserDatabaseSupport.normalizeOptionalDisplayName(displayName);
    pronouns =
        UserDatabaseSupport.normalizeOptionalSingleLineMutation(
            "pronouns", pronouns, UserDatabaseSupport.MAX_PRONOUNS_LENGTH);
    background =
        UserDatabaseSupport.normalizeOptionalMultilineMutation(
            "background", background, UserDatabaseSupport.MAX_BACKGROUND_LENGTH);
  }

  /**
   * Returns {@code true} when no field is scheduled for update or deletion.
   *
   * @return {@code true} if this command performs no mutations
   */
  public boolean isNoOp() {
    return displayName.isEmpty()
        && pronouns instanceof OptionalTextMutation.Unchanged
        && background instanceof OptionalTextMutation.Unchanged;
  }
}
