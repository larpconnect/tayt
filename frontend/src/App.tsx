import { createSignal, Match, onSettled, Switch } from "solid-js";
import { type AuthenticatedUser, fetchAuthSession, logoutSession } from "./api/authClient.ts";
import { fetchHealthStatus } from "./api/healthClient.ts";
import {
  type CompleteOnboardingRequest,
  completeOnboarding,
  fetchMyProfile,
  fetchPronounPresets,
  type Profile,
  type ProfileUpdateRequest,
  type PronounPreset,
  updateMyProfile,
} from "./api/profileClient.ts";
import { HealthStatusCard, type HealthViewState } from "./components/HealthStatusCard.tsx";
import { OnboardingCard } from "./components/OnboardingCard.tsx";
import type { ProfileActionOutcome } from "./components/ProfileFormFields.tsx";
import { SignedInWorkspaceCard } from "./components/SignedInWorkspaceCard.tsx";
import { SignedOutWelcomeCard } from "./components/SignedOutWelcomeCard.tsx";

const DEFAULT_REQUEST_TIMEOUT_MS = 10_000;
const DEGRADED_BACKEND_NOTICE =
  "Skein services are currently unavailable. Sign-in will resume once service health recovers.";

export interface AppProps {
  readonly fetchImpl?: typeof fetch;
  readonly timeoutMs?: number;
}

interface AuthenticatedSessionState {
  readonly kind: "authenticated";
  readonly googleLoginEnabled: boolean;
  readonly user: AuthenticatedUser;
  readonly profile: Profile | null;
  readonly profileLoading: boolean;
  readonly profileError: string | null;
  readonly pronounPresets: readonly PronounPreset[];
  readonly presetsLoading: boolean;
  readonly presetsLoaded: boolean;
  readonly loggingOut: boolean;
  readonly logoutError: string | null;
}

type SessionViewState =
  | { readonly kind: "checking" }
  | {
      readonly kind: "unauthenticated";
      readonly googleLoginEnabled: boolean;
      readonly notice: string | null;
    }
  | AuthenticatedSessionState;

interface TrackedRequest {
  readonly generation: number;
  readonly controller: AbortController;
  readonly timer: ReturnType<typeof setTimeout>;
}

