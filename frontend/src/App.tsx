import { createSignal, onSettled } from "solid-js";
import { fetchHealthStatus } from "./api/healthClient.ts";
import { HealthStatusCard, type HealthViewState } from "./components/HealthStatusCard.tsx";

const DEFAULT_HEALTH_TIMEOUT_MS = 10_000;

export interface AppProps {
  readonly fetchImpl?: typeof fetch;
  readonly timeoutMs?: number;
}

export function App(props: AppProps = {}) {
  const [state, setState] = createSignal<HealthViewState>({ kind: "checking" });
  let active = true;
  let requestSequence = 0;
  let activeController: AbortController | null = null;

  const abortActiveRequest = (): void => {
    if (activeController !== null) {
      activeController.abort();
      activeController = null;
    }
  };

  const refreshStatus = async (): Promise<void> => {
    abortActiveRequest();
    const currentSequence = ++requestSequence;
    const controller = new AbortController();
    activeController = controller;
    const timer = setTimeout(
      () => controller.abort(),
      props.timeoutMs ?? DEFAULT_HEALTH_TIMEOUT_MS,
    );
    setState({ kind: "checking" });
    try {
      const snapshot = await fetchHealthStatus(props.fetchImpl, controller.signal);
      if (active && currentSequence === requestSequence) {
        setState({ kind: "resolved", snapshot });
      }
    } finally {
      clearTimeout(timer);
      if (activeController === controller) {
        activeController = null;
      }
    }
  };

  onSettled(() => {
    void refreshStatus();
    return () => {
      active = false;
      abortActiveRequest();
    };
  });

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
            Status console
          </span>
        </div>
      </header>

      <main class="mx-auto max-w-4xl px-6 py-10">
        <HealthStatusCard state={state()} onRefresh={() => void refreshStatus()} />
      </main>
    </div>
  );
}
