import { createSignal, For, onCleanup, Show } from "solid-js";
import {
  type CreateStudioInviteRequest,
  extractStudioInviteId,
  type StudioInvite,
  type StudioInviteState,
} from "../api/studioInviteClient.ts";
import type {
  CreateStudioInviteActionOutcome,
  MintedStudioInvite,
  RevokeStudioInviteActionOutcome,
} from "../state/studioInviteSessionActions.ts";
import { CreateStudioInviteForm } from "./CreateStudioInviteForm.tsx";
import { MintedStudioInvitePanel } from "./MintedStudioInvitePanel.tsx";

export interface StudioInvitesSectionProps {
  readonly invites: readonly StudioInvite[];
  readonly nextPageToken: string;
  readonly invitesLoading: boolean;
  readonly loadingMore: boolean;
  readonly invitesError: string | null;
  readonly mintedInvite: MintedStudioInvite | null;
  readonly revokingIds: readonly string[];
  readonly loggingOut: boolean;
  readonly origin?: string;
  readonly onRetryInvites: () => void;
  readonly onLoadMoreInvites: () => void;
  readonly onCreateInvite: (
    payload: CreateStudioInviteRequest,
  ) => Promise<CreateStudioInviteActionOutcome>;
  readonly onRevokeInvite: (inviteId: string) => Promise<RevokeStudioInviteActionOutcome>;
  readonly onDismissMintedInvite: () => void;
}

const INVITE_STATE_BADGE_CLASSES: Record<StudioInviteState, string> = {
  ACTIVE: "border-emerald-400/40 bg-emerald-500/15 text-emerald-200",
  REDEEMED: "border-sky-400/40 bg-sky-500/15 text-sky-200",
  REVOKED: "border-rose-400/40 bg-rose-500/15 text-rose-200",
  EXPIRED: "border-amber-400/40 bg-amber-500/15 text-amber-200",
};