export function App(props: AppProps = {}) {
  const [healthState, setHealthState] = createSignal<HealthViewState>({ kind: "checking" });
  const [sessionState, setSessionState] = createSignal<SessionViewState>({ kind: "checking" });
  let active = true;
  let sessionGeneration = 0;
  const activeRequests = new Set<TrackedRequest>();

  const abortAllRequests = (): void => {
    for (const request of activeRequests) {
      clearTimeout(request.timer);
      request.controller.abort();
    }
    activeRequests.clear();
  };

  const startRequest = (generation: number): TrackedRequest => {
    const controller = new AbortController();
    const timer = setTimeout(
      () => controller.abort(),
      props.timeoutMs ?? DEFAULT_REQUEST_TIMEOUT_MS,
    );
    const request: TrackedRequest = { generation, controller, timer };
    activeRequests.add(request);
    return request;
  };

  const finishRequest = (request: TrackedRequest): void => {
    clearTimeout(request.timer);
    activeRequests.delete(request);
  };

  const isCurrentGeneration = (generation: number): boolean =>
    active && generation === sessionGeneration;

  const updateAuthenticatedSession = (
    generation: number,
    updater: (current: AuthenticatedSessionState) => AuthenticatedSessionState,
  ): void => {
    if (!isCurrentGeneration(generation)) {
      return;
    }
    setSessionState((current) => (current.kind === "authenticated" ? updater(current) : current));
  };

  const expireAuthenticatedSession = (generation: number, notice: string): void => {
    if (!isCurrentGeneration(generation)) {
      return;
    }
    sessionGeneration += 1;
    abortAllRequests();
    setSessionState((current) => ({
      kind: "unauthenticated",
      googleLoginEnabled: current.kind !== "checking" ? current.googleLoginEnabled : false,
      notice,
    }));
  };

  const loadPronounPresets = async (generation: number): Promise<void> => {
    updateAuthenticatedSession(generation, (current) => ({
      ...current,
      presetsLoading: true,
    }));

    const request = startRequest(generation);
    try {
      const result = await fetchPronounPresets(props.fetchImpl, request.controller.signal);
      if (result.ok) {
        updateAuthenticatedSession(generation, (current) => ({
          ...current,
          pronounPresets: result.data,
          presetsLoading: false,
          presetsLoaded: true,
        }));
      } else if (result.httpStatus === 401) {
        expireAuthenticatedSession(generation, result.errorDetail);
      } else {
        updateAuthenticatedSession(generation, (current) => ({
          ...current,
          presetsLoading: false,
        }));
      }
    } finally {
      finishRequest(request);
    }
  };

  const loadMyProfile = async (generation: number): Promise<void> => {
    updateAuthenticatedSession(generation, (current) => ({
      ...current,
      profileLoading: true,
      profileError: null,
    }));

    const request = startRequest(generation);
    try {
      const result = await fetchMyProfile(props.fetchImpl, request.controller.signal);
      if (result.ok) {
        updateAuthenticatedSession(generation, (current) => ({
          ...current,
          user: {
            ...current.user,
            displayName: result.data.displayName,
          },
          profile: result.data,
          profileLoading: false,
          profileError: null,
        }));
      } else if (result.httpStatus === 401) {
        expireAuthenticatedSession(generation, result.errorDetail);
      } else {
        updateAuthenticatedSession(generation, (current) => ({
          ...current,
          profileLoading: false,
          profileError: result.errorDetail,
        }));
      }
    } finally {
      finishRequest(request);
    }
  };

  const refreshStatus = async (): Promise<void> => {
    abortAllRequests();
    const generation = ++sessionGeneration;
    setHealthState({ kind: "checking" });
    setSessionState({ kind: "checking" });

    let healthStatus: "UP" | "DOWN" = "DOWN";
    const healthRequest = startRequest(generation);
    try {
      const snapshot = await fetchHealthStatus(props.fetchImpl, healthRequest.controller.signal);
      if (!isCurrentGeneration(generation)) {
        return;
      }
      setHealthState({ kind: "resolved", snapshot });
      healthStatus = snapshot.status;
    } finally {
      finishRequest(healthRequest);
    }

    if (healthStatus !== "UP") {
      setSessionState({
        kind: "unauthenticated",
        googleLoginEnabled: false,
        notice: DEGRADED_BACKEND_NOTICE,
      });
      return;
    }

    const sessionRequest = startRequest(generation);
    try {
      const session = await fetchAuthSession(props.fetchImpl, sessionRequest.controller.signal);
      if (!isCurrentGeneration(generation)) {
        return;
      }
      if (!session.authenticated) {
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
        profile: null,
        profileLoading: !needsOnboarding,
        profileError: null,
        pronounPresets: [],
        presetsLoading: needsOnboarding,
        presetsLoaded: false,
        loggingOut: false,
        logoutError: null,
      });

      if (needsOnboarding) {
        void loadPronounPresets(generation);
      } else {
        void loadMyProfile(generation);
      }
    } finally {
      finishRequest(sessionRequest);
    }
  };

  const handleCompleteOnboarding = async (
    payload: CompleteOnboardingRequest,
  ): Promise<ProfileActionOutcome> => {
    const generation = sessionGeneration;
    const request = startRequest(generation);
    try {
      const result = await completeOnboarding(payload, props.fetchImpl, request.controller.signal);
      if (!isCurrentGeneration(generation)) {
        return { ok: false, errorDetail: null };
      }
      if (result.ok) {
        updateAuthenticatedSession(generation, (current) => ({
          ...current,
          user: {
            ...current.user,
            displayName: result.data.profile.displayName,
            onboardingCompleted: true,
          },
          profile: result.data.profile,
          profileLoading: false,
          profileError: null,
        }));
        return { ok: true, errorDetail: null };
      }
      if (result.httpStatus === 401) {
        expireAuthenticatedSession(generation, result.errorDetail);
      }
      return { ok: false, errorDetail: result.errorDetail };
    } finally {
      finishRequest(request);
    }
  };

  const handleSaveProfile = async (
    payload: ProfileUpdateRequest,
    updateMask: string,
  ): Promise<ProfileActionOutcome> => {
    const generation = sessionGeneration;
    const request = startRequest(generation);
    try {
      const result = await updateMyProfile(
        payload,
        updateMask,
        props.fetchImpl,
        request.controller.signal,
      );
      if (!isCurrentGeneration(generation)) {
        return { ok: false, errorDetail: null };
      }
      if (result.ok) {
        updateAuthenticatedSession(generation, (current) => ({
          ...current,
          user: {
            ...current.user,
            displayName: result.data.displayName,
          },
          profile: result.data,
          profileLoading: false,
          profileError: null,
        }));
        return { ok: true, errorDetail: null };
      }
      if (result.httpStatus === 401) {
        expireAuthenticatedSession(generation, result.errorDetail);
      }
      return { ok: false, errorDetail: result.errorDetail };
    } finally {
      finishRequest(request);
    }
  };

  const handleRetryProfile = (): void => {
    const current = sessionState();
    if (
      current.kind !== "authenticated" ||
      !current.user.onboardingCompleted ||
      current.profileLoading ||
      current.loggingOut
    ) {
      return;
    }
    void loadMyProfile(sessionGeneration);
  };

  const handleEnsurePronounPresets = (): void => {
    const current = sessionState();
    if (current.kind !== "authenticated" || current.presetsLoaded || current.presetsLoading) {
      return;
    }
    void loadPronounPresets(sessionGeneration);
  };

  const handleLogout = async (): Promise<void> => {
    const current = sessionState();
    if (current.kind !== "authenticated" || current.loggingOut) {
      return;
    }

    const wasLoadingPresets = current.presetsLoading;
    abortAllRequests();
    const generation = ++sessionGeneration;
    setSessionState({
      ...current,
      profileLoading: false,
      presetsLoading: false,
      loggingOut: true,
      logoutError: null,
    });

    const logoutRequest = startRequest(generation);
    try {
      const result = await logoutSession(props.fetchImpl, logoutRequest.controller.signal);
      if (!isCurrentGeneration(generation)) {
        return;
      }
      if (result.ok) {
        setSessionState({
          kind: "unauthenticated",
          googleLoginEnabled: current.googleLoginEnabled,
          notice: null,
        });
      } else {
        const shouldReloadProfile = current.user.onboardingCompleted && current.profile === null;
        const shouldReloadPresets =
          !current.presetsLoaded && (!current.user.onboardingCompleted || wasLoadingPresets);
        setSessionState({
          ...current,
          profileLoading: shouldReloadProfile,
          profileError: shouldReloadProfile ? null : current.profileError,
          presetsLoading: shouldReloadPresets,
          loggingOut: false,
          logoutError: result.errorDetail,
        });
        if (shouldReloadPresets) {
          void loadPronounPresets(generation);
        }
        if (shouldReloadProfile) {
          void loadMyProfile(generation);
        }
      }
    } finally {
      finishRequest(logoutRequest);
    }
  };

  onSettled(() => {
    void refreshStatus();
    return () => {
      active = false;
      abortAllRequests();
    };
  });

  const onboardingSession = () => {
    const current = sessionState();
    return current.kind === "authenticated" && !current.user.onboardingCompleted ? current : null;
  };

  const workspaceSession = () => {
    const current = sessionState();
    return current.kind === "authenticated" && current.user.onboardingCompleted ? current : null;
  };

  const unauthenticatedSession = () => {
    const current = sessionState();
    return current.kind === "unauthenticated" ? current : null;
  };

  const headerContextLabel = (): string => {
    const current = sessionState();
    if (current.kind !== "authenticated") {
      return "Status console";
    }
    return current.user.onboardingCompleted ? "Workspace" : "Onboarding";
  };

  return (
    <div class="min-h-screen">
      <header class="border-b border-slate-800/80 bg-slate-950/90">
        <div class="mx-auto flex max-w-4xl items-center justify-between px-6 py-5">
          <div>
            <h1 class="text-2xl font-bold tracking-tight text-white">Skein</h1>
            <p class="mt-0.5 text-sm text-slate-400">
              Platform frame for larp studios and interactive theatre groups
            </p>
          </div>
          <span class="rounded-md border border-slate-700 bg-slate-900 px-2.5 py-1 text-xs font-medium text-slate-300">
            {headerContextLabel()}
          </span>
        </div>
      </header>

      <main class="mx-auto max-w-4xl space-y-6 px-6 py-10">
        <Switch>
          <Match when={sessionState().kind === "checking"}>
            <section
              aria-busy="true"
              data-testid="session-loading"
              class="rounded-2xl border border-slate-800 bg-slate-900/70 p-6 shadow-xl shadow-slate-950/50"
            >
              <p class="text-sm font-medium text-slate-300">Checking Skein session...</p>
            </section>
          </Match>
          <Match when={onboardingSession()}>
            {(session) => (
              <OnboardingCard
                user={session().user}
                pronounPresets={session().pronounPresets}
                presetsLoading={session().presetsLoading}
                loggingOut={session().loggingOut}
                logoutError={session().logoutError}
                onLogout={() => void handleLogout()}
                onCompleteOnboarding={handleCompleteOnboarding}
              />
            )}
          </Match>
          <Match when={workspaceSession()}>
            {(session) => (
              <SignedInWorkspaceCard
                user={session().user}
                profile={session().profile}
                profileLoading={session().profileLoading}
                profileError={session().profileError}
                pronounPresets={session().pronounPresets}
                presetsLoading={session().presetsLoading}
                loggingOut={session().loggingOut}
                logoutError={session().logoutError}
                onLogout={() => void handleLogout()}
                onRetryProfile={handleRetryProfile}
                onEnsurePronounPresets={handleEnsurePronounPresets}
                onSaveProfile={handleSaveProfile}
              />
            )}
          </Match>
          <Match when={unauthenticatedSession()}>
            {(session) => (
              <SignedOutWelcomeCard
                googleLoginEnabled={session().googleLoginEnabled}
                notice={session().notice}
              />
            )}
          </Match>
        </Switch>

        <HealthStatusCard state={healthState()} onRefresh={() => void refreshStatus()} />
      </main>
    </div>
  );
}
