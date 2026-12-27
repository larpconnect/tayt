package org.larpconnect.tayt.api.profile;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.google.errorprone.annotations.Immutable;
import java.time.Instant;

/**
 * Immutable JSON response payload for {@code POST /api/v1/users/{user}:completeOnboarding}
 * (AIP-136), matching the closed {@code CompleteOnboardingResponse} schema in {@code openapi.json}.
 *
 * @param profile updated canonical Profile singleton resource
 * @param completeTime RFC 3339 UTC timestamp when onboarding was first completed (AIP-142)
 */
@Immutable
@JsonPropertyOrder({"profile", "completeTime"})
public record CompleteOnboardingResponse(
    ProfileResponse profile, @JsonFormat(shape = JsonFormat.Shape.STRING) Instant completeTime) {}
