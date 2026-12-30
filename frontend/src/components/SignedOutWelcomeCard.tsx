import { Show } from "solid-js";
import {
  PendingStudioInviteBanner,
  type PendingStudioInviteBannerProps,
} from "./PendingStudioInviteBanner.tsx";

export interface SignedOutWelcomeCardProps {
  readonly googleLoginEnabled: boolean;
  readonly notice?: string | null;
  readonly pendingInvite?: PendingStudioInviteBannerProps | null;
}

export function SignedOutWelcomeCard(props: SignedOutWelcomeCardProps) {
  return (
    <section
      data-testid="signed-out-view"
      aria-labelledby="signed-out-heading"
      class="rounded-2xl border border-slate-800 bg-slate-900/85 p-6 shadow-xl shadow-slate-950/50 sm:p-8"
    >
      <span class="inline-flex items-center rounded-full border border-sky-400/30 bg-sky-500/10 px-3 py-1 text-xs font-medium tracking-wide text-sky-200">
        Welcome to Skein
      </span>

      <h2 id="signed-out-heading" class="mt-4 text-2xl font-bold tracking-tight text-white">
        Sign in to your Skein account
      </h2>

      <p class="mt-2 max-w-2xl text-sm leading-6 text-slate-300">
        Sign in to access your profile, coordinate with your studios, and keep track of upcoming
        event schedules across your larp and interactive theatre communities.
      </p>

      <Show when={props.notice}>
        {(noticeText) => (
          <div
            role="status"
            data-testid="signed-out-notice"
            class="mt-5 rounded-xl border border-rose-400/30 bg-rose-500/10 px-4 py-3 text-sm text-rose-200"
          >
            {noticeText()}
          </div>
        )}
      </Show>

      <Show when={props.pendingInvite}>
        {(invite) => (
          <PendingStudioInviteBanner
            status={invite().status}
            expireTime={invite().expireTime}
            errorDetail={invite().errorDetail}
            persisted={invite().persisted}
            disabled={invite().disabled}
            onDismiss={invite().onDismiss}
            onSwitchAccount={invite().onSwitchAccount}
            onRetryInspect={invite().onRetryInspect}
          />
        )}
      </Show>

      <div class="mt-6">
        <Show
          when={props.googleLoginEnabled}
          fallback={
            <div
              role="status"
              data-testid="google-login-disabled-notice"
              class="rounded-xl border border-amber-400/30 bg-amber-500/10 px-4 py-3 text-sm text-amber-200"
            >
              Google sign-in is not currently configured for this server.
            </div>
          }
        >
          <a
            href="/api/auth/login/google"
            data-testid="google-login-link"
            class="inline-flex items-center gap-3 rounded-xl border border-sky-300/40 bg-sky-400 px-5 py-3 text-sm font-semibold text-slate-950 shadow-lg shadow-sky-950/50 transition hover:bg-sky-300 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-sky-300"
          >
            <svg aria-hidden="true" viewBox="0 0 24 24" class="h-4 w-4 fill-current">
              <path d="M12 10.2v3.9h5.5c-.24 1.25-.96 2.31-2.04 3.02l3.3 2.56c1.92-1.77 3.03-4.38 3.03-7.48 0-.72-.06-1.42-.18-2.09H12z" />
              <path d="M12 22c2.75 0 5.06-.91 6.75-2.46l-3.3-2.56c-.91.61-2.08.97-3.45.97-2.65 0-4.9-1.79-5.7-4.2l-3.41 2.63C4.57 19.72 8.02 22 12 22z" />
              <path d="M6.3 13.75a5.97 5.97 0 0 1 0-3.5L2.89 7.62a9.99 9.99 0 0 0 0 8.76l3.41-2.63z" />
              <path d="M12 6.05c1.5 0 2.84.52 3.9 1.53l2.92-2.92C17.05 3.01 14.74 2 12 2 8.02 2 4.57 4.28 2.89 7.62l3.41 2.63c.8-2.41 3.05-4.2 5.7-4.2z" />
            </svg>
            <span>Sign in with Google</span>
          </a>
        </Show>
      </div>

      <dl class="mt-8 grid gap-4 border-t border-slate-800 pt-6 sm:grid-cols-3">
        <div class="rounded-xl border border-slate-800/90 bg-slate-950/60 p-4">
          <dt class="text-xs font-semibold uppercase tracking-wider text-sky-300">Profile</dt>
          <dd class="mt-1.5 text-sm text-slate-300">
            Maintain your player identity and verified primary email in one place.
          </dd>
        </div>
        <div class="rounded-xl border border-slate-800/90 bg-slate-950/60 p-4">
          <dt class="text-xs font-semibold uppercase tracking-wider text-sky-300">Studios</dt>
          <dd class="mt-1.5 text-sm text-slate-300">
            Connect with larp studios and interactive theatre teams you participate in.
          </dd>
        </div>
        <div class="rounded-xl border border-slate-800/90 bg-slate-950/60 p-4">
          <dt class="text-xs font-semibold uppercase tracking-wider text-sky-300">
            Event schedules
          </dt>
          <dd class="mt-1.5 text-sm text-slate-300">
            Follow upcoming runs, casting milestones, and venue schedules.
          </dd>
        </div>
      </dl>
    </section>
  );
}
