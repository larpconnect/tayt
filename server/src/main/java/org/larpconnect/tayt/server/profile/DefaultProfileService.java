package org.larpconnect.tayt.server.profile;

import java.time.Clock;
import java.time.Instant;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.api.profile.CompleteOnboardingResult;
import org.larpconnect.tayt.api.profile.ProfileMutation;
import org.larpconnect.tayt.api.profile.ProfileResult;
import org.larpconnect.tayt.api.profile.ProfileService;
import org.larpconnect.tayt.api.profile.UserResourceTarget;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.auth.AdminAuthRepository;
import org.larpconnect.tayt.database.auth.UserSessionRecord;
import org.larpconnect.tayt.database.user.OnboardingCompletionRecord;
import org.larpconnect.tayt.database.user.ProfileUpdateCommand;
import org.larpconnect.tayt.database.user.UserAccountRepository;
import org.larpconnect.tayt.database.user.UserProfileRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.resilience.annotation.ConcurrencyLimit;

/**
 * Default {@link ProfileService} orchestrating concurrency-bounded session verification, self-only
 * resource authorization, {@code tayt_user} RLS profile reads/updates (including post-onboarding
 * {@code :completeOnboarding} replays), and atomic {@code tayt_admin} initial onboarding
 * completion.
 */
public final class DefaultProfileService implements ProfileService {
  private static final String AUTH_REQUIRED_DETAIL = "Authentication is required";
  private static final String FORBIDDEN_DETAIL =
      "You do not have permission to access this profile";

  private final Logger logger = LoggerFactory.getLogger(DefaultProfileService.class);
  private final AdminAuthRepository adminAuthRepository;
  private final UserAccountRepository userAccountRepository;
  private final Clock clock;

  private DefaultProfileService(
      AdminAuthRepository adminAuthRepository,
      UserAccountRepository userAccountRepository,
      Clock clock) {
    this.adminAuthRepository = adminAuthRepository;
    this.userAccountRepository = userAccountRepository;
    this.clock = clock;
  }

  /**
   * Creates a new {@link DefaultProfileService} wired with dual-schema repositories and UTC clock.
   *
   * @param adminAuthRepository {@code tayt_admin} session and initial onboarding repository
   * @param userAccountRepository {@code tayt_user} RLS profile repository
   * @param clock UTC clock for session expiry and update timestamps
   * @return configured {@link ProfileService}
   */
  public static ProfileService create(
      AdminAuthRepository adminAuthRepository,
      UserAccountRepository userAccountRepository,
      Clock clock) {
    return new DefaultProfileService(adminAuthRepository, userAccountRepository, clock);
  }

  /**
   * Retrieves the authenticated User's singleton Profile resource under {@code tayt_user} Row-Level
   * Security.
   *
   * <p>The default concurrency limit ({@code 3}) is intentionally bounded below the 5-connection
   * {@code tayt_admin} HikariCP pool so authenticated profile reads (which verify sessions on
   * {@code tayt_admin}) cannot starve OIDC logins, callbacks, logouts, or readiness probes. Pair
   * this server-side bulkhead with per-client edge rate limiting before alpha/beta release.
   */
  @Override
  @ConcurrencyLimit(
      limitString = "${tayt.profile.max-concurrency:3}",
      policy = ConcurrencyLimit.ThrottlePolicy.REJECT)
  public ProfileResult fetchProfile(@Nullable String rawSessionToken, UserResourceTarget target) {
    return ProfileFlowSupport.routeSessionToken(
        rawSessionToken,
        this::unauthorizedFetchMissingSession,
        token -> lookupSessionForFetchProfile(token, target));
  }

  /**
   * Applies a validated AIP-161 {@link ProfileMutation} to the authenticated User's singleton
   * Profile under {@code tayt_user} Row-Level Security.
   *
   * <p>The default concurrency limit ({@code 3}) is intentionally bounded below the 5-connection
   * {@code tayt_admin} HikariCP pool so authenticated profile updates (which verify sessions on
   * {@code tayt_admin}) cannot starve OIDC logins, callbacks, logouts, or readiness probes. Pair
   * this server-side bulkhead with per-client edge rate limiting before alpha/beta release.
   */
  @Override
  @ConcurrencyLimit(
      limitString = "${tayt.profile.max-concurrency:3}",
      policy = ConcurrencyLimit.ThrottlePolicy.REJECT)
  public ProfileResult updateProfile(
      @Nullable String rawSessionToken, UserResourceTarget target, ProfileMutation mutation) {
    return ProfileFlowSupport.routeSessionToken(
        rawSessionToken,
        this::unauthorizedUpdateMissingSession,
        token -> lookupSessionForUpdateProfile(token, target, mutation));
  }

