package org.larpconnect.tayt.database.studio;

import com.google.errorprone.annotations.Immutable;

/**
 * Exhaustive sealed outcome of atomic {@code @AdminDatabase} Studio creation executed by {@link
 * StudioRepository#createStudio(CreateStudioCommand)}.
 */
@Immutable
public sealed interface CreateStudioOutcome
    permits CreateStudioOutcome.Created,
        CreateStudioOutcome.ActorNotFound,
        CreateStudioOutcome.OwnerEmailForbidden,
        CreateStudioOutcome.OnboardingRequired,
        CreateStudioOutcome.RegistrationRestricted,
        CreateStudioOutcome.QuotaExceeded,
        CreateStudioOutcome.OwnerEmailNotFound,
        CreateStudioOutcome.AliasAlreadyExists {
  /**
   * Studio, optional description, and initial Studio Admin grant were committed atomically.
   *
   * @param studio newly created {@link StudioRecord} with {@code viewerIsStudioAdmin} reflecting
   *     whether the acting User was granted initial Studio Admin ownership
   */
  @Immutable
  record Created(StudioRecord studio) implements CreateStudioOutcome {}

  /** The acting User row does not exist in {@code tayt_user.users}. */
  @Immutable
  record ActorNotFound() implements CreateStudioOutcome {}

  /** A non-Instance Admin supplied {@code ownerEmail}. */
  @Immutable
  record OwnerEmailForbidden() implements CreateStudioOutcome {}

  /** A non-Instance Admin has not yet completed User onboarding. */
  @Immutable
  record OnboardingRequired() implements CreateStudioOutcome {}

  /** Studio registration mode forbids self-serve creation ({@code ADMIN_ONLY}). */
  @Immutable
  record RegistrationRestricted() implements CreateStudioOutcome {}

  /**
   * A non-Instance Admin has already reached or exceeded {@code maxOwnedStudiosPerUser}.
   *
   * @param ownedStudioCount current number of Studios owned by the acting User
   * @param maxOwnedStudiosPerUser configured per-User maximum ownership limit
   */
  @Immutable
  record QuotaExceeded(int ownedStudioCount, int maxOwnedStudiosPerUser)
      implements CreateStudioOutcome {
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
  record OwnerEmailNotFound() implements CreateStudioOutcome {}

  /** The requested {@code studios.alias} is already reserved by an existing Studio. */
  @Immutable
  record AliasAlreadyExists() implements CreateStudioOutcome {}
}
