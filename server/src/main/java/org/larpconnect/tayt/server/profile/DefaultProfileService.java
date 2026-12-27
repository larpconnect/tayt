package org.larpconnect.tayt.server.profile;

import java.time.Clock;
import java.time.Instant;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.api.profile.CompleteOnboardingResult;
import org.larpconnect.tayt.api.profile.ProfileMutation;
import org.larpconnect.tayt.api.profile.ProfileResult;
import org.larpconnect.tayt.api.profile.ProfileService;
import org.larpconnect.tayt.api.profile.UserResourceTarget;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.user.OnboardingCompletionRecord;
import org.larpconnect.tayt.database.user.ProfileUpdateCommand;
import org.larpconnect.tayt.database.user.UserAccountRepository;
import org.larpconnect.tayt.database.user.UserProfileRecord;
import org.larpconnect.tayt.server.auth.AdminAuthBulkhead;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.resilience.annotation.ConcurrencyLimit;

/**
 * Default {@link ProfileService} orchestrating self-only resource authorization against a
 * pre-authenticated {@link TaytAuthenticatedPrincipal}, {@code tayt_user} RLS profile reads/updates
 * (including post-onboarding {@code :completeOnboarding} replays), and atomic {@code tayt_admin}
 * initial onboarding completion.
 */
public final class DefaultProfileService implements ProfileService {
  private static final String AUTH_REQUIRED_DETAIL = "Authentication is required";
  private static final String FORBIDDEN_DETAIL =
      "You do not have permission to access this profile";

  private final Logger logger = LoggerFactory.getLogger(DefaultProfileService.class);
  private final AdminAuthBulkhead adminAuthBulkhead;
  private final UserAccountRepository userAccountRepository;
  private final Clock clock;

  private DefaultProfileService(
      AdminAuthBulkhead adminAuthBulkhead,
      UserAccountRepository userAccountRepository,
      Clock clock) {
    this.adminAuthBulkhead = adminAuthBulkhead;
    this.userAccountRepository = userAccountRepository;
    this.clock = clock;
  }

  /**
   * Creates a new {@link DefaultProfileService} wired with dual-schema repositories and UTC clock.
   *
   * @param adminAuthBulkhead shared {@code tayt_admin} bulkhead for initial onboarding completion
   * @param userAccountRepository {@code tayt_user} RLS profile repository
   * @param clock UTC clock for update timestamps
   * @return configured {@link ProfileService}
   */
  public static ProfileService create(
      AdminAuthBulkhead adminAuthBulkhead,
      UserAccountRepository userAccountRepository,
      Clock clock) {
    return new DefaultProfileService(adminAuthBulkhead, userAccountRepository, clock);
  }

  @Override
  @ConcurrencyLimit(
      limitString = "${tayt.profile.max-concurrency:3}",
      policy = ConcurrencyLimit.ThrottlePolicy.REJECT)
  public ProfileResult fetchProfile(
      TaytAuthenticatedPrincipal principal, UserResourceTarget target) {
    return ProfileFlowSupport.routeTargetAuthorization(
        target,
        principal.publicId(),
        () -> loadProfileForFetch(principal.userId()),
        this::forbiddenFetchProfile);
  }

  @Override
  @ConcurrencyLimit(
      limitString = "${tayt.profile.max-concurrency:3}",
      policy = ConcurrencyLimit.ThrottlePolicy.REJECT)
  public ProfileResult updateProfile(
      TaytAuthenticatedPrincipal principal, UserResourceTarget target, ProfileMutation mutation) {
    return ProfileFlowSupport.routeTargetAuthorization(
        target,
        principal.publicId(),
        () -> executeUpdateProfile(principal.userId(), mutation),
        this::forbiddenUpdateProfile);
  }

