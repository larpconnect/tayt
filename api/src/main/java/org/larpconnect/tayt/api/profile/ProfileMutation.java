package org.larpconnect.tayt.api.profile;

import com.google.errorprone.annotations.Immutable;
import java.util.Optional;

/**
 * Validated, normalized Profile field mutations produced after AIP-161 {@code updateMask}
 * resolution for {@code PATCH /api/v1/users/{user}/profile} and {@code POST
 * /api/v1/users/{user}:completeOnboarding}.
 *
 * @param displayName updated trimmed single-line display name when masked, or empty when unchanged
 * @param pronouns three-state mutation for optional single-line pronouns
 * @param background three-state mutation for optional LF-normalized multi-line background bio
 */
@Immutable
public record ProfileMutation(
    Optional<String> displayName, OptionalTextChange pronouns, OptionalTextChange background) {

  /** Validates non-blank, length, and control-character invariants on all populated mutations. */
  public ProfileMutation {
    displayName.ifPresent(name ->
        ProfileValidationSupport.requireSingleLineText(
            "displayName", name, ProfileValidationSupport.MAX_DISPLAY_NAME_LENGTH));
    if (pronouns instanceof OptionalTextChange.Set(var value)) {
      ProfileValidationSupport.requireSingleLineText(
          "pronouns", value, ProfileValidationSupport.MAX_PRONOUNS_LENGTH);
    }
    if (background instanceof OptionalTextChange.Set(var value)) {
      ProfileValidationSupport.requireMultilineBackground(value);
    }
  }

  /** Returns {@code true} when no Profile fields are scheduled for mutation. */
  public boolean isNoOp() {
    return displayName.isEmpty()
        && pronouns instanceof OptionalTextChange.Unchanged
        && background instanceof OptionalTextChange.Unchanged;
  }
}
