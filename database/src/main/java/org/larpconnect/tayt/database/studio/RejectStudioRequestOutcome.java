package org.larpconnect.tayt.database.studio;

import com.google.errorprone.annotations.Immutable;

/**
 * Exhaustive sealed outcome of Instance Admin Studio request rejection executed on
 * {@code @AdminDatabase} by {@link StudioRequestRepository#rejectRequest}.
 */
@Immutable
public sealed interface RejectStudioRequestOutcome
    permits RejectStudioRequestOutcome.Rejected,
        RejectStudioRequestOutcome.NotInstanceAdmin,
        RejectStudioRequestOutcome.NotFound,
        RejectStudioRequestOutcome.AlreadyTerminal {

  /**
   * Open-alias and cross-table {@code reserved_studio_aliases} rows were deleted and {@code
   * studio_request_rejections}, {@code studio_request_rejection_actors}, and optional shared and
   * private rejection reason rows were committed atomically.
   *
   * @param request admin-scoped {@link AdminStudioRequestRecord} in {@link
   *     StudioRequestStatus#REJECTED}
   */
  @Immutable
  record Rejected(AdminStudioRequestRecord request) implements RejectStudioRequestOutcome {}

  /** The acting User does not hold an active {@code tayt_admin.instance_admins} grant. */
  @Immutable
  record NotInstanceAdmin() implements RejectStudioRequestOutcome {}

  /** No {@code tayt_admin.studio_requests} row matches the requested UUIDv7 identifier. */
  @Immutable
  record NotFound() implements RejectStudioRequestOutcome {}

  /**
   * The target Studio request is no longer {@code PENDING} (already {@code APPROVED}, {@code
   * REJECTED}, or {@code CANCELLED}).
   */
  @Immutable
  record AlreadyTerminal() implements RejectStudioRequestOutcome {}
}
