import { createEffect, createSignal, For, Show } from "solid-js";
import type { AuthenticatedUser, StudioRegistrationPolicy } from "../api/authClient.ts";
import type { CreateStudioRequest, Studio } from "../api/studioClient.ts";
import type { CreateStudioActionOutcome } from "../state/studioSessionActions.ts";
import { CreateStudioForm } from "./CreateStudioForm.tsx";

export interface StudiosSectionProps {
  readonly user: AuthenticatedUser;
  readonly studioRegistration: StudioRegistrationPolicy;
  readonly usableInviteToken?: string | null;
  readonly studios: readonly Studio[];
  readonly studiosLoading: boolean;
  readonly studiosError: string | null;
  readonly loggingOut: boolean;
  readonly onRetryStudios: () => void;
  readonly onCreateStudio: (payload: CreateStudioRequest) => Promise<CreateStudioActionOutcome>;
}

export function describeStudioRegistrationStatus(
  user: AuthenticatedUser,
  policy: StudioRegistrationPolicy,
  hasUsableInvite = false,
): string {
  if (!user.onboardingCompleted) {
    return "Complete account setup before creating a studio.";
  }
  if (!policy.canCreateStudio) {
    if (hasUsableInvite) {
      return "Your invitation link unlocks one-time studio creation for this account.";
    }
    if (policy.mode === "ADMIN_ONLY") {
      return "Creating studios is currently restricted to Instance Admins.";
    }
    if (policy.mode === "INVITE_ONLY") {
      return "Creating studios currently requires an invitation link from an Instance Admin.";
    }
    if (policy.mode === "ADMIN_APPROVAL") {
      if (policy.ownedStudioCount >= policy.maxOwnedStudiosPerUser) {
        return `You have reached your studio limit (${policy.ownedStudioCount} of ${policy.maxOwnedStudiosPerUser} studios).`;
      }
      if (policy.canRequestStudio) {
        return "Creating studios requires Instance Admin approval. Submit a studio request below.";
      }
      if (policy.openRequestCount >= policy.maxOpenRequestsPerUser) {
        return "Creating studios requires Instance Admin approval. Your pending studio request is awaiting review.";
      }
      return `Creating studios requires Instance Admin approval (${policy.ownedStudioCount} owned, ${policy.openRequestCount} pending of ${policy.maxOwnedStudiosPerUser} studios).`;
    }
    return `You have reached your studio limit (${policy.ownedStudioCount} of ${policy.maxOwnedStudiosPerUser} studios).`;
  }
  if (user.instanceAdmin) {
    return `Instance Admin access: you can create studios without ownership limits (${policy.ownedStudioCount} owned).`;
  }
  return `Self-serve studio creation is open: ${policy.ownedStudioCount} of ${policy.maxOwnedStudiosPerUser} studios used.`;
}

