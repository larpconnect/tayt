package org.larpconnect.tayt.api.studio;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.google.errorprone.annotations.Immutable;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Immutable JSON request payload for {@code POST /api/v1/studios}, enforcing closed-object
 * deserialization matching {@code CreateStudioRequest} in {@code openapi.json}.
 *
 * @param displayName required single-line display name for the new Studio
 * @param alias required non-UUID lowercase kebab-case Studio alias
 * @param description optional multi-line Studio description (omitted or blank leaves unset)
 * @param ownerEmail optional verified email of an existing User to designate as initial Studio
 *     Admin (Instance Admin only; mutually exclusive with {@code inviteToken})
 * @param inviteToken optional single-use 256-bit Base64URL Studio magic-link invite token (mutually
 *     exclusive with {@code ownerEmail})
 */
@Immutable
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"displayName", "alias", "description", "ownerEmail", "inviteToken"})
@JsonDeserialize(using = CreateStudioRequestDeserializer.class)
public record CreateStudioRequest(
    @Nullable String displayName,
    @Nullable String alias,
    @Nullable String description,
    @Nullable String ownerEmail,
    @Nullable String inviteToken) {

  @Override
  public String toString() {
    return "CreateStudioRequest[displayName="
        + displayName
        + ", alias="
        + alias
        + ", description="
        + description
        + ", ownerEmail="
        + ownerEmail
        + ", inviteToken=[REDACTED]]";
  }
}
