import type { HealthSnapshot } from "../api/healthClient.ts";

export type HealthViewState =
  { readonly kind: "checking" } | { readonly kind: "resolved"; readonly snapshot: HealthSnapshot };

export interface HealthStatusCardProps {
  readonly state: HealthViewState;
  readonly onRefresh: () => void;
}

function resolveStatusLabel(state: HealthViewState): string {
  return state.kind === "checking" ? "CHECKING" : state.snapshot.status;
}

function resolveStatusDetail(state: HealthViewState): string {
  return state.kind === "checking"
    ? "Querying /healthz through the edge proxy."
    : state.snapshot.detail;
}

function resolveBadgeClass(state: HealthViewState): string {
  if (state.kind === "checking") {
    return "border-sky-400/40 bg-sky-500/15 text-sky-200";
  }
  return state.snapshot.status === "UP"
    ? "border-emerald-400/40 bg-emerald-500/15 text-emerald-200"
    : "border-rose-400/40 bg-rose-500/15 text-rose-200";
}

export function HealthStatusCard(props: HealthStatusCardProps) {
  return (
    <section
      data-testid="health-status-card"
      aria-labelledby="system-status-heading"
      aria-busy={props.state.kind === "checking" ? "true" : "false"}
      class="rounded-2xl border border-slate-800 bg-slate-900/80 p-6 shadow-xl shadow-slate-950/50"
    >
      <div class="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h2 id="system-status-heading" class="text-lg font-semibold text-slate-100">
            Service health
          </h2>
          <p class="mt-1 text-sm text-slate-400">Live status from GET /healthz</p>
        </div>
        <span
          role="status"
          aria-live="polite"
          aria-label={`Service status: ${resolveStatusLabel(props.state)}`}
          data-testid="health-status"
          class={`inline-flex items-center rounded-full border px-4 py-1.5 text-sm font-semibold tracking-wide ${resolveBadgeClass(props.state)}`}
        >
          {resolveStatusLabel(props.state)}
        </span>
      </div>

      <p class="mt-5 text-sm text-slate-300" data-testid="health-detail">
        {resolveStatusDetail(props.state)}
      </p>

      <div class="mt-6 flex flex-wrap items-center justify-between gap-4 border-t border-slate-800 pt-4">
        <span class="text-xs text-slate-400">
          {props.state.kind === "resolved" && props.state.snapshot.httpStatus !== null
            ? `HTTP ${props.state.snapshot.httpStatus}`
            : "Awaiting HTTP response"}
        </span>
        <button
          type="button"
          onClick={() => props.onRefresh()}
          disabled={props.state.kind === "checking"}
          class="rounded-lg border border-sky-400/40 bg-sky-500/15 px-4 py-2 text-sm font-medium text-sky-100 transition hover:bg-sky-500/25 disabled:cursor-not-allowed disabled:opacity-60"
        >
          Refresh status
        </button>
      </div>
    </section>
  );
}
