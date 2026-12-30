package org.larpconnect.tayt.api.studio;

import static com.google.common.base.Preconditions.checkArgument;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.google.errorprone.annotations.Immutable;
import java.time.Instant;
import org.jspecify.annotations.Nullable;

/**
 * Non-PII immutable JSON response payload for {@code POST /api/v1/studioInvites:inspect}, matching
 * the closed {@code InspectStudioInviteResponse} schema in {@code openapi.json}.
 *
 * @param status non-PII preflight inspection outcome
 * @param expireTime RFC 3339 UTC expiration timestamp (present if and only if {@code status ==
 *     USABLE}; omitted from JSON when {@code null})
 */
@Immutable
@JsonInclude(JsonInclude.Include.NON_NULL)
@JsonPropertyOrder({"status", "expireTime"})
public record InspectStudioInviteResponse(
    StudioInviteInspectionStatus status,
    @JsonFormat(shape = JsonFormat.Shape.STRING) @Nullable Instant expireTime) {

  /** Validates that {@code expireTime} is present if and only if {@code status == USABLE}. */
  public InspectStudioInviteResponse {
    checkArgument(
        (status == StudioInviteInspectionStatus.USABLE) == (expireTime != null),
        "expireTime must be present if and only if status is USABLE");
  }
}
