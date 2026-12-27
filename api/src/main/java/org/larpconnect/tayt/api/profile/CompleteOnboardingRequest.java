package org.larpconnect.tayt.api.profile;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.google.errorprone.annotations.Immutable;
import org.jspecify.annotations.Nullable;
import tools.jackson.databind.annotation.JsonDeserialize;

/**
 * Immutable JSON request payload for {@code POST /api/v1/users/{user}:completeOnboarding}
 * (AIP-136), enforcing closed-object deserialization matching {@code CompleteOnboardingRequest} in
 * {@code openapi.json}.
 *
 * @param profile required initial Profile field values
 * @param updateMask optional comma-separated AIP-161 camelCase field mask
 */
@Immutable
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"profile", "updateMask"})
@JsonDeserialize(using = CompleteOnboardingRequestDeserializer.class)
public record CompleteOnboardingRequest(
    ProfileUpdateRequest profile, @Nullable String updateMask) {}
