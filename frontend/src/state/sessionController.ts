import { createSignal } from "solid-js";
import {
  type AuthenticatedUser,
  fetchAuthSession,
  logoutSession,
  type StudioRegistrationPolicy,
} from "../api/authClient.ts";
import { fetchHealthStatus } from "../api/healthClient.ts";
import {
  type CompleteOnboardingRequest,
  completeOnboarding,
  type Profile,
  type PronounPreset,
} from "../api/profileClient.ts";
import { createRequestTracker } from "../api/requestTracker.ts";
import type { Studio } from "../api/studioClient.ts";
import type { HealthViewState } from "../components/HealthStatusCard.tsx";
import type { ProfileActionOutcome } from "../components/ProfileFormFields.tsx";
import { createProfileSessionActions } from "./profileSessionActions.ts";
import { createStudioInviteSessionActions } from "./studioInviteSessionActions.ts";
import {
  createStudioRequestSessionActions,
  shouldLoadMyStudioRequestsOnBoot,
} from "./studioRequestSessionActions.ts";
import {
  canCreateAfterOnboarding,
  canRequestAfterOnboarding,
  createStudioSessionActions,
} from "./studioSessionActions.ts";

const DEFAULT_REQUEST_TIMEOUT_MS = 10_000;
const DEGRADED_BACKEND_NOTICE =
  "Skein services are currently unavailable. Sign-in will resume once service health recovers.";

export interface AuthenticatedSessionState {
  readonly kind: "authenticated";
  readonly googleLoginEnabled: boolean;
  readonly user: AuthenticatedUser;
  readonly studioRegistration: StudioRegistrationPolicy;
  readonly profile: Profile | null;
  readonly profileLoading: boolean;
  readonly profileError: string | null;
  readonly pronounPresets: readonly PronounPreset[];
  readonly presetsLoading: boolean;
  readonly presetsLoaded: boolean;
  readonly studios: readonly Studio[];
  readonly studiosLoading: boolean;
  readonly studiosError: string | null;
  readonly studiosLoaded: boolean;
  readonly loggingOut: boolean;
  readonly logoutError: string | null;
}

export type SessionViewState =
  | { readonly kind: "checking" }
  | {
      readonly kind: "unauthenticated";
      readonly googleLoginEnabled: boolean;
      readonly notice: string | null;
    }
  | AuthenticatedSessionState;

export interface SessionControllerOptions {
  readonly getFetchImpl: () => typeof fetch | undefined;
  readonly getTimeoutMs: () => number | undefined;
}