  /**
   * Completes onboarding for the authenticated User, routing post-onboarding replays exclusively
   * through {@code @Primary} {@code tayt_user} Row-Level Security and reserving {@code tayt_admin}
   * writes for first-time onboarding completion.
   *
   * <p>The default concurrency limit ({@code 3}) is intentionally bounded below the 5-connection
   * {@code tayt_admin} HikariCP pool so onboarding requests cannot starve OIDC logins, callbacks,
   * logouts, or readiness probes. Pair this server-side bulkhead with per-client edge rate limiting
   * before alpha/beta release.
   */
  @Override
  @ConcurrencyLimit(
      limitString = "${tayt.profile.max-concurrency:3}",
      policy = ConcurrencyLimit.ThrottlePolicy.REJECT)
  public CompleteOnboardingResult completeOnboarding(
      @Nullable String rawSessionToken, UserResourceTarget target, ProfileMutation mutation) {
    return ProfileFlowSupport.routeSessionToken(
        rawSessionToken,
        this::unauthorizedOnboardingMissingSession,
        token -> lookupSessionForCompleteOnboarding(token, target, mutation));
  }

  private ProfileResult lookupSessionForFetchProfile(
      String rawSessionToken, UserResourceTarget target) {
    var tokenHash = TokenDigests.sha256(rawSessionToken);
    var session = adminAuthRepository.findActiveSession(tokenHash, clock.instant());
    return ProfileFlowSupport.routeOptional(
        session,
        activeSession -> loadProfileForFetch(activeSession, target),
        this::unauthorizedFetchInvalidSession);
  }

  private ProfileResult loadProfileForFetch(UserSessionRecord session, UserResourceTarget target) {
    var profile = userAccountRepository.findProfileById(session.userId());
    return ProfileFlowSupport.routeOptional(
        profile,
        found -> authorizeFetchProfile(found, target),
        this::unauthorizedFetchMissingAccount);
  }

  private ProfileResult authorizeFetchProfile(
      UserProfileRecord profile, UserResourceTarget target) {
    return ProfileFlowSupport.routeTargetAuthorization(
        target,
        profile.publicId(),
        () -> new ProfileResult.Found(ProfileFlowSupport.toProfileResponse(profile)),
        this::forbiddenFetchProfile);
  }

  private ProfileResult lookupSessionForUpdateProfile(
      String rawSessionToken, UserResourceTarget target, ProfileMutation mutation) {
    var tokenHash = TokenDigests.sha256(rawSessionToken);
    var session = adminAuthRepository.findActiveSession(tokenHash, clock.instant());
    return ProfileFlowSupport.routeOptional(
        session,
        activeSession -> loadProfileForUpdateProfile(activeSession, target, mutation),
        this::unauthorizedUpdateInvalidSession);
  }

  private ProfileResult loadProfileForUpdateProfile(
      UserSessionRecord session, UserResourceTarget target, ProfileMutation mutation) {
    var profile = userAccountRepository.findProfileById(session.userId());
    return ProfileFlowSupport.routeOptional(
        profile,
        found -> authorizeUpdateProfile(found, target, mutation),
        this::unauthorizedUpdateMissingAccount);
  }

