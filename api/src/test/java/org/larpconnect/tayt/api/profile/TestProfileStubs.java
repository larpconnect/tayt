package org.larpconnect.tayt.api.profile;

import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.api.auth.AuthService;
import org.larpconnect.tayt.api.auth.CallbackResult;
import org.larpconnect.tayt.api.auth.LoginStartResult;
import org.larpconnect.tayt.api.auth.SessionLookupResult;
import org.larpconnect.tayt.common.id.EntityId;

/** Shared fail-closed test stubs for {@link AuthService}, {@link ProfileService}, and presets. */
public final class TestProfileStubs {
  private static final String UNAUTHORIZED_DETAIL = "Authentication required.";

  private TestProfileStubs() {}

  /** Returns an {@link AuthService} stub reporting signed-out/unconfigured outcomes. */
  public static AuthService unauthenticatedAuthService() {
    return new UnauthenticatedAuthService();
  }

  /** Returns a {@link ProfileService} stub returning HTTP 401 for all operations. */
  public static ProfileService unauthorizedProfileService() {
    return new UnauthorizedProfileService();
  }

  /** Returns a {@link PronounPresetService} stub returning HTTP 401 for all operations. */
  public static PronounPresetService unauthorizedPronounPresetService() {
    return new UnauthorizedPronounPresetService();
  }

  private static final class UnauthenticatedAuthService implements AuthService {
    @Override
    public SessionLookupResult inspectSession(@Nullable String rawSessionToken) {
      return new SessionLookupResult.Unauthenticated(false, false);
    }

    @Override
    public LoginStartResult initiateGoogleLogin() {
      return new LoginStartResult.Unavailable("Unconfigured.");
    }

    @Override
    public CallbackResult completeGoogleCallback(
        @Nullable String code,
        @Nullable String state,
        @Nullable String rawBindingToken,
        @Nullable String error,
        @Nullable String errorDescription) {
      return new CallbackResult.Unavailable("Unconfigured.", false);
    }

    @Override
    public void logout(@Nullable String rawSessionToken) {}
  }

  private static final class UnauthorizedProfileService implements ProfileService {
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

  private static final class UnauthorizedPronounPresetService implements PronounPresetService {
    @Override
    public ListPronounPresetsResult listPronounPresets(
        @Nullable String rawSessionToken, PronounPresetPageRequest pageRequest) {
      return new ListPronounPresetsResult.Unauthorized(UNAUTHORIZED_DETAIL, false);
    }

    @Override
    public GetPronounPresetResult fetchPronounPreset(
        @Nullable String rawSessionToken, EntityId pronounPresetId) {
      return new GetPronounPresetResult.Unauthorized(UNAUTHORIZED_DETAIL, false);
    }
  }
}
