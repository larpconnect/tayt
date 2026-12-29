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
 *     Admin (Instance Admin only)
 */
@Immutable
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"displayName", "alias", "description", "ownerEmail"})
@JsonDeserialize(using = CreateStudioRequestDeserializer.class)
public record CreateStudioRequest(
    @Nullable String displayName,
    @Nullable String alias,
    @Nullable String description,
    @Nullable String ownerEmail) {}