export function StudioInvitesSection(props: StudioInvitesSectionProps) {
  const [creating, setCreating] = createSignal(false);
  const [revokeError, setRevokeError] = createSignal<string | null>(null);
  let disposed = false;

  onCleanup(() => {
    disposed = true;
  });

  const toggleCreating = (): void => {
    if (props.loggingOut) {
      return;
    }
    setRevokeError(null);
    setCreating((open) => !open);
  };

  const handleCreated = (): void => {
    setCreating(false);
    setRevokeError(null);
  };

  const handleRevoke = async (inviteId: string): Promise<void> => {
    if (props.loggingOut || props.revokingIds.includes(inviteId)) {
      return;
    }
    setRevokeError(null);
    const outcome = await props.onRevokeInvite(inviteId);
    if (disposed) {
      return;
    }
    if (!outcome.ok && !outcome.aborted) {
      setRevokeError(outcome.errorDetail ?? "Unable to revoke studio invite right now.");
    }
  };

  return (
    <section
      data-testid="studio-invites-section"
      aria-labelledby="studio-invites-heading"
      class="mt-6 rounded-xl border border-amber-500/25 bg-slate-950/70 p-5"
    >
      <div class="flex flex-wrap items-start justify-between gap-4">
        <div>
          <h3 id="studio-invites-heading" class="text-base font-semibold text-white">
            Studio invites
          </h3>
          <p class="mt-1 text-xs leading-5 text-slate-300">
            Mint single-use magic links for new studio founders and track invite status.
          </p>
        </div>

        <button
          type="button"
          data-testid="create-studio-invite-toggle"
          aria-expanded={creating() ? "true" : "false"}
          disabled={props.loggingOut}
          onClick={toggleCreating}
          class="inline-flex items-center rounded-xl border border-amber-400/40 bg-amber-500/15 px-4 py-2 text-sm font-semibold text-amber-100 transition hover:bg-amber-500/25 disabled:cursor-not-allowed disabled:opacity-60"
        >
          {creating() ? "Close invite form" : "Create invite"}
        </button>
      </div>

      <Show when={props.mintedInvite}>
        {(minted) => (
          <MintedStudioInvitePanel
            inviteToken={minted().inviteToken}
            origin={props.origin}
            disabled={props.loggingOut}
            onDismiss={props.onDismissMintedInvite}
          />
        )}
      </Show>

      <Show when={creating()}>
        <CreateStudioInviteForm
          disabled={props.loggingOut}
          onCancel={() => setCreating(false)}
          onCreated={handleCreated}
          onCreateInvite={props.onCreateInvite}
        />
      </Show>

      <Show when={revokeError()}>
        {(errorMessage) => (
          <div
            role="alert"
            data-testid="revoke-studio-invite-error"
            class="mt-4 rounded-xl border border-rose-400/40 bg-rose-500/15 px-4 py-3 text-sm text-rose-200"
          >
            {errorMessage()}
          </div>
        )}
      </Show>

      <Show when={props.invitesLoading}>
        <p data-testid="studio-invites-loading" class="mt-4 text-xs text-slate-400">
          Loading studio invites...
        </p>
      </Show>

      <Show when={props.invitesError}>
        {(errorMessage) => (
          <div class="mt-4 flex flex-wrap items-center justify-between gap-3 rounded-xl border border-amber-400/35 bg-amber-500/10 px-3.5 py-2.5 text-xs text-amber-200">
            <p role="alert" data-testid="studio-invites-error">
              {errorMessage()}
            </p>
            <button
              type="button"
              data-testid="retry-studio-invites-button"
              disabled={props.invitesLoading || props.loggingOut}
              onClick={() => props.onRetryInvites()}
              class="rounded-lg border border-amber-300/40 bg-amber-400/15 px-2.5 py-1 text-xs font-semibold text-amber-100 transition hover:bg-amber-400/25 disabled:cursor-not-allowed disabled:opacity-60"
            >
              Retry
            </button>
          </div>
        )}
      </Show>

      <Show when={props.invites.length > 0}>
        <ul data-testid="studio-invites-list" class="mt-4 space-y-3">
          <For each={props.invites}>
            {(invite) => {
              const inviteId = extractStudioInviteId(invite.name) ?? invite.name;
              const isRevoking = (): boolean => props.revokingIds.includes(inviteId);
              return (
                <li
                  data-testid="studio-invite-list-item"
                  data-invite-id={inviteId}
                  data-invite-state={invite.state}
                  class="rounded-xl border border-slate-800/90 bg-slate-900/70 p-4"
                >
                  <div class="flex flex-wrap items-start justify-between gap-3">
                    <div class="min-w-0 flex-1 space-y-1">
                      <div class="flex flex-wrap items-center gap-2">
                        <span
                          data-testid="studio-invite-state-badge"
                          class={`inline-flex items-center rounded-md border px-2 py-0.5 text-xs font-semibold uppercase tracking-wide ${INVITE_STATE_BADGE_CLASSES[invite.state]}`}
                        >
                          {invite.state}
                        </span>
                        <Show when={invite.label}>
                          {(labelText) => (
                            <p
                              data-testid="studio-invite-label"
                              class="truncate text-sm font-semibold text-white"
                            >
                              {labelText()}
                            </p>
                          )}
                        </Show>
                      </div>

                      <Show when={invite.restrictedEmail}>
                        {(email) => (
                          <p class="text-xs text-slate-300">
                            Restricted to:{" "}
                            <span
                              data-testid="studio-invite-restricted-email"
                              class="font-medium text-slate-100"
                            >
                              {email()}
                            </span>
                          </p>
                        )}
                      </Show>

                      <Show when={invite.redeemedStudioAlias}>
                        {(alias) => (
                          <p class="text-xs text-slate-300">
                            Redeemed studio:{" "}
                            <span
                              data-testid="studio-invite-redeemed-studio-alias"
                              class="rounded-md border border-slate-700 bg-slate-950 px-1.5 py-0.5 font-mono text-xs text-sky-200"
                            >
                              {alias()}
                            </span>
                          </p>
                        )}
                      </Show>

                      <p class="text-xs text-slate-400">
                        Created {invite.createTime} · Expires {invite.expireTime}
                      </p>
                    </div>

                    <Show when={invite.state === "ACTIVE"}>
                      <button
                        type="button"
                        data-testid="revoke-studio-invite-button"
                        disabled={props.loggingOut || isRevoking()}
                        onClick={() => void handleRevoke(inviteId)}
                        class="rounded-lg border border-rose-400/40 bg-rose-500/15 px-3 py-1.5 text-xs font-semibold text-rose-100 transition hover:bg-rose-500/25 disabled:cursor-not-allowed disabled:opacity-60"
                      >
                        {isRevoking() ? "Revoking..." : "Revoke"}
                      </button>
                    </Show>
                  </div>
                </li>
              );
            }}
          </For>
        </ul>
      </Show>

      <Show
        when={!props.invitesLoading && props.invitesError === null && props.invites.length === 0}
      >
        <p data-testid="studio-invites-empty" class="mt-4 text-sm text-slate-400">
          No studio invites have been created yet.
        </p>
      </Show>

      <Show when={props.nextPageToken.length > 0}>
        <div class="mt-4 flex justify-center">
          <button
            type="button"
            data-testid="studio-invites-next-page-button"
            disabled={props.invitesLoading || props.loadingMore || props.loggingOut}
            onClick={() => props.onLoadMoreInvites()}
            class="rounded-xl border border-slate-700 bg-slate-900 px-4 py-2 text-xs font-semibold text-slate-200 transition hover:border-amber-400/50 hover:text-white disabled:cursor-not-allowed disabled:opacity-60"
          >
            {props.loadingMore ? "Loading more..." : "Load more invites"}
          </button>
        </div>
      </Show>
    </section>
  );
}
