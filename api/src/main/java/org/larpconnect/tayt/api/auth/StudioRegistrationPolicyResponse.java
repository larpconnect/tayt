package org.larpconnect.tayt.api.auth;

import static com.google.common.base.Preconditions.checkArgument;

import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.google.errorprone.annotations.Immutable;

/**
 * Immutable JSON payload summarizing the instance-level Studio registration policy and the
 * authenticated User's current Studio ownership quota, matching {@code StudioRegistrationPolicy} in
 * {@code openapi.json}.
 *
 * @param mode active Studio registration mode ({@code ADMIN_ONLY}, {@code INVITE_ONLY}, or {@code
 *     SELF_SERVE})
 * @param maxOwnedStudiosPerUser positive per-User Studio ownership limit in {@code SELF_SERVE} mode
 *     (at least {@code 1})
 * @param ownedStudioCount non-negative number of Studios currently owned by the caller
 * @param canCreateStudio whether the authenticated User can currently create a new Studio
 */
@Immutable
@JsonPropertyOrder({"mode", "maxOwnedStudiosPerUser", "ownedStudioCount", "canCreateStudio"})
public record StudioRegistrationPolicyResponse(
    StudioRegistrationMode mode,
    int maxOwnedStudiosPerUser,
    int ownedStudioCount,
    boolean canCreateStudio) {

  /** Validates positive quota limit and non-negative owned Studio count. */
  public StudioRegistrationPolicyResponse {
    checkArgument(
        maxOwnedStudiosPerUser >= 1,
        "maxOwnedStudiosPerUser must be at least 1: %s",
        maxOwnedStudiosPerUser);
    checkArgument(
        ownedStudioCount >= 0, "ownedStudioCount must not be negative: %s", ownedStudioCount);
  }
}
