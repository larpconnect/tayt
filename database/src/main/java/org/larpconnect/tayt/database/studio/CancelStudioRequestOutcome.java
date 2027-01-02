package org.larpconnect.tayt.database.studio;

import com.google.errorprone.annotations.Immutable;

/**
 * Exhaustive sealed outcome of requester Studio request cancellation executed on
 * {@code @AdminDatabase} by {@link StudioRequestRepository#cancelRequest}.
 */
@Immutable
public sealed interface CancelStudioRequestOutcome
    permits CancelStudioRequestOutcome.Cancelled,
        CancelStudioRequestOutcome.NotFound,
        CancelStudioRequestOutcome.NotRequestOwner,
        CancelStudioRequestOutcome.AlreadyTerminal {

  /**
   * Request open-alias and cross-table {@code reserved_studio_aliases} rows were deleted and {@code
   * tayt_admin.studio_request_cancellations} was recorded atomically.
   *
   * @param request requester-scoped {@link StudioRequestRecord} in {@link
   *     StudioRequestStatus#CANCELLED}
   */
  @Immutable
  record Cancelled(StudioRequestRecord request) implements CancelStudioRequestOutcome {}

  /** No {@code tayt_admin.studio_requests} row matches the requested UUIDv7 identifier. */
  @Immutable
  record NotFound() implements CancelStudioRequestOutcome {}

  /**
   * The target Studio request belongs to a different {@code requested_by_user_id} than the acting
   * User.
   */
  @Immutable
  record NotRequestOwner() implements CancelStudioRequestOutcome {}

  /**
   * The target Studio request is no longer {@code PENDING} (already {@code APPROVED}, {@code
   * REJECTED}, or {@code CANCELLED}).
   */
  @Immutable
  record AlreadyTerminal() implements CancelStudioRequestOutcome {}
}
