package org.larpconnect.tayt.api.studio;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.google.errorprone.annotations.Immutable;

/**
 * Immutable JSON response payload returned once by {@code POST /api/v1/studioInvites}, matching the
 * closed {@code CreateStudioInviteResponse} schema in {@code openapi.json}.
 *
 * @param studioInvite canonical audit projection of the newly minted Studio invite
 * @param inviteToken one-time 43-character unpadded Base64URL raw magic-link invite token
 */
@Immutable
@JsonPropertyOrder({"studioInvite", "inviteToken"})
public record CreateStudioInviteResponse(StudioInviteResponse studioInvite, String inviteToken) {

  /** Validates raw {@code inviteToken} syntax. */
  public CreateStudioInviteResponse {
    StudioValidationSupport.requireInviteToken(inviteToken);
  }

  @Override
  public String toString() {
    return "CreateStudioInviteResponse[studioInvite=" + studioInvite + ", inviteToken=[REDACTED]]";
  }
}
