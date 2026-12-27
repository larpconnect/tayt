package org.larpconnect.tayt.api.profile;

import com.google.common.collect.ImmutableList;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.api.auth.AuthSessionService;
import org.larpconnect.tayt.api.auth.SessionLookupResult;
import org.larpconnect.tayt.api.auth.TaytAuthenticatedPrincipal;
import org.larpconnect.tayt.common.id.EntityId;

/**
 * Shared fail-closed test stubs for {@link AuthSessionService}, {@link ProfileService}, and
 * presets.
 */
public final class TestProfileStubs {
  private static final String UNAUTHORIZED_DETAIL = "Authentication required.";

  private TestProfileStubs() {}

  /** Returns an {@link AuthSessionService} stub reporting signed-out outcomes. */
  public static AuthSessionService unauthenticatedAuthService() {
    return new UnauthenticatedAuthSessionService();
  }

  /** Returns a {@link ProfileService} stub returning HTTP 401 for all operations. */
  public static ProfileService unauthorizedProfileService() {
    return new UnauthorizedProfileService();
  }

  /** Returns a {@link PronounPresetService} stub returning empty/not-found outcomes. */
  public static PronounPresetService emptyPronounPresetService() {
    return new EmptyPronounPresetService();
  }

  private static final class UnauthenticatedAuthSessionService implements AuthSessionService {
    @Override
    public SessionLookupResult inspectSession(
        @Nullable TaytAuthenticatedPrincipal principal, boolean staleSessionCookiePresent) {
      return new SessionLookupResult.Unauthenticated(false, staleSessionCookiePresent);
    }
  }

  private static final class UnauthorizedProfileService implements ProfileService {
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

  private static final class EmptyPronounPresetService implements PronounPresetService {
    @Override
    public ListPronounPresetsResult listPronounPresets(
        TaytAuthenticatedPrincipal principal, PronounPresetPageRequest pageRequest) {
      return new ListPronounPresetsResult.Success(
          new ListPronounPresetsResponse(ImmutableList.of(), ""));
    }

    @Override
    public GetPronounPresetResult fetchPronounPreset(
        TaytAuthenticatedPrincipal principal, EntityId pronounPresetId) {
      return new GetPronounPresetResult.NotFound("Preset not found.");
    }
  }
}
