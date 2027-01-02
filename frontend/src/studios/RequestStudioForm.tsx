import { createSignal, onCleanup, Show } from "solid-js";
import {
  deriveStudioAliasFromDisplayName,
  STUDIO_ALIAS_MAX_LENGTH,
  validateStudioAlias,
} from "../api/studioAlias.ts";
import type {
  CreateStudioRequestPayload,
  RequesterStudioRequest,
} from "../api/studioRequestClient.ts";
import {
  STUDIO_DESCRIPTION_MAX_LENGTH,
  STUDIO_DISPLAY_NAME_MAX_LENGTH,
  validateStudioDescription,
  validateStudioDisplayName,
} from "../components/studioFormValidation.ts";
import type { CreateStudioRequestActionOutcome } from "../state/myStudioRequestActions.ts";
import {
  buildCreateStudioRequestPayload,
  STUDIO_REQUEST_NOTE_MAX_LENGTH,
  validateStudioRequestNote,
} from "./studioRequestValidation.ts";

export interface RequestStudioFormProps {
  readonly disabled?: boolean;
  readonly onCancel: () => void;
  readonly onSubmitted: (
    studioRequest: RequesterStudioRequest,
    refreshWarning: string | null,
  ) => void;
  readonly onSubmitRequest: (
    payload: CreateStudioRequestPayload,
  ) => Promise<CreateStudioRequestActionOutcome>;
}

