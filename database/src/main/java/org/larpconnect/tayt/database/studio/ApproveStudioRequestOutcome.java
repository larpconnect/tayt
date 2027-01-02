package org.larpconnect.tayt.database.studio;

import com.google.errorprone.annotations.Immutable;

/**
 * Exhaustive sealed outcome of unconditional Instance Admin Studio request approval executed on
 * {@code @AdminDatabase} by {@link StudioRequestRepository#approveRequest}.
 */
@Immutable
public sealed interface ApproveStudioRequestOutcome
    permits ApproveStudioRequestOutcome.Approved,
        ApproveStudioRequestOutcome.NotInstanceAdmin,
        ApproveStudioRequestOutcome.NotFound,
        ApproveStudioRequestOutcome.AlreadyTerminal {

  /**
   * Open-alias row was deleted while retaining {@code tayt_admin.reserved_studio_aliases}, the live
   * Studio, optional description, and initial Studio Admin grant were inserted, and {@code
   * studio_request_approvals} + {@code studio_request_approval_actors} were committed atomically.
   *
   * @param request admin-scoped {@link AdminStudioRequestRecord} in {@link
   *     StudioRequestStatus#APPROVED}
   */
  @Immutable
  record Approved(AdminStudioRequestRecord request) implements ApproveStudioRequestOutcome {}

  /** The acting User does not hold an active {@code tayt_admin.instance_admins} grant. */
  @Immutable
  record NotInstanceAdmin() implements ApproveStudioRequestOutcome {}

  /** No {@code tayt_admin.studio_requests} row matches the requested UUIDv7 identifier. */
  @Immutable
  record NotFound() implements ApproveStudioRequestOutcome {}

  /**
   * The target Studio request is no longer {@code PENDING} (already {@code APPROVED}, {@code
   * REJECTED}, or {@code CANCELLED}).
   */
  @Immutable
  record AlreadyTerminal() implements ApproveStudioRequestOutcome {}
}
