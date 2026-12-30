package org.larpconnect.tayt.api.studio;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.google.errorprone.annotations.Immutable;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Immutable JSON request payload for {@code POST /api/v1/studioInvites:inspect}, enforcing
 * closed-object deserialization matching {@code InspectStudioInviteRequest} in {@code
 * openapi.json}.
 *
 * @param inviteToken required candidate Studio magic-link invite token to inspect
 */
@Immutable
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"inviteToken"})
@JsonDeserialize(using = InspectStudioInviteRequestDeserializer.class)
public record InspectStudioInviteRequest(@Nullable String inviteToken) {

  @Override
  public String toString() {
    return "InspectStudioInviteRequest[inviteToken=[REDACTED]]";
  }
}
