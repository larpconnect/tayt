import { createEffect, createSignal, For, onCleanup, Show } from "solid-js";
import type { AuthenticatedUser, StudioRegistrationPolicy } from "../api/authClient.ts";
import {
  type CreateStudioRequestPayload,
  extractStudioRequestId,
  type RequesterStudioRequest,
} from "../api/studioRequestClient.ts";
import type {
  CancelStudioRequestActionOutcome,
  CreateStudioRequestActionOutcome,
} from "../state/myStudioRequestActions.ts";
import { RequestStudioForm } from "./RequestStudioForm.tsx";
import { STUDIO_REQUEST_STATE_BADGE_CLASSES } from "./studioRequestValidation.ts";

export interface StudioRequestSectionProps {
  readonly user: AuthenticatedUser;
  readonly studioRegistration: StudioRegistrationPolicy;
  readonly usableInviteToken?: string | null;
  readonly requests: readonly RequesterStudioRequest[];
  readonly nextPageToken: string;
  readonly requestsLoading: boolean;
  readonly loadingMore: boolean;
  readonly requestsError: string | null;
  readonly cancellingIds: readonly string[];
  readonly loggingOut: boolean;
  readonly onRetryRequests: () => void;
  readonly onLoadMoreRequests: () => void;
  readonly onCreateRequest: (
    payload: CreateStudioRequestPayload,
  ) => Promise<CreateStudioRequestActionOutcome>;
  readonly onCancelRequest: (requestId: string) => Promise<CancelStudioRequestActionOutcome>;
}

export function describeStudioRequestPolicyGuidance(
  user: AuthenticatedUser,
  policy: StudioRegistrationPolicy,
  hasUsableInvite = false,
): string {
  if (!user.onboardingCompleted) {
    return "Complete account setup before requesting a studio.";
  }
  if (user.instanceAdmin) {
    return "Instance Admins can create studios directly without submitting an approval request.";
  }
  if (hasUsableInvite) {
    return "Your active invitation link unlocks instant studio creation above without approval review.";
  }
  if (policy.mode !== "ADMIN_APPROVAL") {
    return "Studio approval requests are not currently open, but you can track or cancel your existing requests below.";
  }
  if (policy.canRequestStudio) {
    return `Submit a studio request for Instance Admin review. Your requested alias is reserved immediately while pending (${policy.ownedStudioCount} of ${policy.maxOwnedStudiosPerUser} studios owned).`;
  }
  if (policy.ownedStudioCount >= policy.maxOwnedStudiosPerUser) {
    return `You have reached your studio ownership limit (${policy.ownedStudioCount} of ${policy.maxOwnedStudiosPerUser} studios).`;
  }
  if (policy.openRequestCount >= policy.maxOpenRequestsPerUser) {
    const noun = policy.maxOpenRequestsPerUser === 1 ? "request" : "requests";
    return `You already have an open studio request awaiting Instance Admin review (${policy.openRequestCount} of ${policy.maxOpenRequestsPerUser} open ${noun}). Cancel your pending request if you need to change its details.`;
  }
  return `Your owned studios (${policy.ownedStudioCount}) and pending requests (${policy.openRequestCount}) have reached your limit of ${policy.maxOwnedStudiosPerUser} studios.`;
}

