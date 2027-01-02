package org.larpconnect.tayt.api.auth;

import static com.google.common.base.Preconditions.checkArgument;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.google.errorprone.annotations.Immutable;

/**
 * Immutable JSON payload summarizing the instance-level Studio registration policy and the
 * authenticated User's current Studio ownership and open-request quotas, matching {@code
 * StudioRegistrationPolicy} in {@code openapi.json}.
 *
 * @param mode active Studio registration mode ({@code ADMIN_ONLY}, {@code INVITE_ONLY}, {@code
 *     ADMIN_APPROVAL}, or {@code SELF_SERVE})
 * @param maxOwnedStudiosPerUser positive per-User Studio ownership limit (at least {@code 1})
 * @param ownedStudioCount non-negative number of Studios currently owned by the caller
 * @param canCreateStudio whether the authenticated User can currently create a new Studio directly
 * @param maxOpenRequestsPerUser positive per-User concurrent {@code PENDING} Studio request limit
 *     (at least {@code 1})
 * @param openRequestCount non-negative number of {@code PENDING} Studio requests currently held by
 *     the caller
 * @param canRequestStudio whether the authenticated User can currently submit a new Studio approval
 *     request
 */
@Immutable
@JsonPropertyOrder({
  "mode",
  "maxOwnedStudiosPerUser",
  "ownedStudioCount",
  "canCreateStudio",
  "maxOpenRequestsPerUser",
  "openRequestCount",
  "canRequestStudio"
})
public record StudioRegistrationPolicyResponse(
    StudioRegistrationMode mode,
    int maxOwnedStudiosPerUser,
    int ownedStudioCount,
    boolean canCreateStudio,
    int maxOpenRequestsPerUser,
    int openRequestCount,
    boolean canRequestStudio) {

  /** Validates positive quota limits and non-negative owned Studio and open request counts. */
  public StudioRegistrationPolicyResponse {
    checkArgument(
        maxOwnedStudiosPerUser >= 1,
        "maxOwnedStudiosPerUser must be at least 1: %s",
        maxOwnedStudiosPerUser);
    checkArgument(
        ownedStudioCount >= 0, "ownedStudioCount must not be negative: %s", ownedStudioCount);
    checkArgument(
        maxOpenRequestsPerUser >= 1,
        "maxOpenRequestsPerUser must be at least 1: %s",
        maxOpenRequestsPerUser);
    checkArgument(
        openRequestCount >= 0, "openRequestCount must not be negative: %s", openRequestCount);
  }
}
