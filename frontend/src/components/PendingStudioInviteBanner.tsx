import { Show } from "solid-js";
import type { PendingStudioInviteStatus } from "../state/studioInviteSessionActions.ts";

export type PendingStudioInviteBannerStatus = PendingStudioInviteStatus;

export interface PendingStudioInviteBannerProps {
  readonly status: PendingStudioInviteBannerStatus;
  readonly expireTime?: string | null;
  readonly errorDetail?: string | null;
  readonly persisted?: boolean;
  readonly disabled?: boolean;
  readonly onDismiss: () => void;
  readonly onSwitchAccount?: () => void;
  readonly onRetryInspect?: () => void;
}

interface BannerMeta {
  readonly message: string;
  readonly role: "status" | "alert";
  readonly containerClass: string;
}

const STORAGE_UNAVAILABLE_CONTAINER_CLASS = "border-amber-400/40 bg-amber-500/15 text-amber-100";
const STORAGE_UNAVAILABLE_ONBOARDING_MESSAGE =
  "You opened a studio invitation link. Complete account setup below to check your invite and create your studio.";
const STORAGE_UNAVAILABLE_WARNING =
  "Browser session storage is disabled or unavailable, so this invite link will not survive a sign-in redirect or page reload. Enable session storage or re-open the invite link after signing in.";

const BANNER_META: Record<PendingStudioInviteBannerStatus, BannerMeta> = {
  "pending-auth": {
    message:
      "You opened a studio invitation link. Sign in with Google to check this invite and create your studio.",
    role: "status",
    containerClass: "border-sky-400/35 bg-sky-500/10 text-sky-100",
  },
  "pending-onboarding": {
    message:
      "Your studio invitation link is saved. Complete account setup below to check your invite and create your studio.",
    role: "status",
    containerClass: "border-sky-400/35 bg-sky-500/10 text-sky-100",
  },
  inspecting: {
    message: "Checking your studio invitation link...",
    role: "status",
    containerClass: "border-sky-400/35 bg-sky-500/10 text-sky-100",
  },
  USABLE: {
    message: "Your studio invitation link is ready. Use Create studio below to set up your studio.",
    role: "status",
    containerClass: "border-emerald-400/40 bg-emerald-500/15 text-emerald-100",
  },
  EMAIL_MISMATCH: {
    message:
      "This studio invitation link is restricted to a different verified email address. Sign out to switch to the invited account, or dismiss this invite.",
    role: "alert",
    containerClass: "border-amber-400/40 bg-amber-500/15 text-amber-100",
  },
  EXPIRED: {
    message:
      "This studio invitation link has expired. Ask an Instance Admin for a new invite link.",
    role: "alert",
    containerClass: "border-amber-400/40 bg-amber-500/15 text-amber-100",
  },
  ALREADY_REDEEMED: {
    message: "This studio invitation link has already been used.",
    role: "alert",
    containerClass: "border-slate-700 bg-slate-900 text-slate-200",
  },
  REVOKED: {
    message: "This studio invitation link has been revoked by an Instance Admin.",
    role: "alert",
    containerClass: "border-rose-400/40 bg-rose-500/15 text-rose-100",
  },
  INVALID_TOKEN: {
    message:
      "This studio invitation link is invalid or incomplete. Check that you copied the full link, or ask an Instance Admin for a new one.",
    role: "alert",
    containerClass: "border-rose-400/40 bg-rose-500/15 text-rose-100",
  },
  ERROR: {
    message: "Unable to check your studio invitation link right now. Please try again.",
    role: "alert",
    containerClass: "border-amber-400/40 bg-amber-500/15 text-amber-100",
  },
};

export function PendingStudioInviteBanner(props: PendingStudioInviteBannerProps) {
  const meta = (): BannerMeta => BANNER_META[props.status];

  const showStorageWarning = (): boolean =>
    props.persisted === false &&
    (props.status === "pending-auth" || props.status === "pending-onboarding");

  const effectiveRole = (): "status" | "alert" => (showStorageWarning() ? "alert" : meta().role);

  const effectiveContainerClass = (): string =>
    showStorageWarning() ? STORAGE_UNAVAILABLE_CONTAINER_CLASS : meta().containerClass;

  const resolveMessage = (): string => {
    if (props.status === "pending-onboarding" && showStorageWarning()) {
      return STORAGE_UNAVAILABLE_ONBOARDING_MESSAGE;
    }
    if (props.status === "ERROR") {
      const detail = props.errorDetail?.trim();
      if (detail !== undefined && detail.length > 0) {
        return detail;
      }
    }
    return meta().message;
  };

  const usableExpireTime = (): string | null => {
    if (props.status !== "USABLE") {
      return null;
    }
    const trimmed = props.expireTime?.trim();
    return trimmed !== undefined && trimmed.length > 0 ? trimmed : null;
  };

  return (
    <div
      data-testid="studio-invite-banner"
      data-invite-status={props.status}
      role={effectiveRole()}
      aria-live={effectiveRole() === "status" ? "polite" : undefined}
      aria-busy={props.status === "inspecting" ? "true" : undefined}
      class={`mt-5 rounded-xl border px-4 py-3.5 text-sm ${effectiveContainerClass()}`}
    >
      <div class="flex flex-wrap items-start justify-between gap-3">
        <div class="min-w-0 flex-1">
          <p data-testid="studio-invite-banner-message" class="leading-5">
            {resolveMessage()}
          </p>
          <Show when={showStorageWarning()}>
            <p
              data-testid="studio-invite-storage-warning"
              class="mt-1.5 text-xs leading-5 text-amber-200"
            >
              {STORAGE_UNAVAILABLE_WARNING}
            </p>
          </Show>
          <Show when={usableExpireTime()}>
            {(expireTime) => (
              <p
                data-testid="studio-invite-banner-expire-time"
                class="mt-1 text-xs text-emerald-200/90"
              >
                Expires {expireTime()}
              </p>
            )}
          </Show>
        </div>

        <div class="flex flex-wrap items-center gap-2">
          <Show when={props.status === "EMAIL_MISMATCH" ? props.onSwitchAccount : undefined}>
            {(switchAccount) => (
              <button
                type="button"
                data-testid="studio-invite-switch-account-button"
                disabled={Boolean(props.disabled)}
                onClick={() => switchAccount()()}
                class="rounded-lg border border-amber-300/50 bg-amber-400/20 px-3 py-1.5 text-xs font-semibold text-amber-100 transition hover:bg-amber-400/30 disabled:cursor-not-allowed disabled:opacity-60"
              >
                Sign out to switch account
              </button>
            )}
          </Show>

          <Show when={props.status === "ERROR" ? props.onRetryInspect : undefined}>
            {(retryInspect) => (
              <button
                type="button"
                data-testid="studio-invite-retry-inspect-button"
                disabled={Boolean(props.disabled)}
                onClick={() => retryInspect()()}
                class="rounded-lg border border-amber-300/50 bg-amber-400/20 px-3 py-1.5 text-xs font-semibold text-amber-100 transition hover:bg-amber-400/30 disabled:cursor-not-allowed disabled:opacity-60"
              >
                Retry check
              </button>
            )}
          </Show>

          <button
            type="button"
            data-testid="studio-invite-dismiss-button"
            disabled={Boolean(props.disabled)}
            onClick={() => props.onDismiss()}
            class="rounded-lg border border-slate-600/80 bg-slate-950/60 px-3 py-1.5 text-xs font-semibold text-slate-200 transition hover:border-slate-400 hover:text-white disabled:cursor-not-allowed disabled:opacity-60"
          >
            Dismiss invite
          </button>
        </div>
      </div>
    </div>
  );
}
