package org.larpconnect.tayt.api.studio;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.google.errorprone.annotations.Immutable;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Immutable JSON request payload for {@code POST /api/v1/studioRequests}, enforcing closed-object
 * deserialization matching {@code CreateStudioRequestPayload} in {@code openapi.json}.
 *
 * @param displayName required single-line display name for the proposed Studio
 * @param alias required non-UUID lowercase kebab-case Studio alias
 * @param description optional nullable multi-line public Studio description (blank/null omitted)
 * @param requestNote optional nullable multi-line note to Instance Admins (blank/null omitted)
 */
@Immutable
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"displayName", "alias", "description", "requestNote"})
@JsonDeserialize(using = CreateStudioRequestPayloadDeserializer.class)
public record CreateStudioRequestPayload(
    @Nullable String displayName,
    @Nullable String alias,
    @Nullable String description,
    @Nullable String requestNote) {}