export function StudiosSection(props: StudiosSectionProps) {
  const [creating, setCreating] = createSignal(false);
  const [createdNotice, setCreatedNotice] = createSignal<string | null>(null);
  const [refreshWarning, setRefreshWarning] = createSignal<string | null>(null);

  const hasUsableInvite = (): boolean => (props.usableInviteToken?.trim().length ?? 0) > 0;
  const canCreateStudio = (): boolean =>
    props.user.onboardingCompleted &&
    (props.studioRegistration.canCreateStudio || hasUsableInvite());

  createEffect(
    () => canCreateStudio(),
    (allowed) => {
      if (!allowed) {
        setCreating(false);
      }
    },
  );

  const toggleCreating = (): void => {
    if (props.loggingOut || !canCreateStudio()) {
      return;
    }
    setCreatedNotice(null);
    setRefreshWarning(null);
    setCreating((open) => !open);
  };

  const handleStudioCreated = (
    studio: Studio,
    delegatedOwnerEmail: string | null,
    warning: string | null,
  ): void => {
    setCreating(false);
    const notice =
      delegatedOwnerEmail !== null
        ? `Created studio "${studio.displayName}" (${studio.alias}) for ${delegatedOwnerEmail}.`
        : `Created studio "${studio.displayName}" (${studio.alias}).`;
    setCreatedNotice(notice);
    setRefreshWarning(warning);
  };

  const handleSubmitCreateStudio = async (
    payload: CreateStudioRequest,
  ): Promise<CreateStudioActionOutcome> => {
    const outcome = await props.onCreateStudio(payload);
    if (outcome.ok) {
      handleStudioCreated(
        outcome.studio,
        payload.ownerEmail ?? null,
        outcome.refreshWarning ?? null,
      );
    }
    return outcome;
  };

  return (
    <section
      data-testid="studios-section"
      aria-labelledby="studios-heading"
      class="mt-6 rounded-xl border border-emerald-500/25 bg-slate-950/70 p-5"
    >
      <div class="flex flex-wrap items-start justify-between gap-4">
        <div>
          <h3 id="studios-heading" class="text-base font-semibold text-white">
            Your Studios
          </h3>
          <p data-testid="studio-registration-status" class="mt-1 text-xs leading-5 text-slate-300">
            {describeStudioRegistrationStatus(
              props.user,
              props.studioRegistration,
              hasUsableInvite(),
            )}
          </p>
        </div>

        <Show when={canCreateStudio()}>
          <button
            type="button"
            data-testid="create-studio-toggle"
            aria-expanded={creating() ? "true" : "false"}
            disabled={props.loggingOut}
            onClick={toggleCreating}
            class="inline-flex items-center rounded-xl border border-emerald-400/40 bg-emerald-500/15 px-4 py-2 text-sm font-semibold text-emerald-100 transition hover:bg-emerald-500/25 disabled:cursor-not-allowed disabled:opacity-60"
          >
            {creating() ? "Close form" : "Create studio"}
          </button>
        </Show>
      </div>

      <Show when={createdNotice()}>
        {(message) => (
          <div
            role="status"
            data-testid="create-studio-success"
            class="mt-4 rounded-xl border border-emerald-400/40 bg-emerald-500/15 px-4 py-3 text-sm text-emerald-100"
          >
            {message()}
          </div>
        )}
      </Show>

      <Show when={refreshWarning()}>
        {(warningMessage) => (
          <div
            role="status"
            data-testid="studio-refresh-warning"
            class="mt-3 rounded-xl border border-amber-400/35 bg-amber-500/10 px-4 py-3 text-xs text-amber-200"
          >
            {warningMessage()}
          </div>
        )}
      </Show>

      <Show when={creating() && canCreateStudio()}>
        <CreateStudioForm
          isInstanceAdmin={props.user.instanceAdmin}
          inviteToken={props.usableInviteToken ?? null}
          disabled={props.loggingOut}
          onCancel={() => setCreating(false)}
          onCreated={() => {}}
          onCreateStudio={handleSubmitCreateStudio}
        />
      </Show>

      <Show when={props.studiosLoading}>
        <p data-testid="studios-loading" class="mt-4 text-xs text-slate-400">
          Loading your studios...
        </p>
      </Show>

      <Show when={props.studiosError}>
        {(errorMessage) => (
          <div class="mt-4 flex flex-wrap items-center justify-between gap-3 rounded-xl border border-amber-400/35 bg-amber-500/10 px-3.5 py-2.5 text-xs text-amber-200">
            <p role="alert" data-testid="studios-error">
              {errorMessage()}
            </p>
            <button
              type="button"
              data-testid="retry-studios-button"
              disabled={props.studiosLoading || props.loggingOut}
              onClick={() => props.onRetryStudios()}
              class="rounded-lg border border-amber-300/40 bg-amber-400/15 px-2.5 py-1 text-xs font-semibold text-amber-100 transition hover:bg-amber-400/25 disabled:cursor-not-allowed disabled:opacity-60"
            >
              Retry
            </button>
          </div>
        )}
      </Show>

      <Show when={props.studios.length > 0}>
        <ul data-testid="studios-list" class="mt-4 space-y-3">
          <For each={props.studios}>
            {(studio) => (
              <li
                data-testid="studio-list-item"
                class="rounded-xl border border-slate-800/90 bg-slate-900/70 p-4"
              >
                <div class="flex flex-wrap items-baseline justify-between gap-2">
                  <p data-testid="studio-display-name" class="text-sm font-semibold text-white">
                    {studio.displayName}
                  </p>
                  <span
                    data-testid="studio-alias"
                    class="rounded-md border border-slate-700 bg-slate-950 px-2 py-0.5 font-mono text-xs text-emerald-300"
                  >
                    {studio.alias}
                  </span>
                </div>
                <Show when={studio.description}>
                  {(descriptionText) => (
                    <p
                      data-testid="studio-description"
                      class="mt-2 whitespace-pre-line text-xs leading-5 text-slate-300"
                    >
                      {descriptionText()}
                    </p>
                  )}
                </Show>
              </li>
            )}
          </For>
        </ul>
      </Show>

      <Show
        when={!props.studiosLoading && props.studiosError === null && props.studios.length === 0}
      >
        <p data-testid="studios-empty" class="mt-4 text-sm text-slate-400">
          You do not own any studios yet.
        </p>
      </Show>
    </section>
  );
}
