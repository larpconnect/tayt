package org.larpconnect.tayt.database.studio;

import com.google.errorprone.annotations.Immutable;
import java.util.Optional;
import org.larpconnect.tayt.common.id.StudioInviteId;

/**
 * Exhaustive sealed outcome of atomic {@code @AdminDatabase} Studio creation executed by {@link
 * StudioRepository#createStudio(CreateStudioCommand)}.
 */
@Immutable
public sealed interface CreateStudioOutcome
    permits CreateStudioOutcome.Created,
        CreateStudioOutcome.ActorNotFound,
        CreateStudioOutcome.AliasAlreadyExists,
        CreateStudioOutcome.PolicyRejection,
        CreateStudioOutcome.InviteRejection {

  /**
   * Non-invite policy, authorization, quota, or delegated {@code ownerEmail} rejections returned by
   * {@link StudioRepository#createStudio(CreateStudioCommand)}.
   */
  @Immutable
  sealed interface PolicyRejection extends CreateStudioOutcome
      permits CreateStudioOutcome.OwnerEmailForbidden,
          CreateStudioOutcome.OnboardingRequired,
          CreateStudioOutcome.RegistrationRestricted,
          CreateStudioOutcome.ApprovalRequired,
          CreateStudioOutcome.QuotaExceeded,
          CreateStudioOutcome.OwnerEmailNotFound {}

  /**
   * Invite redemption rejections returned by {@link
   * StudioRepository#createStudio(CreateStudioCommand)}.
   */
  @Immutable
  sealed interface InviteRejection extends CreateStudioOutcome
      permits CreateStudioOutcome.InviteNotFound,
          CreateStudioOutcome.InviteAlreadyRedeemed,
          CreateStudioOutcome.InviteRevoked,
          CreateStudioOutcome.InviteExpired,
          CreateStudioOutcome.InviteEmailMismatch {}

  /**
   * Studio, optional description, initial Studio Admin grant, and any invite redemption were
   * committed atomically.
   *
   * @param studio newly created {@link StudioRecord} with {@code viewerIsStudioAdmin} reflecting
   *     whether the acting User was granted initial Studio Admin ownership
   * @param redeemedInviteId UUIDv7 identifier of the Studio invite redeemed during creation, or
   *     empty for uninvited creation
   */
  @Immutable
  record Created(StudioRecord studio, Optional<StudioInviteId> redeemedInviteId)
      implements CreateStudioOutcome {}

  /** The acting User row does not exist in {@code tayt_user.users}. */
  @Immutable
  record ActorNotFound() implements CreateStudioOutcome {}

  /** A non-Instance Admin supplied {@code ownerEmail}. */
  @Immutable
  record OwnerEmailForbidden() implements PolicyRejection {}

  /** The acting User has not yet completed User onboarding. */
  @Immutable
  record OnboardingRequired() implements PolicyRejection {}

  /**
   * Studio registration mode forbids uninvited self-serve creation ({@code ADMIN_ONLY} or {@code
   * INVITE_ONLY}).
   */
  @Immutable
  record RegistrationRestricted() implements PolicyRejection {}

  /**
   * Studio registration mode is {@code ADMIN_APPROVAL}, requiring uninvited non-Instance Admins to
   * submit a Studio approval request instead of creating a Studio directly.
   */
  @Immutable
  record ApprovalRequired() implements PolicyRejection {}

  /**
   * A non-Instance Admin has already reached or exceeded {@code maxOwnedStudiosPerUser}.
   *
   * @param ownedStudioCount current number of Studios owned by the acting User
   * @param maxOwnedStudiosPerUser configured per-User maximum ownership limit
   */
  @Immutable
  record QuotaExceeded(int ownedStudioCount, int maxOwnedStudiosPerUser)
      implements PolicyRejection {
    /** Validates non-negative owned count and positive quota limit. */
    public QuotaExceeded {
      ownedStudioCount =
          StudioDatabaseSupport.requireNonNegativeInt("ownedStudioCount", ownedStudioCount);
      maxOwnedStudiosPerUser =
          StudioDatabaseSupport.requirePositiveInt(
              "maxOwnedStudiosPerUser", maxOwnedStudiosPerUser);
    }
  }

  /** An Instance Admin supplied an {@code ownerEmail} matching no verified User. */
  @Immutable
  record OwnerEmailNotFound() implements PolicyRejection {}

  /**
   * The requested Studio alias is already reserved in {@code tayt_admin.reserved_studio_aliases} by
   * an active Studio or a {@code PENDING} Studio approval request.
   */
  @Immutable
  record AliasAlreadyExists() implements CreateStudioOutcome {}

  /** No persisted Studio invite matches the submitted invite token digest. */
  @Immutable
  record InviteNotFound() implements InviteRejection {}

  /** The submitted Studio invite has already been redeemed. */
  @Immutable
  record InviteAlreadyRedeemed() implements InviteRejection {}

  /** The submitted Studio invite has been administratively revoked. */
  @Immutable
  record InviteRevoked() implements InviteRejection {}

  /** The submitted Studio invite has expired ({@code now >= expires_at}). */
  @Immutable
  record InviteExpired() implements InviteRejection {}

  /**
   * The submitted Studio invite is restricted to a verified email address not owned by the acting
   * User.
   */
  @Immutable
  record InviteEmailMismatch() implements InviteRejection {}
}