  private ProfileResult authorizeUpdateProfile(
      UserProfileRecord profile, UserResourceTarget target, ProfileMutation mutation) {
    return ProfileFlowSupport.routeTargetAuthorization(
        target,
        profile.publicId(),
        () -> executeUpdateProfile(profile.userId(), mutation),
        this::forbiddenUpdateProfile);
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

  private CompleteOnboardingResult lookupSessionForCompleteOnboarding(
      String rawSessionToken, UserResourceTarget target, ProfileMutation mutation) {
    var tokenHash = TokenDigests.sha256(rawSessionToken);
    var session = adminAuthRepository.findActiveSession(tokenHash, clock.instant());
    return ProfileFlowSupport.routeOptional(
        session,
        activeSession -> loadProfileForCompleteOnboarding(activeSession, target, mutation),
        this::unauthorizedOnboardingInvalidSession);
  }

  private CompleteOnboardingResult loadProfileForCompleteOnboarding(
      UserSessionRecord session, UserResourceTarget target, ProfileMutation mutation) {
    var profile = userAccountRepository.findProfileById(session.userId());
    return ProfileFlowSupport.routeOptional(
        profile,
        found -> authorizeCompleteOnboarding(found, target, mutation),
        this::unauthorizedOnboardingMissingAccount);
  }

  private CompleteOnboardingResult authorizeCompleteOnboarding(
      UserProfileRecord profile, UserResourceTarget target, ProfileMutation mutation) {
    return ProfileFlowSupport.routeTargetAuthorization(
        target,
        profile.publicId(),
        () -> executeCompleteOnboarding(profile.userId(), mutation),
        this::forbiddenCompleteOnboarding);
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
    var completion = adminAuthRepository.completeOnboarding(userId, command, now);
    return ProfileFlowSupport.routeOptional(
        completion, this::recordOnboardingCompleted, this::unauthorizedOnboardingMissingAccount);
  }

  private CompleteOnboardingResult recordOnboardingCompleted(
      OnboardingCompletionRecord completion) {
    logger.info("event=profile.onboarding.completed");
    return new CompleteOnboardingResult.Completed(
        ProfileFlowSupport.toCompleteOnboardingResponse(completion));
  }

  private ProfileResult unauthorizedFetchMissingSession() {
    logger.warn("event=profile.get.unauthorized reason=missing_session");
    return new ProfileResult.Unauthorized(AUTH_REQUIRED_DETAIL, false);
  }

  private ProfileResult unauthorizedFetchInvalidSession() {
    logger.warn("event=profile.get.unauthorized reason=invalid_session");
    return new ProfileResult.Unauthorized(AUTH_REQUIRED_DETAIL, true);
  }

  private ProfileResult unauthorizedFetchMissingAccount() {
    logger.warn("event=profile.get.unauthorized reason=missing_account");
    return new ProfileResult.Unauthorized(AUTH_REQUIRED_DETAIL, true);
  }

  private ProfileResult forbiddenFetchProfile() {
    logger.warn("event=profile.get.forbidden reason=cross_user_access");
    return new ProfileResult.Forbidden(FORBIDDEN_DETAIL);
  }

  private ProfileResult unauthorizedUpdateMissingSession() {
    logger.warn("event=profile.update.unauthorized reason=missing_session");
    return new ProfileResult.Unauthorized(AUTH_REQUIRED_DETAIL, false);
  }

  private ProfileResult unauthorizedUpdateInvalidSession() {
    logger.warn("event=profile.update.unauthorized reason=invalid_session");
    return new ProfileResult.Unauthorized(AUTH_REQUIRED_DETAIL, true);
  }

  private ProfileResult unauthorizedUpdateMissingAccount() {
    logger.warn("event=profile.update.unauthorized reason=missing_account");
    return new ProfileResult.Unauthorized(AUTH_REQUIRED_DETAIL, true);
  }

  private ProfileResult forbiddenUpdateProfile() {
    logger.warn("event=profile.update.forbidden reason=cross_user_access");
    return new ProfileResult.Forbidden(FORBIDDEN_DETAIL);
  }

  private CompleteOnboardingResult unauthorizedOnboardingMissingSession() {
    logger.warn("event=profile.onboarding.unauthorized reason=missing_session");
    return new CompleteOnboardingResult.Unauthorized(AUTH_REQUIRED_DETAIL, false);
  }

  private CompleteOnboardingResult unauthorizedOnboardingInvalidSession() {
    logger.warn("event=profile.onboarding.unauthorized reason=invalid_session");
    return new CompleteOnboardingResult.Unauthorized(AUTH_REQUIRED_DETAIL, true);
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
