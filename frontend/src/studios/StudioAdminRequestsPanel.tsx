import { createSignal, For, onCleanup, Show } from "solid-js";
import {
  extractStudioRequestId,
  type RejectStudioRequestPayload,
  type StudioRequest,
} from "../api/studioRequestClient.ts";
import type {
  AdminStudioRequestFilter,
  ModerateStudioRequestActionOutcome,
} from "../state/adminStudioRequestActions.ts";
import { RejectStudioRequestForm } from "./RejectStudioRequestForm.tsx";
import { STUDIO_REQUEST_STATE_BADGE_CLASSES } from "./studioRequestValidation.ts";

export interface StudioAdminRequestsPanelProps {
  readonly filter: AdminStudioRequestFilter;
  readonly requests: readonly StudioRequest[];
  readonly nextPageToken: string;
  readonly requestsLoading: boolean;
  readonly loadingMore: boolean;
  readonly requestsError: string | null;
  readonly approvingIds: readonly string[];
  readonly rejectingIds: readonly string[];
  readonly loggingOut: boolean;
  readonly onSelectFilter: (filter: AdminStudioRequestFilter) => void;
  readonly onRetryRequests: () => void;
  readonly onLoadMoreRequests: () => void;
  readonly onApproveRequest: (requestId: string) => Promise<ModerateStudioRequestActionOutcome>;
  readonly onRejectRequest: (
    requestId: string,
    payload: RejectStudioRequestPayload,
  ) => Promise<ModerateStudioRequestActionOutcome>;
}

