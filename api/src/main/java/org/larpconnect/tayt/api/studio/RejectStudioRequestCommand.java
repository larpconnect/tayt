package org.larpconnect.tayt.api.studio;

import com.google.errorprone.annotations.Immutable;
import java.util.Optional;

/**
 * Validated, normalized command for {@code POST /api/v1/studioRequests/{studioRequest}:reject}
 * passed to {@link StudioRequestService#rejectStudioRequest}.
 *
 * @param sharedReason optional LF-normalized trimmed rejection feedback shared with the requester
 *     (1..500 chars)
 * @param privateReason optional LF-normalized trimmed moderation note visible exclusively to
 *     Instance Admins (1..1000 chars; redacted in {@link #toString()})
 */
@Immutable
public record RejectStudioRequestCommand(
    Optional<String> sharedReason, Optional<String> privateReason) {

  /** Validates optional normalized multiline rejection reasons. */
  public RejectStudioRequestCommand {
    sharedReason.ifPresent(val ->
        StudioValidationSupport.requireNormalizedMultilineField(
            "sharedReason", val, StudioValidationSupport.MAX_SHARED_REJECTION_REASON_LENGTH));
    privateReason.ifPresent(val ->
        StudioValidationSupport.requireNormalizedMultilineField(
            "privateReason", val, StudioValidationSupport.MAX_PRIVATE_REJECTION_REASON_LENGTH));
  }

  @Override
  public String toString() {
    return "RejectStudioRequestCommand[sharedReason="
        + sharedReason
        + ", privateReason="
        + (privateReason.isEmpty() ? "Optional.empty" : "[REDACTED]")
        + "]";
  }
}
