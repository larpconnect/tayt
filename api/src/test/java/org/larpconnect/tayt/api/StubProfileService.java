package org.larpconnect.tayt.api;

import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.api.profile.CompleteOnboardingResult;
import org.larpconnect.tayt.api.profile.ProfileMutation;
import org.larpconnect.tayt.api.profile.ProfileResult;
import org.larpconnect.tayt.api.profile.ProfileService;
import org.larpconnect.tayt.api.profile.UserResourceTarget;

final class StubProfileService implements ProfileService {
  private static final String UNAUTHORIZED_DETAIL = "Authentication required.";

  @Override
  public ProfileResult fetchProfile(
      TaytAuthenticatedPrincipal principal, UserResourceTarget target) {
    return new ProfileResult.Unauthorized(UNAUTHORIZED_DETAIL, false);
  }

  @Override
  public ProfileResult updateProfile(
      TaytAuthenticatedPrincipal principal, UserResourceTarget target, ProfileMutation mutation) {
    return new ProfileResult.Unauthorized(UNAUTHORIZED_DETAIL, false);
  }

  @Override
  public CompleteOnboardingResult completeOnboarding(
      TaytAuthenticatedPrincipal principal, UserResourceTarget target, ProfileMutation mutation) {
    return new CompleteOnboardingResult.Unauthorized(UNAUTHORIZED_DETAIL, false);
  }
}