export function StudioAdminRequestsPanel(props: StudioAdminRequestsPanelProps) {
  const [activeRejectId, setActiveRejectId] = createSignal<string | null>(null);
  const [actionError, setActionError] = createSignal<string | null>(null);
  let disposed = false;

  onCleanup(() => {
    disposed = true;
  });

  const handleFilterClick = (nextFilter: AdminStudioRequestFilter): void => {
    if (props.loggingOut) {
      return;
    }
    setActiveRejectId(null);
    setActionError(null);
    props.onSelectFilter(nextFilter);
  };

  const handleApprove = async (requestId: string): Promise<void> => {
    if (
      props.loggingOut ||
      props.approvingIds.includes(requestId) ||
      props.rejectingIds.includes(requestId)
    ) {
      return;
    }
    setActionError(null);
    const outcome = await props.onApproveRequest(requestId);
    if (disposed) {
      return;
    }
    if (outcome.ok) {
      if (activeRejectId() === requestId) {
        setActiveRejectId(null);
      }
    } else if (!outcome.aborted) {
      setActionError(outcome.errorDetail ?? "Unable to approve studio request right now.");
    }
  };

  const toggleRejectForm = (requestId: string): void => {
    if (props.loggingOut) {
      return;
    }
    setActionError(null);
    setActiveRejectId((current) => (current === requestId ? null : requestId));
  };

  return (
    <section
      data-testid="studio-admin-requests-panel"
      aria-labelledby="studio-admin-requests-heading"
      class="mt-6 rounded-xl border border-amber-500/25 bg-slate-950/70 p-5"
    >
      <div class="flex flex-wrap items-start justify-between gap-4">
        <div>
          <h3 id="studio-admin-requests-heading" class="text-base font-semibold text-white">
            Studio requests
          </h3>
          <p class="mt-1 text-xs leading-5 text-slate-300">
            Review studio approval requests, materialize approved studios, or reject with separate
            shared and private notes.
          </p>
        </div>

        <fieldset
          aria-label="Filter studio requests"
          class="inline-flex rounded-xl border border-slate-800 bg-slate-900/90 p-1"
        >
          <button
            type="button"
            data-testid="admin-requests-filter-pending"
            aria-pressed={props.filter === "PENDING" ? "true" : "false"}
            disabled={props.loggingOut}
            onClick={() => handleFilterClick("PENDING")}
            class={`rounded-lg px-3 py-1.5 text-xs font-semibold transition disabled:cursor-not-allowed disabled:opacity-60 ${
              props.filter === "PENDING"
                ? "border border-amber-400/40 bg-amber-500/20 text-amber-100"
                : "text-slate-300 hover:text-white"
            }`}
          >
            Pending
          </button>
          <button
            type="button"
            data-testid="admin-requests-filter-all"
            aria-pressed={props.filter === "ALL" ? "true" : "false"}
            disabled={props.loggingOut}
            onClick={() => handleFilterClick("ALL")}
            class={`rounded-lg px-3 py-1.5 text-xs font-semibold transition disabled:cursor-not-allowed disabled:opacity-60 ${
              props.filter === "ALL"
                ? "border border-amber-400/40 bg-amber-500/20 text-amber-100"
                : "text-slate-300 hover:text-white"
            }`}
          >
            All requests
          </button>
        </fieldset>
      </div>

      <Show when={actionError()}>
        {(errorMessage) => (
          <div
            role="alert"
            data-testid="admin-studio-request-action-error"
            class="mt-4 rounded-xl border border-rose-400/40 bg-rose-500/15 px-4 py-3 text-sm text-rose-200"
          >
            {errorMessage()}
          </div>
        )}
      </Show>

      <Show when={props.requestsLoading}>
        <p data-testid="admin-studio-requests-loading" class="mt-4 text-xs text-slate-400">
          Loading studio requests...
        </p>
      </Show>

      <Show when={props.requestsError}>
        {(errorMessage) => (
          <div class="mt-4 flex flex-wrap items-center justify-between gap-3 rounded-xl border border-amber-400/35 bg-amber-500/10 px-3.5 py-2.5 text-xs text-amber-200">
            <p role="alert" data-testid="admin-studio-requests-error">
              {errorMessage()}
            </p>
            <button
              type="button"
              data-testid="retry-admin-studio-requests-button"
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
        <ul data-testid="admin-studio-requests-list" class="mt-4 space-y-3">
          <For each={props.requests}>
            {(item) => {
              const requestId = extractStudioRequestId(item.name) ?? item.name;
              const isApproving = (): boolean => props.approvingIds.includes(requestId);
              const isRejecting = (): boolean => props.rejectingIds.includes(requestId);
              const isBusy = (): boolean => props.loggingOut || isApproving() || isRejecting();
              const isRejectFormOpen = (): boolean =>
                item.state === "PENDING" && activeRejectId() === requestId;

              return (
                <li
                  data-testid="admin-studio-request-item"
                  data-request-id={requestId}
                  data-request-state={item.state}
                  class="rounded-xl border border-slate-800/90 bg-slate-900/70 p-4"
                >
                  <div class="flex flex-wrap items-start justify-between gap-3">
                    <div class="min-w-0 flex-1 space-y-2">
                      <div class="flex flex-wrap items-center gap-2">
                        <span
                          data-testid="admin-studio-request-state-badge"
                          class={`inline-flex items-center rounded-md border px-2 py-0.5 text-xs font-semibold uppercase tracking-wide ${STUDIO_REQUEST_STATE_BADGE_CLASSES[item.state]}`}
                        >
                          {item.state}
                        </span>
                        <p
                          data-testid="admin-studio-request-display-name"
                          class="text-sm font-semibold text-white"
                        >
                          {item.displayName}
                        </p>
                        <span
                          data-testid="admin-studio-request-alias"
                          class="rounded-md border border-slate-700 bg-slate-950 px-2 py-0.5 font-mono text-xs text-emerald-300"
                        >
                          {item.alias}
                        </span>
                      </div>

                      <Show when={item.requesterDisplayName || item.requesterEmail}>
                        <p class="text-xs text-slate-300">
                          Requested by{" "}
                          <Show when={item.requesterDisplayName}>
                            {(nameText) => (
                              <span
                                data-testid="admin-studio-request-requester-name"
                                class="font-semibold text-slate-100"
                              >
                                {nameText()}
                              </span>
                            )}
                          </Show>
                          <Show when={item.requesterEmail}>
                            {(emailText) => (
                              <>
                                {item.requesterDisplayName ? " (" : ""}
                                <span
                                  data-testid="admin-studio-request-requester-email"
                                  class="text-slate-300"
                                >
                                  {emailText()}
                                </span>
                                {item.requesterDisplayName ? ")" : ""}
                              </>
                            )}
                          </Show>
                        </p>
                      </Show>

                      <Show when={item.description}>
                        {(descriptionText) => (
                          <p
                            data-testid="admin-studio-request-description"
                            class="whitespace-pre-line text-xs leading-5 text-slate-300"
                          >
                            {descriptionText()}
                          </p>
                        )}
                      </Show>

                      <Show when={item.requestNote}>
                        {(noteText) => (
                          <div class="rounded-lg border border-slate-800 bg-slate-950/70 px-3 py-2">
                            <p class="text-xs font-medium text-slate-400">Note from requester</p>
                            <p
                              data-testid="admin-studio-request-note"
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
                              data-testid="admin-studio-request-approved-alias"
                              class="rounded-md border border-emerald-500/35 bg-slate-950 px-1.5 py-0.5 font-mono text-xs text-emerald-200"
                            >
                              {approvedAlias()}
                            </span>
                          </p>
                        )}
                      </Show>

                      <Show when={item.sharedRejectionReason}>
                        {(sharedReason) => (
                          <div class="rounded-lg border border-rose-400/35 bg-rose-500/10 px-3 py-2">
                            <p class="text-xs font-semibold text-rose-200">Shared with requester</p>
                            <p
                              data-testid="admin-studio-request-shared-reason"
                              class="mt-1 whitespace-pre-line text-xs leading-5 text-rose-100"
                            >
                              {sharedReason()}
                            </p>
                          </div>
                        )}
                      </Show>

                      <Show when={item.privateRejectionReason}>
                        {(privateReason) => (
                          <div class="rounded-lg border border-amber-400/40 bg-amber-500/10 px-3 py-2">
                            <span
                              data-testid="private-admin-note-badge"
                              class="inline-flex items-center rounded-md border border-amber-400/50 bg-amber-500/20 px-2 py-0.5 text-xs font-semibold text-amber-100"
                            >
                              Private admin note
                            </span>
                            <p
                              data-testid="admin-studio-request-private-reason"
                              class="mt-1.5 whitespace-pre-line text-xs leading-5 text-amber-100"
                            >
                              {privateReason()}
                            </p>
                          </div>
                        )}
                      </Show>

                      <div class="flex flex-wrap items-center gap-x-3 gap-y-1 text-xs text-slate-400">
                        <span>Submitted {item.createTime}</span>
                        <Show when={item.decidedByEmail}>
                          {(decidedEmail) => (
                            <span data-testid="admin-studio-request-decided-by">
                              Decided by {decidedEmail()}
                            </span>
                          )}
                        </Show>
                      </div>
                    </div>

                    <Show when={item.state === "PENDING"}>
                      <div class="flex flex-wrap items-center gap-2">
                        <button
                          type="button"
                          data-testid="approve-studio-request-button"
                          disabled={isBusy()}
                          onClick={() => void handleApprove(requestId)}
                          class="rounded-lg border border-emerald-400/40 bg-emerald-500/15 px-3 py-1.5 text-xs font-semibold text-emerald-100 transition hover:bg-emerald-500/25 disabled:cursor-not-allowed disabled:opacity-60"
                        >
                          {isApproving() ? "Approving..." : "Approve"}
                        </button>
                        <button
                          type="button"
                          data-testid="open-reject-studio-request-button"
                          aria-expanded={isRejectFormOpen() ? "true" : "false"}
                          disabled={isBusy()}
                          onClick={() => toggleRejectForm(requestId)}
                          class="rounded-lg border border-rose-400/40 bg-rose-500/15 px-3 py-1.5 text-xs font-semibold text-rose-100 transition hover:bg-rose-500/25 disabled:cursor-not-allowed disabled:opacity-60"
                        >
                          {isRejectFormOpen() ? "Close reject" : "Reject"}
                        </button>
                      </div>
                    </Show>
                  </div>

                  <Show when={isRejectFormOpen()}>
                    <RejectStudioRequestForm
                      requestId={requestId}
                      displayName={item.displayName}
                      disabled={isBusy()}
                      onCancel={() => setActiveRejectId(null)}
                      onRejected={() => setActiveRejectId(null)}
                      onReject={props.onRejectRequest}
                    />
                  </Show>
                </li>
              );
            }}
          </For>
        </ul>
      </Show>

      <Show
        when={!props.requestsLoading && props.requestsError === null && props.requests.length === 0}
      >
        <p data-testid="admin-studio-requests-empty" class="mt-4 text-sm text-slate-400">
          {props.filter === "PENDING"
            ? "No pending studio requests awaiting review."
            : "No studio requests have been submitted yet."}
        </p>
      </Show>

      <Show when={props.nextPageToken.length > 0}>
        <div class="mt-4 flex justify-center">
          <button
            type="button"
            data-testid="admin-studio-requests-load-more-button"
            disabled={props.requestsLoading || props.loadingMore || props.loggingOut}
            onClick={() => props.onLoadMoreRequests()}
            class="rounded-xl border border-slate-700 bg-slate-900 px-4 py-2 text-xs font-semibold text-slate-200 transition hover:border-amber-400/50 hover:text-white disabled:cursor-not-allowed disabled:opacity-60"
          >
            {props.loadingMore ? "Loading more..." : "Load more"}
          </button>
        </div>
      </Show>
    </section>
  );
}
