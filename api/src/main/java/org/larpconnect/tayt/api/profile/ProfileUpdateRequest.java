package org.larpconnect.tayt.api.profile;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.google.errorprone.annotations.Immutable;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Immutable JSON request payload for {@code PATCH /api/v1/users/{user}/profile} and nested inside
 * {@link CompleteOnboardingRequest}, enforcing closed-object deserialization matching {@code
 * ProfileUpdateRequest} in {@code openapi.json}.
 *
 * @param displayName optional single-line display name
 * @param pronouns optional single-line pronouns (empty or omitted clears when masked)
 * @param background optional multi-line background bio (empty or omitted clears when masked)
 */
@Immutable
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"displayName", "pronouns", "background"})
@JsonDeserialize(using = ProfileUpdateRequestDeserializer.class)
public record ProfileUpdateRequest(
    @Nullable String displayName, @Nullable String pronouns, @Nullable String background) {}
