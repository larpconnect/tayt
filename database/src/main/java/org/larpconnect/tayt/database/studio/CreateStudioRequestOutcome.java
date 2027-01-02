package org.larpconnect.tayt.database.studio;

import com.google.errorprone.annotations.Immutable;

/**
 * Exhaustive sealed outcome of atomic {@code @AdminDatabase} Studio approval request submission
 * executed by {@link StudioRequestRepository#createRequest(CreateStudioRequestCommand)}.
 */
@Immutable
public sealed interface CreateStudioRequestOutcome
    permits CreateStudioRequestOutcome.Created,
        CreateStudioRequestOutcome.ActorNotFound,
        CreateStudioRequestOutcome.RegistrationModeForbidden,
        CreateStudioRequestOutcome.InstanceAdminDirectCreateRequired,
        CreateStudioRequestOutcome.OnboardingRequired,
        CreateStudioRequestOutcome.OpenRequestLimitReached,
        CreateStudioRequestOutcome.OwnershipQuotaReached,
        CreateStudioRequestOutcome.AliasAlreadyExists {

  /**
   * Studio request, open-alias reservation, cross-table {@code reserved_studio_aliases} claim, and
   * optional description/note rows were committed atomically.
   *
   * @param request requester-scoped {@link StudioRequestRecord} in {@link
   *     StudioRequestStatus#PENDING}
   */
  @Immutable
  record Created(StudioRequestRecord request) implements CreateStudioRequestOutcome {}

  /** The acting User row does not exist in {@code tayt_user.users}. */
  @Immutable
  record ActorNotFound() implements CreateStudioRequestOutcome {}

  /**
   * Active Studio registration mode is not {@link StudioCreationMode#ADMIN_APPROVAL}, so approval
   * request submission is disabled.
   */
  @Immutable
  record RegistrationModeForbidden() implements CreateStudioRequestOutcome {}

  /**
   * The acting User holds an {@code tayt_admin.instance_admins} grant and should create Studios
   * directly instead of submitting an approval request.
   */
  @Immutable
  record InstanceAdminDirectCreateRequired() implements CreateStudioRequestOutcome {}

  /** The acting User has not yet completed User onboarding. */
  @Immutable
  record OnboardingRequired() implements CreateStudioRequestOutcome {}

  /**
   * The acting User already holds {@code openRequestCount >= maxOpenRequestsPerUser} {@code
   * PENDING} Studio requests.
   *
   * @param openRequestCount current number of open Studio requests held by the acting User
   * @param maxOpenRequestsPerUser configured per-User open Studio request cap
   */
  @Immutable
  record OpenRequestLimitReached(int openRequestCount, int maxOpenRequestsPerUser)
      implements CreateStudioRequestOutcome {
    /** Validates non-negative open request count and positive open-request cap. */
    public OpenRequestLimitReached {
      openRequestCount =
          StudioDatabaseSupport.requireNonNegativeInt("openRequestCount", openRequestCount);
      maxOpenRequestsPerUser =
          StudioDatabaseSupport.requirePositiveInt(
              "maxOpenRequestsPerUser", maxOpenRequestsPerUser);
    }
  }

  /**
   * The acting User has already reached {@code ownedStudioCount + openRequestCount >=
   * maxOwnedStudiosPerUser}.
   *
   * @param ownedStudioCount current number of Studios owned by the acting User
   * @param openRequestCount current number of open Studio requests held by the acting User
   * @param maxOwnedStudiosPerUser configured per-User maximum Studio ownership cap
   */
  @Immutable
  record OwnershipQuotaReached(
      int ownedStudioCount, int openRequestCount, int maxOwnedStudiosPerUser)
      implements CreateStudioRequestOutcome {
    /** Validates non-negative counts and positive ownership cap. */
    public OwnershipQuotaReached {
      ownedStudioCount =
          StudioDatabaseSupport.requireNonNegativeInt("ownedStudioCount", ownedStudioCount);
      openRequestCount =
          StudioDatabaseSupport.requireNonNegativeInt("openRequestCount", openRequestCount);
      maxOwnedStudiosPerUser =
          StudioDatabaseSupport.requirePositiveInt(
              "maxOwnedStudiosPerUser", maxOwnedStudiosPerUser);
    }
  }

  /**
   * The requested Studio alias is already reserved in {@code tayt_admin.reserved_studio_aliases} by
   * an active Studio or another {@code PENDING} Studio request.
   */
  @Immutable
  record AliasAlreadyExists() implements CreateStudioRequestOutcome {}
}
