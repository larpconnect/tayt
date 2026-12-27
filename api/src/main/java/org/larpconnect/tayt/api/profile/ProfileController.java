package org.larpconnect.tayt.api.profile;

import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.api.auth.AuthHttpSettings;
import org.larpconnect.tayt.api.auth.SessionCookieSupport;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Public Spring MVC controller exposing Google AIP-aligned singleton Profile and onboarding
 * lifecycle endpoints under {@code /api/v1/users/*}. Authentication, SPA CSRF, and same-origin
 * protections are enforced upstream by {@code :server}'s Spring Security {@code
 * SecurityFilterChain}.
 */
@RestController
public final class ProfileController {
  /** Canonical path template for singleton Profile retrieval and masked PATCH updates. */
  public static final String PROFILE_PATH = "/api/v1/users/{user}/profile";

  /** Canonical AIP-136 custom-method path template for atomic onboarding completion. */
  public static final String COMPLETE_ONBOARDING_PATH = "/api/v1/users/{user}:completeOnboarding";

  private final ProfileService profileService;
  private final ProfileInputValidator inputValidator;
  private final ProfileHttpResponseFactory responseFactory;

  private ProfileController(
      ProfileService profileService,
      ProfileInputValidator inputValidator,
      ProfileHttpResponseFactory responseFactory) {
    this.profileService = profileService;
    this.inputValidator = inputValidator;
    this.responseFactory = responseFactory;
  }

  /** Creates a new {@link ProfileController} wired with the given service port and settings. */
  public static ProfileController create(ProfileService profileService, AuthHttpSettings settings) {
    var cookieSupport = SessionCookieSupport.create(settings);
    var inputValidator = ProfileInputValidator.create();
    var responseFactory = ProfileHttpResponseFactory.create(cookieSupport);
    return create(profileService, inputValidator, responseFactory);
  }

  static ProfileController create(
      ProfileService profileService,
      ProfileInputValidator inputValidator,
      ProfileHttpResponseFactory responseFactory) {
    return new ProfileController(profileService, inputValidator, responseFactory);
  }

  /**
   * Retrieves the authenticated User's singleton {@code Profile} resource (AIP-131, AIP-156),
   * accepting {@code users/me} or the caller's UUIDv4 {@code public_id}.
   */
  @GetMapping(path = PROFILE_PATH, produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<?> getProfile(
      @PathVariable("user") String user,
      @AuthenticationPrincipal(errorOnInvalidType = true) TaytAuthenticatedPrincipal principal) {
    return inputValidator.routeTarget(
        user,
        target -> executeGetProfile(user, target, principal),
        detail ->
            responseFactory.badRequest(detail, ProfileValidationSupport.PROFILE_FALLBACK_INSTANCE));
  }

  /**
   * Applies an AIP-134 / AIP-161 masked partial update to the authenticated User's singleton {@code
   * Profile}.
   */
  @PatchMapping(
      path = PROFILE_PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<?> updateProfile(
      @PathVariable("user") String user,
      @RequestParam(name = "updateMask", required = false) @Nullable String updateMask,
      @RequestBody ProfileUpdateRequest body,
      @AuthenticationPrincipal(errorOnInvalidType = true) TaytAuthenticatedPrincipal principal) {
    return inputValidator.routePatch(
        user,
        updateMask,
        body,
        (target, mutation) -> executeUpdateProfile(user, target, mutation, principal),
        responseFactory::badRequest);
  }

  /**
   * Executes the AIP-136 {@code :completeOnboarding} custom method atomically updating initial
   * Profile attributes and recording onboarding completion.
   */
  @PostMapping(
      path = COMPLETE_ONBOARDING_PATH,
      consumes = MediaType.APPLICATION_JSON_VALUE,
      produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<?> completeOnboarding(
      @PathVariable("user") String user,
      @RequestBody CompleteOnboardingRequest body,
      @AuthenticationPrincipal(errorOnInvalidType = true) TaytAuthenticatedPrincipal principal) {
    return inputValidator.routeOnboarding(
        user,
        body,
        (target, mutation) -> executeCompleteOnboarding(user, target, mutation, principal),
        responseFactory::badRequest);
  }

  private ResponseEntity<?> executeGetProfile(
      String rawUser, UserResourceTarget target, TaytAuthenticatedPrincipal principal) {
    var result = profileService.fetchProfile(principal, target);
    return responseFactory.profileResponse(
        result, ProfileValidationSupport.safeProfileInstance(rawUser));
  }

  private ResponseEntity<?> executeUpdateProfile(
      String rawUser,
      UserResourceTarget target,
      ProfileMutation mutation,
      TaytAuthenticatedPrincipal principal) {
    var result = profileService.updateProfile(principal, target, mutation);
    return responseFactory.profileResponse(
        result, ProfileValidationSupport.safeProfileInstance(rawUser));
  }

  private ResponseEntity<?> executeCompleteOnboarding(
      String rawUser,
      UserResourceTarget target,
      ProfileMutation mutation,
      TaytAuthenticatedPrincipal principal) {
    var result = profileService.completeOnboarding(principal, target, mutation);
    return responseFactory.completeOnboardingResponse(
        result, ProfileValidationSupport.safeOnboardingInstance(rawUser));
  }
}
