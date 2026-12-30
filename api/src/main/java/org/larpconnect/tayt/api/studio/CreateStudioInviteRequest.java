package org.larpconnect.tayt.api.studio;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.google.errorprone.annotations.Immutable;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Immutable JSON request payload for {@code POST /api/v1/studioInvites}, enforcing closed-object
 * deserialization matching {@code CreateStudioInviteRequest} in {@code openapi.json}.
 *
 * @param restrictedEmail optional verified email restricting who may redeem the invite (omitted or
 *     blank creates an unrestricted invite)
 * @param label optional single-line admin-only audit label (trimmed 1..255 chars; omitted or blank
 *     leaves label unset)
 */
@Immutable
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"restrictedEmail", "label"})
@JsonDeserialize(using = CreateStudioInviteRequestDeserializer.class)
public record CreateStudioInviteRequest(@Nullable String restrictedEmail, @Nullable String label) {}
