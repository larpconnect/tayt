package org.larpconnect.tayt.api.studio;

import com.google.errorprone.annotations.Immutable;
import java.util.Optional;

/**
 * Validated, normalized command for {@code POST /api/v1/studioInvites} passed to {@link
 * StudioInviteService#createStudioInvite}.
 *
 * @param restrictedEmail optional lowercase normalized verified email required to redeem the invite
 * @param label optional trimmed single-line admin-only audit label (1..255 chars)
 */
@Immutable
public record CreateStudioInviteCommand(Optional<String> restrictedEmail, Optional<String> label) {

  /** Validates optional normalized email and optional trimmed single-line label invariants. */
  public CreateStudioInviteCommand {
    restrictedEmail.ifPresent(StudioValidationSupport::requireNormalizedEmail);
    label.ifPresent(StudioValidationSupport::requireInviteLabel);
  }
}
