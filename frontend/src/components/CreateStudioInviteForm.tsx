import { createSignal, onCleanup, Show } from "solid-js";
import type {
  CreateStudioInviteRequest,
  CreateStudioInviteResponse,
} from "../api/studioInviteClient.ts";
import type { CreateStudioInviteActionOutcome } from "../state/studioInviteSessionActions.ts";
import {
  buildCreateStudioInviteRequest,
  STUDIO_INVITE_EMAIL_MAX_LENGTH,
  STUDIO_INVITE_LABEL_MAX_LENGTH,
  validateStudioInviteLabel,
  validateStudioInviteRestrictedEmail,
} from "./studioInviteFormValidation.ts";

export interface CreateStudioInviteFormProps {
  readonly disabled?: boolean;
  readonly onCancel: () => void;
  readonly onCreated: (created: CreateStudioInviteResponse) => void;
  readonly onCreateInvite: (
    payload: CreateStudioInviteRequest,
  ) => Promise<CreateStudioInviteActionOutcome>;
}

export function CreateStudioInviteForm(props: CreateStudioInviteFormProps) {
  const [restrictedEmail, setRestrictedEmail] = createSignal("");
  const [label, setLabel] = createSignal("");
  const [emailError, setEmailError] = createSignal<string | null>(null);
  const [labelError, setLabelError] = createSignal<string | null>(null);
  const [submitError, setSubmitError] = createSignal<string | null>(null);
  const [submitting, setSubmitting] = createSignal(false);
  let submitInFlight = false;
  let disposed = false;
  let emailInputRef: HTMLInputElement | undefined;
  let labelInputRef: HTMLInputElement | undefined;

  onCleanup(() => {
    disposed = true;
  });

  const isDisabled = (): boolean => Boolean(props.disabled) || submitting();

  const handleEmailInput = (value: string): void => {
    setRestrictedEmail(value);
    if (emailError() !== null) {
      setEmailError(validateStudioInviteRestrictedEmail(value));
    }
  };

  const handleLabelInput = (value: string): void => {
    setLabel(value);
    if (labelError() !== null) {
      setLabelError(validateStudioInviteLabel(value));
    }
  };

  const handleSubmit = async (event: SubmitEvent): Promise<void> => {
    event.preventDefault();
    if (submitInFlight || props.disabled) {
      return;
    }

    const nextEmailError = validateStudioInviteRestrictedEmail(restrictedEmail());
    const nextLabelError = validateStudioInviteLabel(label());

    setEmailError(nextEmailError);
    setLabelError(nextLabelError);

    const firstInvalidInput: HTMLInputElement | undefined =
      nextEmailError !== null ? emailInputRef : nextLabelError !== null ? labelInputRef : undefined;

    if (firstInvalidInput !== undefined) {
      firstInvalidInput.focus();
      return;
    }

    submitInFlight = true;
    setSubmitError(null);
    setSubmitting(true);

    const payload = buildCreateStudioInviteRequest(restrictedEmail(), label());
    const outcome = await props.onCreateInvite(payload);
    submitInFlight = false;
    if (disposed) {
      return;
    }
    setSubmitting(false);

    if (outcome.ok) {
      setRestrictedEmail("");
      setLabel("");
      setEmailError(null);
      setLabelError(null);
      setSubmitError(null);
      props.onCreated(outcome.data);
    } else {
      setSubmitError(outcome.errorDetail ?? "Unable to create studio invite right now.");
    }
  };

  return (
    <form
      novalidate
      onSubmit={(event) => void handleSubmit(event)}
      data-testid="create-studio-invite-form"
      class="mt-5 space-y-5 rounded-xl border border-slate-800 bg-slate-950/80 p-5"
    >
      <div class="border-b border-slate-800 pb-3">
        <h4 class="text-base font-semibold text-white">Create a studio invite</h4>
        <p class="mt-0.5 text-xs text-slate-400">
          Mint a single-use magic link allowing a recipient to create one studio.
        </p>
      </div>

      <Show when={submitError()}>
        {(errorMessage) => (
          <div
            role="alert"
            data-testid="create-studio-invite-error"
            class="rounded-xl border border-rose-400/40 bg-rose-500/15 px-4 py-3 text-sm text-rose-200"
          >
            {errorMessage()}
          </div>
        )}
      </Show>

      <div>
        <label
          for="create-studio-invite-restricted-email"
          class="block text-sm font-semibold text-slate-100"
        >
          Restricted email <span class="font-normal text-slate-400">(optional)</span>
        </label>
        <input
          ref={(element) => {
            emailInputRef = element;
          }}
          id="create-studio-invite-restricted-email"
          name="restrictedEmail"
          type="email"
          maxlength={STUDIO_INVITE_EMAIL_MAX_LENGTH}
          aria-invalid={emailError() ? "true" : "false"}
          aria-describedby={
            emailError()
              ? "create-studio-invite-restricted-email-hint create-studio-invite-restricted-email-error"
              : "create-studio-invite-restricted-email-hint"
          }
          disabled={isDisabled()}
          value={restrictedEmail()}
          placeholder="founder@example.org"
          onInput={(event) => handleEmailInput(event.currentTarget.value)}
          data-testid="studio-invite-restricted-email-input"
          class="mt-1.5 block w-full rounded-xl border border-slate-700 bg-slate-950/90 px-4 py-2.5 text-sm text-white placeholder-slate-500 transition focus:border-amber-400 focus:outline-none disabled:cursor-not-allowed disabled:opacity-60"
        />
        <p id="create-studio-invite-restricted-email-hint" class="mt-1.5 text-xs text-slate-400">
          Leave blank to allow any verified account to redeem the link, or restrict it to one email
          address.
        </p>
        <Show when={emailError()}>
          {(errorMessage) => (
            <p
              id="create-studio-invite-restricted-email-error"
              role="alert"
              data-testid="studio-invite-restricted-email-error"
              class="mt-1.5 text-xs font-medium text-rose-300"
            >
              {errorMessage()}
            </p>
          )}
        </Show>
      </div>

      <div>
        <label for="create-studio-invite-label" class="block text-sm font-semibold text-slate-100">
          Admin label <span class="font-normal text-slate-400">(optional)</span>
        </label>
        <input
          ref={(element) => {
            labelInputRef = element;
          }}
          id="create-studio-invite-label"
          name="label"
          type="text"
          maxlength={STUDIO_INVITE_LABEL_MAX_LENGTH}
          aria-invalid={labelError() ? "true" : "false"}
          aria-describedby={
            labelError()
              ? "create-studio-invite-label-hint create-studio-invite-label-error"
              : "create-studio-invite-label-hint"
          }
          disabled={isDisabled()}
          value={label()}
          placeholder="e.g. Spring convention organizer"
          onInput={(event) => handleLabelInput(event.currentTarget.value)}
          data-testid="studio-invite-label-input"
          class="mt-1.5 block w-full rounded-xl border border-slate-700 bg-slate-950/90 px-4 py-2.5 text-sm text-white placeholder-slate-500 transition focus:border-amber-400 focus:outline-none disabled:cursor-not-allowed disabled:opacity-60"
        />
        <p id="create-studio-invite-label-hint" class="mt-1.5 text-xs text-slate-400">
          Visible only to Instance Admins. {label().length} / {STUDIO_INVITE_LABEL_MAX_LENGTH}{" "}
          characters
        </p>
        <Show when={labelError()}>
          {(errorMessage) => (
            <p
              id="create-studio-invite-label-error"
              role="alert"
              data-testid="studio-invite-label-error"
              class="mt-1.5 text-xs font-medium text-rose-300"
            >
              {errorMessage()}
            </p>
          )}
        </Show>
      </div>

      <div class="flex flex-wrap items-center justify-end gap-3 border-t border-slate-800 pt-4">
        <button
          type="button"
          data-testid="cancel-create-studio-invite-button"
          disabled={submitting()}
          onClick={() => props.onCancel()}
          class="rounded-xl border border-slate-700 bg-slate-900 px-4 py-2 text-sm font-medium text-slate-200 transition hover:border-slate-500 hover:text-white disabled:cursor-not-allowed disabled:opacity-60"
        >
          Cancel
        </button>
        <button
          type="submit"
          data-testid="submit-create-studio-invite-button"
          disabled={isDisabled()}
          class="rounded-xl border border-amber-300/40 bg-amber-400 px-5 py-2 text-sm font-semibold text-slate-950 transition hover:bg-amber-300 disabled:cursor-not-allowed disabled:opacity-60"
        >
          {submitting() ? "Creating..." : "Create invite"}
        </button>
      </div>
    </form>
  );
}
