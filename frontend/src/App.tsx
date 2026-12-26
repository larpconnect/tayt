import { createSignal, Match, onSettled, Switch } from "solid-js";
import { type AuthenticatedUser, fetchAuthSession, logoutSession } from "./api/authClient.ts";
import { fetchHealthStatus } from "./api/healthClient.ts";
import { HealthStatusCard, type HealthViewState } from "./components/HealthStatusCard.tsx";
import { SignedInWorkspaceCard } from "./components/SignedInWorkspaceCard.tsx";
import { SignedOutWelcomeCard } from "./components/SignedOutWelcomeCard.tsx";

const DEFAULT_REQUEST_TIMEOUT_MS = 10_000;
const DEGRADED_BACKEND_NOTICE =
  "Skein services are currently unavailable. Sign-in will resume once service health recovers.";

export interface AppProps {
  readonly fetchImpl?: typeof fetch;
  readonly timeoutMs?: number;
}

type SessionViewState =
  | { readonly kind: "checking" }
  | {
      readonly kind: "unauthenticated";
      readonly googleLoginEnabled: boolean;
      readonly notice: string | null;
    }
  | {
      readonly kind: "authenticated";
      readonly googleLoginEnabled: boolean;
      readonly user: AuthenticatedUser;
      readonly loggingOut: boolean;
      readonly logoutError: string | null;
    };

interface TrackedRequest {
  readonly sequence: number;
  readonly controller: AbortController;
  readonly timer: ReturnType<typeof setTimeout>;
}

export function App(props: AppProps = {}) {
  const [healthState, setHealthState] = createSignal<HealthViewState>({ kind: "checking" });
  const [sessionState, setSessionState] = createSignal<SessionViewState>({ kind: "checking" });
  let active = true;
  let requestSequence = 0;
  let activeController: AbortController | null = null;

  const abortActiveRequest = (): void => {
    if (activeController !== null) {
      activeController.abort();
      activeController = null;
    }
  };

  const startRequest = (): TrackedRequest => {
    abortActiveRequest();
    const sequence = ++requestSequence;
    const controller = new AbortController();
    activeController = controller;
    const timer = setTimeout(
      () => controller.abort(),
      props.timeoutMs ?? DEFAULT_REQUEST_TIMEOUT_MS,
    );
    return { sequence, controller, timer };
  };

  const finishRequest = (request: TrackedRequest): void => {
    clearTimeout(request.timer);
    if (activeController === request.controller) {
      activeController = null;
    }
  };

  const isCurrentRequest = (sequence: number): boolean => active && sequence === requestSequence;

  const refreshStatus = async (): Promise<void> => {
    const healthRequest = startRequest();
    setHealthState({ kind: "checking" });
    setSessionState({ kind: "checking" });

    let healthStatus: "UP" | "DOWN" = "DOWN";
    try {
      const snapshot = await fetchHealthStatus(props.fetchImpl, healthRequest.controller.signal);
      if (!isCurrentRequest(healthRequest.sequence)) {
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

    const sessionRequest = startRequest();
    try {
      const session = await fetchAuthSession(props.fetchImpl, sessionRequest.controller.signal);
      if (!isCurrentRequest(sessionRequest.sequence)) {
        return;
      }
      if (session.authenticated) {
        setSessionState({
          kind: "authenticated",
          googleLoginEnabled: session.googleLoginEnabled,
          user: session.user,
          loggingOut: false,
          logoutError: null,
        });
      } else {
        setSessionState({
          kind: "unauthenticated",
          googleLoginEnabled: session.googleLoginEnabled,
          notice: session.errorDetail,
        });
      }
    } finally {
      finishRequest(sessionRequest);
    }
  };

  const handleLogout = async (): Promise<void> => {
    const current = sessionState();
    if (current.kind !== "authenticated" || current.loggingOut) {
      return;
    }

    setSessionState({
      ...current,
      loggingOut: true,
      logoutError: null,
    });

    const logoutRequest = startRequest();
    try {
      const result = await logoutSession(props.fetchImpl, logoutRequest.controller.signal);
      if (!isCurrentRequest(logoutRequest.sequence)) {
        return;
      }
      if (result.ok) {
        setSessionState({
          kind: "unauthenticated",
          googleLoginEnabled: current.googleLoginEnabled,
          notice: null,
        });
      } else {
        setSessionState({
          ...current,
          loggingOut: false,
          logoutError: result.errorDetail,
        });
      }
    } finally {
      finishRequest(logoutRequest);
    }
  };

  onSettled(() => {
    void refreshStatus();
    return () => {
      active = false;
      abortActiveRequest();
    };
  });

  const authenticatedSession = () => {
    const current = sessionState();
    return current.kind === "authenticated" ? current : null;
  };

  const unauthenticatedSession = () => {
    const current = sessionState();
    return current.kind === "unauthenticated" ? current : null;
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
            {sessionState().kind === "authenticated" ? "Workspace" : "Status console"}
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
          <Match when={authenticatedSession()}>
            {(session) => (
              <SignedInWorkspaceCard
                user={session().user}
                loggingOut={session().loggingOut}
                logoutError={session().logoutError}
                onLogout={() => void handleLogout()}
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