export function RequestStudioForm(props: RequestStudioFormProps) {
  const [displayName, setDisplayName] = createSignal("");
  const [alias, setAlias] = createSignal("");
  const [aliasManuallyEdited, setAliasManuallyEdited] = createSignal(false);
  const [aliasTouched, setAliasTouched] = createSignal(false);
  const [description, setDescription] = createSignal("");
  const [requestNote, setRequestNote] = createSignal("");
  const [displayNameError, setDisplayNameError] = createSignal<string | null>(null);
  const [aliasError, setAliasError] = createSignal<string | null>(null);
  const [descriptionError, setDescriptionError] = createSignal<string | null>(null);
  const [requestNoteError, setRequestNoteError] = createSignal<string | null>(null);
  const [submitError, setSubmitError] = createSignal<string | null>(null);
  const [submitting, setSubmitting] = createSignal(false);
  let submitInFlight = false;
  let disposed = false;
  let displayNameInputRef: HTMLInputElement | undefined;
  let aliasInputRef: HTMLInputElement | undefined;
  let descriptionInputRef: HTMLTextAreaElement | undefined;
  let requestNoteInputRef: HTMLTextAreaElement | undefined;

  onCleanup(() => {
    disposed = true;
  });

  const isDisabled = (): boolean => Boolean(props.disabled) || submitting();

  const handleDisplayNameInput = (value: string): void => {
    setDisplayName(value);
    if (displayNameError() !== null) {
      setDisplayNameError(validateStudioDisplayName(value));
    }
    if (!aliasManuallyEdited()) {
      const derived = deriveStudioAliasFromDisplayName(value);
      setAlias(derived);
      if (aliasTouched() || aliasError() !== null) {
        setAliasError(validateStudioAlias(derived));
      }
    }
  };

  const handleAliasInput = (value: string): void => {
    setAliasManuallyEdited(true);
    setAliasTouched(true);
    setAlias(value);
    setAliasError(validateStudioAlias(value));
  };

  const handleDescriptionInput = (value: string): void => {
    setDescription(value);
    if (descriptionError() !== null) {
      setDescriptionError(validateStudioDescription(value));
    }
  };

  const handleRequestNoteInput = (value: string): void => {
    setRequestNote(value);
    if (requestNoteError() !== null) {
      setRequestNoteError(validateStudioRequestNote(value));
    }
  };

  const handleSubmit = async (event: SubmitEvent): Promise<void> => {
    event.preventDefault();
    if (submitInFlight || props.disabled) {
      return;
    }

    const nextDisplayNameError = validateStudioDisplayName(displayName());
    const nextAliasError = validateStudioAlias(alias());
    const nextDescriptionError = validateStudioDescription(description());
    const nextRequestNoteError = validateStudioRequestNote(requestNote());

    setDisplayNameError(nextDisplayNameError);
    setAliasTouched(true);
    setAliasError(nextAliasError);
    setDescriptionError(nextDescriptionError);
    setRequestNoteError(nextRequestNoteError);

    const firstInvalidInput: HTMLElement | undefined =
      nextDisplayNameError !== null
        ? displayNameInputRef
        : nextAliasError !== null
          ? aliasInputRef
          : nextDescriptionError !== null
            ? descriptionInputRef
            : nextRequestNoteError !== null
              ? requestNoteInputRef
              : undefined;

    if (firstInvalidInput !== undefined) {
      firstInvalidInput.focus();
      return;
    }

    submitInFlight = true;
    setSubmitError(null);
    setSubmitting(true);

    const payload = buildCreateStudioRequestPayload(
      displayName(),
      alias(),
      description(),
      requestNote(),
    );
    const outcome = await props.onSubmitRequest(payload);
    submitInFlight = false;
    if (disposed) {
      return;
    }
    setSubmitting(false);

    if (outcome.ok) {
      setDisplayName("");
      setAlias("");
      setAliasManuallyEdited(false);
      setAliasTouched(false);
      setDescription("");
      setRequestNote("");
      setDisplayNameError(null);
      setAliasError(null);
      setDescriptionError(null);
      setRequestNoteError(null);
      setSubmitError(null);
      props.onSubmitted(outcome.studioRequest, outcome.refreshWarning);
    } else {
      setSubmitError(outcome.errorDetail ?? "Unable to submit your studio request right now.");
    }
  };

  return (
    <form
      novalidate
      onSubmit={(event) => void handleSubmit(event)}
      data-testid="request-studio-form"
      class="mt-5 space-y-5 rounded-xl border border-slate-800 bg-slate-950/80 p-5"
    >
      <div class="border-b border-slate-800 pb-3">
        <h4 class="text-base font-semibold text-white">Request a studio</h4>
        <p class="mt-0.5 text-xs text-slate-400">
          Reserve your preferred studio alias and share context for Instance Admin review.
        </p>
      </div>

      <Show when={submitError()}>
        {(errorMessage) => (
          <div
            role="alert"
            data-testid="request-studio-error"
            class="rounded-xl border border-rose-400/40 bg-rose-500/15 px-4 py-3 text-sm text-rose-200"
          >
            {errorMessage()}
          </div>
        )}
      </Show>

      <div>
        <label for="request-studio-display-name" class="block text-sm font-semibold text-slate-100">
          Display name{" "}
          <span class="font-normal text-rose-300" aria-hidden="true">
            *
          </span>
        </label>
        <input
          ref={(element) => {
            displayNameInputRef = element;
          }}
          id="request-studio-display-name"
          name="displayName"
          type="text"
          required
          aria-required="true"
          aria-invalid={displayNameError() ? "true" : "false"}
          aria-describedby={displayNameError() ? "request-studio-display-name-error" : undefined}
          maxlength={STUDIO_DISPLAY_NAME_MAX_LENGTH}
          disabled={isDisabled()}
          value={displayName()}
          placeholder="e.g. Emerald Troupe"
          onInput={(event) => handleDisplayNameInput(event.currentTarget.value)}
          data-testid="request-studio-display-name-input"
          class="mt-1.5 block w-full rounded-xl border border-slate-700 bg-slate-950/90 px-4 py-2.5 text-sm text-white placeholder-slate-500 transition focus:border-emerald-400 focus:outline-none disabled:cursor-not-allowed disabled:opacity-60"
        />
        <Show when={displayNameError()}>
          {(errorMessage) => (
            <p
              id="request-studio-display-name-error"
              role="alert"
              data-testid="request-studio-display-name-error"
              class="mt-1.5 text-xs font-medium text-rose-300"
            >
              {errorMessage()}
            </p>
          )}
        </Show>
      </div>

      <div>
        <label for="request-studio-alias" class="block text-sm font-semibold text-slate-100">
          Alias{" "}
          <span class="font-normal text-rose-300" aria-hidden="true">
            *
          </span>
        </label>
        <input
          ref={(element) => {
            aliasInputRef = element;
          }}
          id="request-studio-alias"
          name="alias"
          type="text"
          required
          aria-required="true"
          aria-invalid={aliasError() ? "true" : "false"}
          aria-describedby={
            aliasError()
              ? "request-studio-alias-hint request-studio-alias-error"
              : "request-studio-alias-hint"
          }
          maxlength={STUDIO_ALIAS_MAX_LENGTH}
          disabled={isDisabled()}
          value={alias()}
          placeholder="e.g. emerald-troupe"
          onInput={(event) => handleAliasInput(event.currentTarget.value)}
          data-testid="request-studio-alias-input"
          class="mt-1.5 block w-full rounded-xl border border-slate-700 bg-slate-950/90 px-4 py-2.5 font-mono text-sm text-white placeholder-slate-500 transition focus:border-emerald-400 focus:outline-none disabled:cursor-not-allowed disabled:opacity-60"
        />
        <p
          id="request-studio-alias-hint"
          data-testid="request-studio-alias-hint"
          class="mt-1.5 text-xs text-slate-400"
        >
          3–63 characters, lowercase letters, digits, and single hyphens; must start with a letter
          and cannot resemble a UUID.
        </p>
        <Show when={aliasError()}>
          {(errorMessage) => (
            <p
              id="request-studio-alias-error"
              role="alert"
              data-testid="request-studio-alias-error"
              class="mt-1.5 text-xs font-medium text-rose-300"
            >
              {errorMessage()}
            </p>
          )}
        </Show>
      </div>

      <div>
        <label for="request-studio-description" class="block text-sm font-semibold text-slate-100">
          Public description <span class="font-normal text-slate-400">(optional)</span>
        </label>
        <textarea
          ref={(element) => {
            descriptionInputRef = element;
          }}
          id="request-studio-description"
          name="description"
          rows={3}
          maxlength={STUDIO_DESCRIPTION_MAX_LENGTH}
          aria-invalid={descriptionError() ? "true" : "false"}
          aria-describedby={
            descriptionError()
              ? "request-studio-description-hint request-studio-description-error"
              : "request-studio-description-hint"
          }
          disabled={isDisabled()}
          value={description()}
          placeholder="Describe your troupe, larp focus, or community style."
          onInput={(event) => handleDescriptionInput(event.currentTarget.value)}
          data-testid="request-studio-description-input"
          class="mt-1.5 block w-full rounded-xl border border-slate-700 bg-slate-950/90 px-4 py-2.5 text-sm text-white placeholder-slate-500 transition focus:border-emerald-400 focus:outline-none disabled:cursor-not-allowed disabled:opacity-60"
        />
        <p
          id="request-studio-description-hint"
          data-testid="request-studio-description-count"
          class="mt-1.5 text-xs text-slate-400"
        >
          Shown on your studio once approved. {description().length} /{" "}
          {STUDIO_DESCRIPTION_MAX_LENGTH} characters
        </p>
        <Show when={descriptionError()}>
          {(errorMessage) => (
            <p
              id="request-studio-description-error"
              role="alert"
              data-testid="request-studio-description-error"
              class="mt-1.5 text-xs font-medium text-rose-300"
            >
              {errorMessage()}
            </p>
          )}
        </Show>
      </div>

      <div>
        <label for="request-studio-note" class="block text-sm font-semibold text-slate-100">
          Note to admins <span class="font-normal text-slate-400">(optional)</span>
        </label>
        <textarea
          ref={(element) => {
            requestNoteInputRef = element;
          }}
          id="request-studio-note"
          name="requestNote"
          rows={3}
          maxlength={STUDIO_REQUEST_NOTE_MAX_LENGTH}
          aria-invalid={requestNoteError() ? "true" : "false"}
          aria-describedby={
            requestNoteError()
              ? "request-studio-note-hint request-studio-note-error"
              : "request-studio-note-hint"
          }
          disabled={isDisabled()}
          value={requestNote()}
          placeholder="Share links, organizer history, or upcoming events to help reviewers."
          onInput={(event) => handleRequestNoteInput(event.currentTarget.value)}
          data-testid="request-studio-note-input"
          class="mt-1.5 block w-full rounded-xl border border-slate-700 bg-slate-950/90 px-4 py-2.5 text-sm text-white placeholder-slate-500 transition focus:border-emerald-400 focus:outline-none disabled:cursor-not-allowed disabled:opacity-60"
        />
        <p
          id="request-studio-note-hint"
          data-testid="request-studio-note-hint"
          class="mt-1.5 text-xs text-slate-400"
        >
          Visible only to Instance Admins and you — never displayed publicly. {requestNote().length}{" "}
          / {STUDIO_REQUEST_NOTE_MAX_LENGTH} characters
        </p>
        <Show when={requestNoteError()}>
          {(errorMessage) => (
            <p
              id="request-studio-note-error"
              role="alert"
              data-testid="request-studio-note-error"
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
          data-testid="cancel-request-studio-form-button"
          disabled={submitting()}
          onClick={() => props.onCancel()}
          class="rounded-xl border border-slate-700 bg-slate-900 px-4 py-2 text-sm font-medium text-slate-200 transition hover:border-slate-500 hover:text-white disabled:cursor-not-allowed disabled:opacity-60"
        >
          Cancel
        </button>
        <button
          type="submit"
          data-testid="submit-request-studio-button"
          disabled={isDisabled()}
          class="rounded-xl border border-emerald-300/40 bg-emerald-400 px-5 py-2 text-sm font-semibold text-slate-950 transition hover:bg-emerald-300 disabled:cursor-not-allowed disabled:opacity-60"
        >
          {submitting() ? "Submitting..." : "Submit request"}
        </button>
      </div>
    </form>
  );
}
