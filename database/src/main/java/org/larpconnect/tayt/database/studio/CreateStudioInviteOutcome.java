package org.larpconnect.tayt.database.studio;

import com.google.errorprone.annotations.Immutable;

/**
 * Exhaustive sealed outcome of transactional {@code @AdminDatabase} Studio invite minting executed
 * by {@link StudioInviteRepository#createInvite(CreateStudioInviteCommand)}.
 */
@Immutable
public sealed interface CreateStudioInviteOutcome
    permits CreateStudioInviteOutcome.Created, CreateStudioInviteOutcome.Forbidden {
  /**
   * The Studio invite and any optional email restriction and label rows were committed atomically.
   *
   * @param invite newly persisted {@link StudioInviteRecord} in {@link StudioInviteState#ACTIVE}
   */
  @Immutable
  record Created(StudioInviteRecord invite) implements CreateStudioInviteOutcome {}

  /** The acting User does not hold an active {@code tayt_admin.instance_admins} grant. */
  @Immutable
  record Forbidden() implements CreateStudioInviteOutcome {}
}
