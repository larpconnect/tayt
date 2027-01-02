import {
  fetchMyProfile,
  fetchPronounPresets,
  type ProfileUpdateRequest,
  updateMyProfile,
} from "../api/profileClient.ts";
import type { RequestTracker } from "../api/requestTracker.ts";
import type { ProfileActionOutcome } from "../components/ProfileFormFields.tsx";
import type { AuthenticatedSessionState, SessionViewState } from "./sessionController.ts";

export interface ProfileSessionActionsContext {
  readonly tracker: RequestTracker;
  readonly getFetchImpl: () => typeof fetch | undefined;
  readonly getSessionState: () => SessionViewState;
  readonly updateAuthenticatedSession: (
    generation: number,
    updater: (current: AuthenticatedSessionState) => AuthenticatedSessionState,
  ) => void;
  readonly expireAuthenticatedSession: (generation: number, notice: string) => void;
}

export function createProfileSessionActions(context: ProfileSessionActionsContext) {
  const loadPronounPresets = async (generation: number): Promise<void> => {
    context.updateAuthenticatedSession(generation, (current) => ({
      ...current,
      presetsLoading: true,
    }));
    const request = context.tracker.startRequest(generation);
    try {
      const result = await fetchPronounPresets(context.getFetchImpl(), request.controller.signal);
      if (result.ok) {
        context.updateAuthenticatedSession(generation, (current) => ({
          ...current,
          pronounPresets: result.data,
          presetsLoading: false,
          presetsLoaded: true,
        }));
      } else if (result.httpStatus === 401) {
        context.expireAuthenticatedSession(generation, result.errorDetail);
      } else {
        context.updateAuthenticatedSession(generation, (current) => ({
          ...current,
          presetsLoading: false,
        }));
      }
    } finally {
      context.tracker.finishRequest(request);
    }
  };

  const loadMyProfile = async (generation: number): Promise<void> => {
    context.updateAuthenticatedSession(generation, (current) => ({
      ...current,
      profileLoading: true,
      profileError: null,
    }));
    const request = context.tracker.startRequest(generation);
    try {
      const result = await fetchMyProfile(context.getFetchImpl(), request.controller.signal);
      if (result.ok) {
        context.updateAuthenticatedSession(generation, (current) => ({
          ...current,
          user: { ...current.user, displayName: result.data.displayName },
          profile: result.data,
          profileLoading: false,
          profileError: null,
        }));
      } else if (result.httpStatus === 401) {
        context.expireAuthenticatedSession(generation, result.errorDetail);
      } else {
        context.updateAuthenticatedSession(generation, (current) => ({
          ...current,
          profileLoading: false,
          profileError: result.errorDetail,
        }));
      }
    } finally {
      context.tracker.finishRequest(request);
    }
  };

  const handleSaveProfile = async (
    payload: ProfileUpdateRequest,
    updateMask: string,
  ): Promise<ProfileActionOutcome> => {
    const generation = context.tracker.currentGeneration();
    const request = context.tracker.startRequest(generation);
    try {
      const result = await updateMyProfile(
        payload,
        updateMask,
        context.getFetchImpl(),
        request.controller.signal,
      );
      if (!context.tracker.isCurrentGeneration(generation)) {
        return { ok: false, errorDetail: null };
      }
      if (result.ok) {
        context.updateAuthenticatedSession(generation, (current) => ({
          ...current,
          user: { ...current.user, displayName: result.data.displayName },
          profile: result.data,
          profileLoading: false,
          profileError: null,
        }));
        return { ok: true, errorDetail: null };
      }
      if (result.httpStatus === 401) {
        context.expireAuthenticatedSession(generation, result.errorDetail);
      }
      return { ok: false, errorDetail: result.errorDetail };
    } finally {
      context.tracker.finishRequest(request);
    }
  };

  const handleRetryProfile = (): void => {
    const current = context.getSessionState();
    if (
      current.kind !== "authenticated" ||
      !current.user.onboardingCompleted ||
      current.profileLoading ||
      current.loggingOut
    ) {
      return;
    }
    void loadMyProfile(context.tracker.currentGeneration());
  };

  const handleEnsurePronounPresets = (): void => {
    const current = context.getSessionState();
    if (current.kind !== "authenticated" || current.presetsLoaded || current.presetsLoading) {
      return;
    }
    void loadPronounPresets(context.tracker.currentGeneration());
  };

  return {
    loadPronounPresets,
    loadMyProfile,
    handleSaveProfile,
    handleRetryProfile,
    handleEnsurePronounPresets,
  };
}
