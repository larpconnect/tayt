package org.larpconnect.tayt.api;

import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.api.profile.CompleteOnboardingResult;
import org.larpconnect.tayt.api.profile.ProfileMutation;
import org.larpconnect.tayt.api.profile.ProfileResult;
import org.larpconnect.tayt.api.profile.ProfileService;
import org.larpconnect.tayt.api.profile.UserResourceTarget;

final class StubProfileService implements ProfileService {
  private static final String UNAUTHORIZED_DETAIL = "Authentication required.";

  @Override
  public ProfileResult fetchProfile(@Nullable String rawSessionToken, UserResourceTarget target) {
    return new ProfileResult.Unauthorized(UNAUTHORIZED_DETAIL, false);
  }

  @Override
  public ProfileResult updateProfile(
      @Nullable String rawSessionToken, UserResourceTarget target, ProfileMutation mutation) {
    return new ProfileResult.Unauthorized(UNAUTHORIZED_DETAIL, false);
  }

  @Override
  public CompleteOnboardingResult completeOnboarding(
      @Nullable String rawSessionToken, UserResourceTarget target, ProfileMutation mutation) {
    return new CompleteOnboardingResult.Unauthorized(UNAUTHORIZED_DETAIL, false);
  }
}
