import { createSignal, onCleanup, Show } from "solid-js";
import type { RejectStudioRequestPayload } from "../api/studioRequestClient.ts";
import type { ModerateStudioRequestActionOutcome } from "../state/adminStudioRequestActions.ts";
import {
  buildRejectStudioRequestPayload,
  STUDIO_PRIVATE_REJECTION_REASON_MAX_LENGTH,
  STUDIO_SHARED_REJECTION_REASON_MAX_LENGTH,
  validatePrivateRejectionReason,
  validateSharedRejectionReason,
} from "./studioRequestValidation.ts";

export interface RejectStudioRequestFormProps {
  readonly requestId: string;
  readonly displayName: string;
  readonly disabled?: boolean;
  readonly onCancel: () => void;
  readonly onRejected: () => void;
  readonly onReject: (
    requestId: string,
    payload: RejectStudioRequestPayload,
  ) => Promise<ModerateStudioRequestActionOutcome>;
}

export function RejectStudioRequestForm(props: RejectStudioRequestFormProps) {
  const [sharedReason, setSharedReason] = createSignal("");
  const [privateReason, setPrivateReason] = createSignal("");
  const [sharedReasonError, setSharedReasonError] = createSignal<string | null>(null);
  const [privateReasonError, setPrivateReasonError] = createSignal<string | null>(null);
  const [submitError, setSubmitError] = createSignal<string | null>(null);
  const [submitting, setSubmitting] = createSignal(false);
  let submitInFlight = false;
  let disposed = false;
  let sharedInputRef: HTMLTextAreaElement | undefined;
  let privateInputRef: HTMLTextAreaElement | undefined;

  onCleanup(() => {
    disposed = true;
  });

  const isDisabled = (): boolean => Boolean(props.disabled) || submitting();
  const sharedFieldId = () => `reject-shared-reason-${props.requestId}`;
  const privateFieldId = () => `reject-private-reason-${props.requestId}`;

  const handleSharedReasonInput = (value: string): void => {
    setSharedReason(value);
    if (sharedReasonError() !== null) {
      setSharedReasonError(validateSharedRejectionReason(value));
    }
  };

  const handlePrivateReasonInput = (value: string): void => {
    setPrivateReason(value);
    if (privateReasonError() !== null) {
      setPrivateReasonError(validatePrivateRejectionReason(value));
    }
  };

  const handleSubmit = async (event: SubmitEvent): Promise<void> => {
    event.preventDefault();
    if (submitInFlight || props.disabled) {
      return;
    }

    const nextSharedError = validateSharedRejectionReason(sharedReason());
    const nextPrivateError = validatePrivateRejectionReason(privateReason());
    setSharedReasonError(nextSharedError);
    setPrivateReasonError(nextPrivateError);

    const firstInvalidInput: HTMLTextAreaElement | undefined =
      nextSharedError !== null
        ? sharedInputRef
        : nextPrivateError !== null
          ? privateInputRef
          : undefined;

    if (firstInvalidInput !== undefined) {
      firstInvalidInput.focus();
      return;
    }

    submitInFlight = true;
    setSubmitError(null);
    setSubmitting(true);

    const payload = buildRejectStudioRequestPayload(sharedReason(), privateReason());
    const outcome = await props.onReject(props.requestId, payload);
    submitInFlight = false;
    if (disposed) {
      return;
    }
    setSubmitting(false);

    if (outcome.ok) {
      setSharedReason("");
      setPrivateReason("");
      setSharedReasonError(null);
      setPrivateReasonError(null);
      setSubmitError(null);
      props.onRejected();
    } else if (!outcome.aborted) {
      setSubmitError(outcome.errorDetail ?? "Unable to reject studio request right now.");
    }
  };

  return (
    <form
      novalidate
      onSubmit={(event) => void handleSubmit(event)}
      data-testid="reject-studio-request-form"
      class="mt-4 space-y-4 rounded-xl border border-rose-500/30 bg-slate-950/90 p-4"
    >
      <div class="border-b border-slate-800 pb-2.5">
        <h5 class="text-sm font-semibold text-white">
          Reject request for &ldquo;{props.displayName}&rdquo;
        </h5>
        <p class="mt-0.5 text-xs text-slate-400">
          Rejecting immediately releases the reserved alias. Both fields below are optional.
        </p>
      </div>

      <Show when={submitError()}>
        {(errorMessage) => (
          <div
            role="alert"
            data-testid="reject-studio-request-error"
            class="rounded-xl border border-rose-400/40 bg-rose-500/15 px-3.5 py-2.5 text-xs text-rose-200"
          >
            {errorMessage()}
          </div>
        )}
      </Show>

      <div>
        <label for={sharedFieldId()} class="block text-xs font-semibold text-slate-100">
          Reason shared with requester (optional)
        </label>
        <textarea
          ref={(element) => {
            sharedInputRef = element;
          }}
          id={sharedFieldId()}
          name="sharedReason"
          rows={2}
          maxlength={STUDIO_SHARED_REJECTION_REASON_MAX_LENGTH}
          aria-invalid={sharedReasonError() ? "true" : "false"}
          aria-describedby={
            sharedReasonError()
              ? `${sharedFieldId()}-hint ${sharedFieldId()}-error`
              : `${sharedFieldId()}-hint`
          }
          disabled={isDisabled()}
          value={sharedReason()}
          placeholder="Constructive feedback visible to the requesting user."
          onInput={(event) => handleSharedReasonInput(event.currentTarget.value)}
          data-testid="reject-shared-reason-input"
          class="mt-1.5 block w-full rounded-xl border border-slate-700 bg-slate-950 px-3.5 py-2 text-xs text-white placeholder-slate-500 transition focus:border-rose-400 focus:outline-none disabled:cursor-not-allowed disabled:opacity-60"
        />
        <p id={`${sharedFieldId()}-hint`} class="mt-1 text-xs text-slate-400">
          Shown to the requester on their studio request card. {sharedReason().length} /{" "}
          {STUDIO_SHARED_REJECTION_REASON_MAX_LENGTH} characters
        </p>
        <Show when={sharedReasonError()}>
          {(errorMessage) => (
            <p
              id={`${sharedFieldId()}-error`}
              role="alert"
              data-testid="reject-shared-reason-error"
              class="mt-1 text-xs font-medium text-rose-300"
            >
              {errorMessage()}
            </p>
          )}
        </Show>
      </div>

      <div>
        <label for={privateFieldId()} class="block text-xs font-semibold text-amber-100">
          Private admin note (optional — visible only to instance admins)
        </label>
        <textarea
          ref={(element) => {
            privateInputRef = element;
          }}
          id={privateFieldId()}
          name="privateReason"
          rows={2}
          maxlength={STUDIO_PRIVATE_REJECTION_REASON_MAX_LENGTH}
          aria-invalid={privateReasonError() ? "true" : "false"}
          aria-describedby={
            privateReasonError()
              ? `${privateFieldId()}-hint ${privateFieldId()}-error`
              : `${privateFieldId()}-hint`
          }
          disabled={isDisabled()}
          value={privateReason()}
          placeholder="Internal moderation audit note (never sent to the requester)."
          onInput={(event) => handlePrivateReasonInput(event.currentTarget.value)}
          data-testid="reject-private-reason-input"
          class="mt-1.5 block w-full rounded-xl border border-amber-500/35 bg-slate-950 px-3.5 py-2 text-xs text-white placeholder-slate-500 transition focus:border-amber-400 focus:outline-none disabled:cursor-not-allowed disabled:opacity-60"
        />
        <p id={`${privateFieldId()}-hint`} class="mt-1 text-xs text-amber-200/80">
          Never visible to the requesting user. {privateReason().length} /{" "}
          {STUDIO_PRIVATE_REJECTION_REASON_MAX_LENGTH} characters
        </p>
        <Show when={privateReasonError()}>
          {(errorMessage) => (
            <p
              id={`${privateFieldId()}-error`}
              role="alert"
              data-testid="reject-private-reason-error"
              class="mt-1 text-xs font-medium text-rose-300"
            >
              {errorMessage()}
            </p>
          )}
        </Show>
      </div>

      <div class="flex flex-wrap items-center justify-end gap-2.5 border-t border-slate-800 pt-3">
        <button
          type="button"
          data-testid="cancel-reject-studio-request-button"
          disabled={submitting()}
          onClick={() => props.onCancel()}
          class="rounded-lg border border-slate-700 bg-slate-900 px-3 py-1.5 text-xs font-medium text-slate-200 transition hover:border-slate-500 hover:text-white disabled:cursor-not-allowed disabled:opacity-60"
        >
          Cancel
        </button>
        <button
          type="submit"
          data-testid="confirm-reject-studio-request-button"
          disabled={isDisabled()}
          class="rounded-lg border border-rose-400/50 bg-rose-500/20 px-3.5 py-1.5 text-xs font-semibold text-rose-100 transition hover:bg-rose-500/35 disabled:cursor-not-allowed disabled:opacity-60"
        >
          {submitting() ? "Rejecting..." : "Confirm rejection"}
        </button>
      </div>
    </form>
  );
}