  @Override
  @ConcurrencyLimit(
      limitString = "${tayt.profile.max-concurrency:3}",
      policy = ConcurrencyLimit.ThrottlePolicy.REJECT)
  public CompleteOnboardingResult completeOnboarding(
      TaytAuthenticatedPrincipal principal, UserResourceTarget target, ProfileMutation mutation) {
    return ProfileFlowSupport.routeTargetAuthorization(
        target,
        principal.publicId(),
        () -> executeCompleteOnboarding(principal.userId(), mutation),
        this::forbiddenCompleteOnboarding);
  }

  private ProfileResult loadProfileForFetch(UserId userId) {
    var profile = userAccountRepository.findProfileById(userId);
    return ProfileFlowSupport.routeOptional(
        profile,
        found -> new ProfileResult.Found(ProfileFlowSupport.toProfileResponse(found)),
        this::unauthorizedFetchMissingAccount);
  }

  private ProfileResult executeUpdateProfile(UserId userId, ProfileMutation mutation) {
    var command = ProfileFlowSupport.toProfileUpdateCommand(mutation);
    var updated = userAccountRepository.updateProfile(userId, command, clock.instant());
    return ProfileFlowSupport.routeOptional(
        updated, this::recordUpdatedProfile, this::unauthorizedUpdateMissingAccount);
  }

  private ProfileResult recordUpdatedProfile(UserProfileRecord profile) {
    logger.info("event=profile.update.succeeded");
    return new ProfileResult.Found(ProfileFlowSupport.toProfileResponse(profile));
  }

  private CompleteOnboardingResult executeCompleteOnboarding(
      UserId userId, ProfileMutation mutation) {
    var command = ProfileFlowSupport.toProfileUpdateCommand(mutation);
    var now = clock.instant();
    var replayCompletion =
        userAccountRepository.updateProfileForCompletedOnboarding(userId, command, now);
    return ProfileFlowSupport.routeOptional(
        replayCompletion,
        this::recordOnboardingCompleted,
        () -> completeInitialOnboarding(userId, command, now));
  }

  private CompleteOnboardingResult completeInitialOnboarding(
      UserId userId, ProfileUpdateCommand command, Instant now) {
    var completion = adminAuthBulkhead.completeOnboarding(userId, command, now);
    return ProfileFlowSupport.routeOptional(
        completion, this::recordOnboardingCompleted, this::unauthorizedOnboardingMissingAccount);
  }

  private CompleteOnboardingResult recordOnboardingCompleted(
      OnboardingCompletionRecord completion) {
    logger.info("event=profile.onboarding.completed");
    return new CompleteOnboardingResult.Completed(
        ProfileFlowSupport.toCompleteOnboardingResponse(completion));
  }

  private ProfileResult unauthorizedFetchMissingAccount() {
    logger.warn("event=profile.get.unauthorized reason=missing_account");
    return new ProfileResult.Unauthorized(AUTH_REQUIRED_DETAIL, true);
  }

  private ProfileResult forbiddenFetchProfile() {
    logger.warn("event=profile.get.forbidden reason=cross_user_access");
    return new ProfileResult.Forbidden(FORBIDDEN_DETAIL);
  }

  private ProfileResult unauthorizedUpdateMissingAccount() {
    logger.warn("event=profile.update.unauthorized reason=missing_account");
    return new ProfileResult.Unauthorized(AUTH_REQUIRED_DETAIL, true);
  }

  private ProfileResult forbiddenUpdateProfile() {
    logger.warn("event=profile.update.forbidden reason=cross_user_access");
    return new ProfileResult.Forbidden(FORBIDDEN_DETAIL);
  }

  private CompleteOnboardingResult unauthorizedOnboardingMissingAccount() {
    logger.warn("event=profile.onboarding.unauthorized reason=missing_account");
    return new CompleteOnboardingResult.Unauthorized(AUTH_REQUIRED_DETAIL, true);
  }

  private CompleteOnboardingResult forbiddenCompleteOnboarding() {
    logger.warn("event=profile.onboarding.forbidden reason=cross_user_access");
    return new CompleteOnboardingResult.Forbidden(FORBIDDEN_DETAIL);
  }
}
