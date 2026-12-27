package org.larpconnect.tayt.api.profile;

import org.jspecify.annotations.Nullable;

/**
 * Port interface consumed by {@link ProfileController} and implemented in {@code :server} for
 * Google AIP-aligned {@code /api/v1/users/{user}/profile} and {@code :completeOnboarding}
 * operations.
 */
public interface ProfileService {
  /**
   * Retrieves the authenticated User's singleton Profile resource under userland Row-Level
   * Security.
   */
  ProfileResult fetchProfile(@Nullable String rawSessionToken, UserResourceTarget target);

  /**
   * Applies a validated AIP-161 {@link ProfileMutation} to the authenticated User's singleton
   * Profile under userland Row-Level Security with zero onboarding lifecycle side effects.
   */
  ProfileResult updateProfile(
      @Nullable String rawSessionToken, UserResourceTarget target, ProfileMutation mutation);

  /**
   * Atomically applies initial Profile mutations and records onboarding completion inside a single
   * administrative transaction (idempotent on retries).
   */
  CompleteOnboardingResult completeOnboarding(
      @Nullable String rawSessionToken, UserResourceTarget target, ProfileMutation mutation);
}
