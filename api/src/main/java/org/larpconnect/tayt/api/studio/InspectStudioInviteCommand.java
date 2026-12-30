package org.larpconnect.tayt.api.studio;

import com.google.errorprone.annotations.Immutable;

/**
 * Validated command for {@code POST /api/v1/studioInvites:inspect} passed to {@link
 * StudioInviteService#inspectStudioInvite}.
 *
 * @param inviteToken non-blank printable candidate invite token (1..128 chars, no control chars)
 */
@Immutable
public record InspectStudioInviteCommand(String inviteToken) {

  /** Validates candidate {@code inviteToken} length and control-character hygiene. */
  public InspectStudioInviteCommand {
    StudioValidationSupport.requireInspectInviteToken(inviteToken);
  }

  @Override
  public String toString() {
    return "InspectStudioInviteCommand[inviteToken=[REDACTED]]";
  }
}
