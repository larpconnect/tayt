import { Show } from "solid-js";
import type { AuthenticatedUser } from "../api/authClient.ts";

export interface SignedInWorkspaceCardProps {
  readonly user: AuthenticatedUser;
  readonly loggingOut: boolean;
  readonly logoutError: string | null;
  readonly onLogout: () => void;
}

export function extractInitials(displayName: string): string {
  const words = displayName.trim().split(/\s+/).filter(Boolean);
  const first = words[0];
  if (first === undefined) {
    return "U";
  }
  const last = words.length > 1 ? words[words.length - 1] : undefined;
  return last !== undefined
    ? `${first.charAt(0)}${last.charAt(0)}`.toUpperCase()
    : first.charAt(0).toUpperCase();
}

export function SignedInWorkspaceCard(props: SignedInWorkspaceCardProps) {
  return (
    <section
      data-testid="signed-in-view"
      aria-labelledby="signed-in-heading"
      class="rounded-2xl border border-emerald-500/35 bg-gradient-to-br from-slate-900 via-slate-900 to-emerald-950/35 p-6 shadow-xl shadow-slate-950/60 sm:p-8"
    >
      <div class="flex flex-wrap items-start justify-between gap-4">
        <div>
          <span class="inline-flex items-center rounded-full border border-emerald-400/40 bg-emerald-500/15 px-3 py-1 text-xs font-semibold tracking-wide text-emerald-200">
            Authenticated workspace
          </span>
          <h2 id="signed-in-heading" class="mt-3 text-2xl font-bold tracking-tight text-white">
            Your Skein workspace
          </h2>
          <p class="mt-1 text-sm text-slate-300">
            You are signed in and ready to manage your profile, studios, and event schedules.
          </p>
        </div>

        <button
          type="button"
          data-testid="logout-button"
          disabled={props.loggingOut}
          onClick={() => props.onLogout()}
          class="inline-flex items-center rounded-xl border border-slate-600 bg-slate-800/90 px-4 py-2.5 text-sm font-semibold text-slate-100 transition hover:border-rose-400/50 hover:bg-rose-500/15 hover:text-rose-100 disabled:cursor-not-allowed disabled:opacity-60"
        >
          {props.loggingOut ? "Signing out..." : "Sign out"}
        </button>
      </div>

      <Show when={props.logoutError}>
        {(errorMessage) => (
          <div
            role="alert"
            data-testid="logout-error"
            class="mt-5 rounded-xl border border-rose-400/40 bg-rose-500/15 px-4 py-3 text-sm text-rose-200"
          >
            {errorMessage()}
          </div>
        )}
      </Show>

      <div class="mt-6 flex flex-wrap items-center gap-4 rounded-xl border border-emerald-500/25 bg-slate-950/70 p-5">
        <div
          aria-hidden="true"
          class="flex h-12 w-12 shrink-0 items-center justify-center rounded-full border border-emerald-400/40 bg-emerald-500/20 text-base font-bold text-emerald-100"
        >
          {extractInitials(props.user.displayName)}
        </div>
        <div class="min-w-0">
          <p class="text-xs font-medium uppercase tracking-wider text-emerald-300">Signed in as</p>
          <p
            data-testid="user-display-name"
            class="mt-0.5 truncate text-lg font-semibold text-white"
          >
            {props.user.displayName}
          </p>
          <p data-testid="user-primary-email" class="truncate text-sm text-slate-300">
            {props.user.primaryEmail}
          </p>
        </div>
      </div>

      <div
        data-testid="workspace-overview"
        class="mt-6 grid gap-4 border-t border-slate-800 pt-6 sm:grid-cols-3"
      >
        <div class="rounded-xl border border-slate-800/90 bg-slate-950/60 p-4">
          <h3 class="text-sm font-semibold text-emerald-200">Profile active</h3>
          <p class="mt-1 text-xs leading-5 text-slate-300">
            Verified account identity connected for {props.user.displayName}.
          </p>
        </div>
        <div class="rounded-xl border border-slate-800/90 bg-slate-950/60 p-4">
          <h3 class="text-sm font-semibold text-emerald-200">Studios</h3>
          <p class="mt-1 text-xs leading-5 text-slate-300">
            Studio memberships and organizer spaces will appear here as you join them.
          </p>
        </div>
        <div class="rounded-xl border border-slate-800/90 bg-slate-950/60 p-4">
          <h3 class="text-sm font-semibold text-emerald-200">Event schedules</h3>
          <p class="mt-1 text-xs leading-5 text-slate-300">
            Upcoming larp sessions and calendar updates will sync to this workspace.
          </p>
        </div>
      </div>
    </section>
  );
}