export function StudioRequestSection(props: StudioRequestSectionProps) {
  const [requesting, setRequesting] = createSignal(false);
  const [statusNotice, setStatusNotice] = createSignal<string | null>(null);
  const [refreshWarning, setRefreshWarning] = createSignal<string | null>(null);
  const [cancelError, setCancelError] = createSignal<string | null>(null);
  let disposed = false;

  onCleanup(() => {
    disposed = true;
  });

  const hasUsableInvite = (): boolean => (props.usableInviteToken?.trim().length ?? 0) > 0;
  const canRequestStudio = (): boolean =>
    props.user.onboardingCompleted &&
    !props.user.instanceAdmin &&
    props.studioRegistration.mode === "ADMIN_APPROVAL" &&
    props.studioRegistration.canRequestStudio &&
    !hasUsableInvite();

  createEffect(
    () => canRequestStudio(),
    (allowed) => {
      if (!allowed) {
        setRequesting(false);
      }
    },
  );

  const toggleRequesting = (): void => {
    if (props.loggingOut || !canRequestStudio()) {
      return;
    }
    setStatusNotice(null);
    setRefreshWarning(null);
    setCancelError(null);
    setRequesting((open) => !open);
  };

  const handleSubmitted = (created: RequesterStudioRequest, warning: string | null): void => {
    setRequesting(false);
    setCancelError(null);
    setStatusNotice(
      `Submitted studio request "${created.displayName}" (${created.alias}) for Instance Admin review.`,
    );
    setRefreshWarning(warning);
  };

  const handleSubmitCreateRequest = async (
    payload: CreateStudioRequestPayload,
  ): Promise<CreateStudioRequestActionOutcome> => {
    const outcome = await props.onCreateRequest(payload);
    if (!disposed && outcome.ok) {
      handleSubmitted(outcome.studioRequest, outcome.refreshWarning);
    }
    return outcome;
  };

  const handleCancel = async (requestId: string): Promise<void> => {
    if (props.loggingOut || props.cancellingIds.includes(requestId)) {
      return;
    }
    setCancelError(null);
    setStatusNotice(null);
    setRefreshWarning(null);
    const outcome = await props.onCancelRequest(requestId);
    if (disposed) {
      return;
    }
    if (!outcome.ok && !outcome.aborted) {
      setCancelError(outcome.errorDetail ?? "Unable to cancel your studio request right now.");
    }
  };

  return (
    <section
      data-testid="studio-request-section"
      aria-labelledby="studio-requests-heading"
      class="mt-6 rounded-xl border border-emerald-500/25 bg-slate-950/70 p-5"
    >
      <div class="flex flex-wrap items-start justify-between gap-4">
        <div>
          <h3 id="studio-requests-heading" class="text-base font-semibold text-white">
            Your studio requests
          </h3>
          <p
            data-testid="studio-request-policy-guidance"
            class="mt-1 text-xs leading-5 text-slate-300"
          >
            {describeStudioRequestPolicyGuidance(
              props.user,
              props.studioRegistration,
              hasUsableInvite(),
            )}
          </p>
        </div>

        <Show when={canRequestStudio()}>
          <button
            type="button"
            data-testid="request-studio-toggle"
            aria-expanded={requesting() ? "true" : "false"}
            disabled={props.loggingOut}
            onClick={toggleRequesting}
            class="inline-flex items-center rounded-xl border border-emerald-400/40 bg-emerald-500/15 px-4 py-2 text-sm font-semibold text-emerald-100 transition hover:bg-emerald-500/25 disabled:cursor-not-allowed disabled:opacity-60"
          >
            {requesting() ? "Close request form" : "Request a studio"}
          </button>
        </Show>
      </div>

      <Show when={statusNotice()}>
        {(message) => (
          <div
            role="status"
            data-testid="create-studio-request-success"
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
            data-testid="studio-request-refresh-warning"
            class="mt-3 rounded-xl border border-amber-400/35 bg-amber-500/10 px-4 py-3 text-xs text-amber-200"
          >
            {warningMessage()}
          </div>
        )}
      </Show>

      <Show when={cancelError()}>
        {(errorMessage) => (
          <div
            role="alert"
            data-testid="cancel-studio-request-error"
            class="mt-4 rounded-xl border border-rose-400/40 bg-rose-500/15 px-4 py-3 text-sm text-rose-200"
          >
            {errorMessage()}
          </div>
        )}
      </Show>

      <Show when={requesting() && canRequestStudio()}>
        <RequestStudioForm
          disabled={props.loggingOut}
          onCancel={() => setRequesting(false)}
          onSubmitted={() => {}}
          onSubmitRequest={handleSubmitCreateRequest}
        />
      </Show>

      <Show when={props.requestsLoading}>
        <p data-testid="my-studio-requests-loading" class="mt-4 text-xs text-slate-400">
          Loading your studio requests...
        </p>
      </Show>

      <Show when={props.requestsError}>
        {(errorMessage) => (
          <div class="mt-4 flex flex-wrap items-center justify-between gap-3 rounded-xl border border-amber-400/35 bg-amber-500/10 px-3.5 py-2.5 text-xs text-amber-200">
            <p role="alert" data-testid="my-studio-requests-error">
              {errorMessage()}
            </p>
            <button
              type="button"
              data-testid="retry-my-studio-requests-button"
              disabled={props.requestsLoading || props.loggingOut}
              onClick={() => props.onRetryRequests()}
              class="rounded-lg border border-amber-300/40 bg-amber-400/15 px-2.5 py-1 text-xs font-semibold text-amber-100 transition hover:bg-amber-400/25 disabled:cursor-not-allowed disabled:opacity-60"
            >
              Retry
            </button>
          </div>
        )}
      </Show>

      <Show when={props.requests.length > 0}>
        <ul data-testid="my-studio-requests-list" class="mt-4 space-y-3">
          <For each={props.requests}>
            {(item) => {
              const requestId = extractStudioRequestId(item.name) ?? item.name;
              const isCancelling = (): boolean => props.cancellingIds.includes(requestId);
              return (
                <li
                  data-testid="my-studio-request-item"
                  data-request-id={requestId}
                  data-request-state={item.state}
                  class="rounded-xl border border-slate-800/90 bg-slate-900/70 p-4"
                >
                  <div class="flex flex-wrap items-start justify-between gap-3">
                    <div class="min-w-0 flex-1 space-y-2">
                      <div class="flex flex-wrap items-center gap-2">
                        <span
                          data-testid="my-studio-request-state-badge"
                          class={`inline-flex items-center rounded-md border px-2 py-0.5 text-xs font-semibold uppercase tracking-wide ${STUDIO_REQUEST_STATE_BADGE_CLASSES[item.state]}`}
                        >
                          {item.state}
                        </span>
                        <p
                          data-testid="my-studio-request-display-name"
                          class="text-sm font-semibold text-white"
                        >
                          {item.displayName}
                        </p>
                        <span
                          data-testid="my-studio-request-alias"
                          class="rounded-md border border-slate-700 bg-slate-950 px-2 py-0.5 font-mono text-xs text-emerald-300"
                        >
                          {item.alias}
                        </span>
                      </div>

                      <Show when={item.description}>
                        {(descriptionText) => (
                          <p
                            data-testid="my-studio-request-description"
                            class="whitespace-pre-line text-xs leading-5 text-slate-300"
                          >
                            {descriptionText()}
                          </p>
                        )}
                      </Show>

                      <Show when={item.requestNote}>
                        {(noteText) => (
                          <div class="rounded-lg border border-slate-800 bg-slate-950/70 px-3 py-2">
                            <p class="text-xs font-medium text-slate-400">Your note to admins</p>
                            <p
                              data-testid="my-studio-request-note"
                              class="mt-1 whitespace-pre-line text-xs leading-5 text-slate-200"
                            >
                              {noteText()}
                            </p>
                          </div>
                        )}
                      </Show>

                      <Show when={item.state === "APPROVED" ? item.approvedStudioAlias : undefined}>
                        {(approvedAlias) => (
                          <p class="text-xs text-emerald-200">
                            Approved studio:{" "}
                            <span
                              data-testid="my-studio-request-approved-alias"
                              class="rounded-md border border-emerald-500/35 bg-slate-950 px-1.5 py-0.5 font-mono text-xs text-emerald-200"
                            >
                              {approvedAlias()}
                            </span>
                          </p>
                        )}
                      </Show>

                      <Show
                        when={item.state === "REJECTED" ? item.sharedRejectionReason : undefined}
                      >
                        {(sharedReason) => (
                          <div class="rounded-lg border border-rose-400/35 bg-rose-500/10 px-3 py-2">
                            <p class="text-xs font-semibold text-rose-200">Reviewer feedback</p>
                            <p
                              data-testid="my-studio-request-shared-reason"
                              class="mt-1 whitespace-pre-line text-xs leading-5 text-rose-100"
                            >
                              {sharedReason()}
                            </p>
                          </div>
                        )}
                      </Show>

                      <p class="text-xs text-slate-400">Submitted {item.createTime}</p>
                    </div>

                    <Show when={item.state === "PENDING"}>
                      <button
                        type="button"
                        data-testid="cancel-studio-request-button"
                        disabled={props.loggingOut || isCancelling()}
                        onClick={() => void handleCancel(requestId)}
                        class="rounded-lg border border-rose-400/40 bg-rose-500/15 px-3 py-1.5 text-xs font-semibold text-rose-100 transition hover:bg-rose-500/25 disabled:cursor-not-allowed disabled:opacity-60"
                      >
                        {isCancelling() ? "Cancelling..." : "Cancel request"}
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
        when={!props.requestsLoading && props.requestsError === null && props.requests.length === 0}
      >
        <p data-testid="my-studio-requests-empty" class="mt-4 text-sm text-slate-400">
          You have not submitted any studio requests yet.
        </p>
      </Show>

      <Show when={props.nextPageToken.length > 0}>
        <div class="mt-4 flex justify-center">
          <button
            type="button"
            data-testid="my-studio-requests-next-page-button"
            disabled={props.requestsLoading || props.loadingMore || props.loggingOut}
            onClick={() => props.onLoadMoreRequests()}
            class="rounded-xl border border-slate-700 bg-slate-900 px-4 py-2 text-xs font-semibold text-slate-200 transition hover:border-emerald-400/50 hover:text-white disabled:cursor-not-allowed disabled:opacity-60"
          >
            {props.loadingMore ? "Loading more..." : "Load more requests"}
          </button>
        </div>
      </Show>
    </section>
  );
}