export function createSessionController(options: SessionControllerOptions) {
  const [healthState, setHealthState] = createSignal<HealthViewState>({ kind: "checking" });
  const [sessionState, setSessionState] = createSignal<SessionViewState>({ kind: "checking" });
  const tracker = createRequestTracker(() => options.getTimeoutMs() ?? DEFAULT_REQUEST_TIMEOUT_MS);

  const updateAuthenticatedSession = (
    generation: number,
    updater: (current: AuthenticatedSessionState) => AuthenticatedSessionState,
  ): void => {
    if (!tracker.isCurrentGeneration(generation)) {
      return;
    }
    setSessionState((current) => (current.kind === "authenticated" ? updater(current) : current));
  };

  const expireAuthenticatedSession = (generation: number, notice: string): void => {
    if (!tracker.isCurrentGeneration(generation)) {
      return;
    }
    tracker.nextGeneration();
    tracker.abortAllRequests();
    inviteActions.onSessionExpired();
    requestActions.resetAll();
    setSessionState((current) => ({
      kind: "unauthenticated",
      googleLoginEnabled: current.kind !== "checking" ? current.googleLoginEnabled : false,
      notice,
    }));
  };

  const profileActions = createProfileSessionActions({
    tracker,
    getFetchImpl: options.getFetchImpl,
    getSessionState: sessionState,
    updateAuthenticatedSession,
    expireAuthenticatedSession,
  });

  const inviteActions = createStudioInviteSessionActions({
    tracker,
    getFetchImpl: options.getFetchImpl,
    getSessionState: sessionState,
    expireAuthenticatedSession,
  });

  const studioActions = createStudioSessionActions({
    tracker,
    getFetchImpl: options.getFetchImpl,
    updateAuthenticatedSession,
    expireAuthenticatedSession,
    onInviteRedeemed: inviteActions.onInviteRedeemed,
    onInviteRedemptionRejected: inviteActions.reinspectPendingInviteQuietly,
  });

  const requestActions = createStudioRequestSessionActions({
    tracker,
    getFetchImpl: options.getFetchImpl,
    getSessionState: sessionState,
    expireAuthenticatedSession,
    refreshSessionMetadata: studioActions.refreshSessionMetadata,
    loadMyStudios: studioActions.loadMyStudios,
  });

  const refreshStatus = async (): Promise<void> => {
    tracker.abortAllRequests();
    const generation = tracker.nextGeneration();
    inviteActions.resetAdminInvites();
    requestActions.resetAll();
    setHealthState({ kind: "checking" });
    setSessionState({ kind: "checking" });

    let healthStatus: "UP" | "DOWN" = "DOWN";
    const healthRequest = tracker.startRequest(generation);
    try {
      const snapshot = await fetchHealthStatus(
        options.getFetchImpl(),
        healthRequest.controller.signal,
      );
      if (!tracker.isCurrentGeneration(generation)) {
        return;
      }
      setHealthState({ kind: "resolved", snapshot });
      healthStatus = snapshot.status;
    } finally {
      tracker.finishRequest(healthRequest);
    }

    if (healthStatus !== "UP") {
      inviteActions.syncForUnauthenticated();
      setSessionState({
        kind: "unauthenticated",
        googleLoginEnabled: false,
        notice: DEGRADED_BACKEND_NOTICE,
      });
      return;
    }

    const sessionRequest = tracker.startRequest(generation);
    try {
      const session = await fetchAuthSession(
        options.getFetchImpl(),
        sessionRequest.controller.signal,
      );
      if (!tracker.isCurrentGeneration(generation)) {
        return;
      }
      if (!session.authenticated) {
        inviteActions.syncForUnauthenticated();
        setSessionState({
          kind: "unauthenticated",
          googleLoginEnabled: session.googleLoginEnabled,
          notice: session.errorDetail,
        });
        return;
      }

      const needsOnboarding = !session.user.onboardingCompleted;
      setSessionState({
        kind: "authenticated",
        googleLoginEnabled: session.googleLoginEnabled,
        user: session.user,
        studioRegistration: session.studioRegistration,
        profile: null,
        profileLoading: !needsOnboarding,
        profileError: null,
        pronounPresets: [],
        presetsLoading: needsOnboarding,
        presetsLoaded: false,
        studios: [],
        studiosLoading: !needsOnboarding,
        studiosError: null,
        studiosLoaded: false,
        loggingOut: false,
        logoutError: null,
      });

      if (needsOnboarding) {
        inviteActions.syncForOnboarding();
        void profileActions.loadPronounPresets(generation);
      } else {
        void profileActions.loadMyProfile(generation);
        void studioActions.loadMyStudios(generation);
        inviteActions.syncForWorkspace(generation, session.user.instanceAdmin);
        requestActions.syncForWorkspace(generation, session.user, session.studioRegistration);
      }
    } finally {
      tracker.finishRequest(sessionRequest);
    }
  };

  const handleCompleteOnboarding = async (
    payload: CompleteOnboardingRequest,
  ): Promise<ProfileActionOutcome> => {
    const generation = tracker.currentGeneration();
    const request = tracker.startRequest(generation);
    try {
      const result = await completeOnboarding(
        payload,
        options.getFetchImpl(),
        request.controller.signal,
      );
      if (!tracker.isCurrentGeneration(generation)) {
        return { ok: false, errorDetail: null };
      }
      if (result.ok) {
        let updatedUser: AuthenticatedUser | null = null;
        let updatedPolicy: StudioRegistrationPolicy | null = null;
        updateAuthenticatedSession(generation, (current) => {
          updatedUser = {
            ...current.user,
            displayName: result.data.profile.displayName,
            onboardingCompleted: true,
          };
          updatedPolicy = {
            ...current.studioRegistration,
            canCreateStudio: canCreateAfterOnboarding(current.user, current.studioRegistration),
            canRequestStudio: canRequestAfterOnboarding(current.user, current.studioRegistration),
          };
          return {
            ...current,
            user: updatedUser,
            studioRegistration: updatedPolicy,
            profile: result.data.profile,
            profileLoading: false,
            profileError: null,
            studiosLoading: true,
            studiosError: null,
          };
        });
        void studioActions.loadMyStudios(generation);
        if (updatedUser !== null && updatedPolicy !== null) {
          const nextUser: AuthenticatedUser = updatedUser;
          const nextPolicy: StudioRegistrationPolicy = updatedPolicy;
          inviteActions.syncForWorkspace(generation, nextUser.instanceAdmin);
          requestActions.syncForWorkspace(generation, nextUser, nextPolicy);
        }
        return { ok: true, errorDetail: null };
      }
      if (result.httpStatus === 401) {
        expireAuthenticatedSession(generation, result.errorDetail);
      }
      return { ok: false, errorDetail: result.errorDetail };
    } finally {
      tracker.finishRequest(request);
    }
  };

  const handleRetryStudios = (): void => {
    const current = sessionState();
    if (
      current.kind !== "authenticated" ||
      !current.user.onboardingCompleted ||
      current.studiosLoading ||
      current.loggingOut
    ) {
      return;
    }
    void studioActions.loadMyStudios(tracker.currentGeneration());
  };

  const performLogout = async (preservePendingInvite: boolean): Promise<void> => {
    const current = sessionState();
    if (current.kind !== "authenticated" || current.loggingOut) {
      return;
    }

    const wasLoadingPresets = current.presetsLoading;
    const wasInspectingInvite = inviteActions.pendingStudioInvite()?.status === "inspecting";
    const shouldReloadAdminInvites =
      current.user.onboardingCompleted &&
      current.user.instanceAdmin &&
      !inviteActions.adminStudioInvites().loaded;
    const shouldReloadMyRequests =
      shouldLoadMyStudioRequestsOnBoot(current.user, current.studioRegistration) &&
      !requestActions.myStudioRequests().loaded;
    const shouldReloadAdminRequests =
      current.user.onboardingCompleted &&
      current.user.instanceAdmin &&
      !requestActions.adminStudioRequests().loaded;

    tracker.abortAllRequests();
    const generation = tracker.nextGeneration();
    inviteActions.onLogoutStarted();
    requestActions.onLogoutStarted();
    setSessionState({
      ...current,
      profileLoading: false,
      presetsLoading: false,
      studiosLoading: false,
      loggingOut: true,
      logoutError: null,
    });

    const logoutRequest = tracker.startRequest(generation);
    try {
      const result = await logoutSession(options.getFetchImpl(), logoutRequest.controller.signal);
      if (!tracker.isCurrentGeneration(generation)) {
        return;
      }
      if (result.ok) {
        inviteActions.onLogoutSucceeded(preservePendingInvite);
        requestActions.resetAll();
        setSessionState({
          kind: "unauthenticated",
          googleLoginEnabled: current.googleLoginEnabled,
          notice: null,
        });
      } else {
        const shouldReloadProfile = current.user.onboardingCompleted && current.profile === null;
        const shouldReloadPresets =
          !current.presetsLoaded && (!current.user.onboardingCompleted || wasLoadingPresets);
        const shouldReloadStudios = current.user.onboardingCompleted && !current.studiosLoaded;
        setSessionState({
          ...current,
          profileLoading: shouldReloadProfile,
          profileError: shouldReloadProfile ? null : current.profileError,
          presetsLoading: shouldReloadPresets,
          studiosLoading: shouldReloadStudios,
          studiosError: shouldReloadStudios ? null : current.studiosError,
          loggingOut: false,
          logoutError: result.errorDetail,
        });
        if (shouldReloadPresets) {
          void profileActions.loadPronounPresets(generation);
        }
        if (shouldReloadProfile) {
          void profileActions.loadMyProfile(generation);
        }
        if (shouldReloadStudios) {
          void studioActions.loadMyStudios(generation);
        }
        inviteActions.onLogoutFailed(generation, wasInspectingInvite, shouldReloadAdminInvites);
        requestActions.onLogoutFailed(
          generation,
          shouldReloadMyRequests,
          shouldReloadAdminRequests,
        );
      }
    } finally {
      tracker.finishRequest(logoutRequest);
    }
  };

  return {
    healthState,
    sessionState,
    pendingStudioInvite: inviteActions.pendingStudioInvite,
    adminStudioInvites: inviteActions.adminStudioInvites,
    myStudioRequests: requestActions.myStudioRequests,
    adminStudioRequests: requestActions.adminStudioRequests,
    refreshStatus,
    handleCompleteOnboarding,
    handleSaveProfile: profileActions.handleSaveProfile,
    handleCreateStudio: studioActions.handleCreateStudio,
    handleRetryProfile: profileActions.handleRetryProfile,
    handleRetryStudios,
    handleEnsurePronounPresets: profileActions.handleEnsurePronounPresets,
    handleLogout: () => performLogout(false),
    handleSwitchAccountForInvite: () => performLogout(true),
    handleDismissPendingInvite: inviteActions.handleDismissPendingInvite,
    handleRetryInspectInvite: inviteActions.handleRetryInspectInvite,
    handleRetryStudioInvites: inviteActions.handleRetryStudioInvites,
    handleLoadNextStudioInvitesPage: inviteActions.handleLoadNextStudioInvitesPage,
    handleCreateStudioInvite: inviteActions.handleCreateStudioInvite,
    handleRevokeStudioInvite: inviteActions.handleRevokeStudioInvite,
    handleDismissMintedInvite: inviteActions.handleDismissMintedInvite,
    handleRetryMyStudioRequests: requestActions.handleRetryMyStudioRequests,
    handleLoadMoreMyStudioRequests: requestActions.handleLoadMoreMyStudioRequests,
    handleCreateStudioRequest: requestActions.handleCreateStudioRequest,
    handleCancelStudioRequest: requestActions.handleCancelStudioRequest,
    handleSelectAdminStudioRequestsFilter: requestActions.handleSelectAdminStudioRequestsFilter,
    handleRetryAdminStudioRequests: requestActions.handleRetryAdminStudioRequests,
    handleLoadMoreAdminStudioRequests: requestActions.handleLoadMoreAdminStudioRequests,
    handleApproveStudioRequest: requestActions.handleApproveStudioRequest,
    handleRejectStudioRequest: requestActions.handleRejectStudioRequest,
    handleHashChange: inviteActions.handleHashChange,
    dispose: tracker.dispose,
  };
}
