import { createSignal, onCleanup, Show } from "solid-js";
import {
  deriveStudioAliasFromDisplayName,
  STUDIO_ALIAS_MAX_LENGTH,
  validateStudioAlias,
} from "../api/studioAlias.ts";
import type { CreateStudioRequest, Studio } from "../api/studioClient.ts";
import type { CreateStudioActionOutcome } from "../state/studioSessionActions.ts";
import {
  buildCreateStudioRequest,
  STUDIO_DESCRIPTION_MAX_LENGTH,
  STUDIO_DISPLAY_NAME_MAX_LENGTH,
  STUDIO_OWNER_EMAIL_MAX_LENGTH,
  validateStudioDescription,
  validateStudioDisplayName,
  validateStudioOwnerEmail,
} from "./studioFormValidation.ts";

export {
  buildCreateStudioRequest,
  containsControlChar,
  STUDIO_DESCRIPTION_MAX_LENGTH,
  STUDIO_DISPLAY_NAME_MAX_LENGTH,
  STUDIO_OWNER_EMAIL_MAX_LENGTH,
  validateStudioDescription,
  validateStudioDisplayName,
  validateStudioOwnerEmail,
} from "./studioFormValidation.ts";

export interface CreateStudioFormProps {
  readonly isInstanceAdmin: boolean;
  readonly inviteToken?: string | null;
  readonly disabled?: boolean;
  readonly onCancel: () => void;
  readonly onCreated: (
    studio: Studio,
    delegatedOwnerEmail: string | null,
    refreshWarning: string | null,
  ) => void;
  readonly onCreateStudio: (payload: CreateStudioRequest) => Promise<CreateStudioActionOutcome>;
}

export function CreateStudioForm(props: CreateStudioFormProps) {
  const [displayName, setDisplayName] = createSignal("");
  const [alias, setAlias] = createSignal("");
  const [aliasManuallyEdited, setAliasManuallyEdited] = createSignal(false);
  const [aliasTouched, setAliasTouched] = createSignal(false);
  const [description, setDescription] = createSignal("");
  const [ownerEmail, setOwnerEmail] = createSignal("");
  const [displayNameError, setDisplayNameError] = createSignal<string | null>(null);
  const [aliasError, setAliasError] = createSignal<string | null>(null);
  const [descriptionError, setDescriptionError] = createSignal<string | null>(null);
  const [ownerEmailError, setOwnerEmailError] = createSignal<string | null>(null);
  const [submitError, setSubmitError] = createSignal<string | null>(null);
  const [submitting, setSubmitting] = createSignal(false);
  let submitInFlight = false;
  let disposed = false;
  let displayNameInputRef: HTMLInputElement | undefined;
  let aliasInputRef: HTMLInputElement | undefined;
  let descriptionInputRef: HTMLTextAreaElement | undefined;
  let ownerEmailInputRef: HTMLInputElement | undefined;

  onCleanup(() => {
    disposed = true;
  });

  const isDisabled = (): boolean => Boolean(props.disabled) || submitting();
  const isRedeemingInvite = (): boolean => (props.inviteToken?.trim().length ?? 0) > 0;
  const showOwnerEmailField = (): boolean => props.isInstanceAdmin && !isRedeemingInvite();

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

  const handleOwnerEmailInput = (value: string): void => {
    setOwnerEmail(value);
    if (ownerEmailError() !== null) {
      setOwnerEmailError(validateStudioOwnerEmail(value));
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
    const nextOwnerEmailError = showOwnerEmailField()
      ? validateStudioOwnerEmail(ownerEmail())
      : null;

    setDisplayNameError(nextDisplayNameError);
    setAliasTouched(true);
    setAliasError(nextAliasError);
    setDescriptionError(nextDescriptionError);
    setOwnerEmailError(nextOwnerEmailError);

    const firstInvalidInput: HTMLElement | undefined =
      nextDisplayNameError !== null
        ? displayNameInputRef
        : nextAliasError !== null
          ? aliasInputRef
          : nextDescriptionError !== null
            ? descriptionInputRef
            : nextOwnerEmailError !== null
              ? ownerEmailInputRef
              : undefined;

    if (firstInvalidInput !== undefined) {
      firstInvalidInput.focus();
      return;
    }

    submitInFlight = true;
    setSubmitError(null);
    setSubmitting(true);

    const showOwnerEmail = showOwnerEmailField();
    const payload = buildCreateStudioRequest(
      displayName(),
      alias(),
      description(),
      ownerEmail(),
      showOwnerEmail,
      props.inviteToken,
    );
    const delegatedEmail =
      showOwnerEmail && payload.ownerEmail !== undefined ? payload.ownerEmail : null;
    const outcome = await props.onCreateStudio(payload);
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
      setOwnerEmail("");
      setDisplayNameError(null);
      setAliasError(null);
      setDescriptionError(null);
      setOwnerEmailError(null);
      setSubmitError(null);
      props.onCreated(outcome.studio, delegatedEmail, outcome.refreshWarning ?? null);
    } else {
      setSubmitError(outcome.errorDetail ?? "Unable to create studio right now.");
    }
  };

  return (
    <form
      novalidate
      onSubmit={(event) => void handleSubmit(event)}
      data-testid="create-studio-form"
      class="mt-5 space-y-5 rounded-xl border border-slate-800 bg-slate-950/80 p-5"
    >
      <div class="border-b border-slate-800 pb-3">
        <h4 class="text-base font-semibold text-white">Create a new studio</h4>
        <p class="mt-0.5 text-xs text-slate-400">
          Choose a display name and a unique human-shareable alias for your studio.
        </p>
      </div>

      <Show when={submitError()}>
        {(errorMessage) => (
          <div
            role="alert"
            data-testid="create-studio-error"
            class="rounded-xl border border-rose-400/40 bg-rose-500/15 px-4 py-3 text-sm text-rose-200"
          >
            {errorMessage()}
          </div>
        )}
      </Show>

      <div>
        <label for="create-studio-display-name" class="block text-sm font-semibold text-slate-100">
          Display name{" "}
          <span class="font-normal text-rose-300" aria-hidden="true">
            *
          </span>
        </label>
        <input
          ref={(element) => {
            displayNameInputRef = element;
          }}
          id="create-studio-display-name"
          name="displayName"
          type="text"
          required
          aria-required="true"
          aria-invalid={displayNameError() ? "true" : "false"}
          aria-describedby={displayNameError() ? "create-studio-display-name-error" : undefined}
          maxlength={STUDIO_DISPLAY_NAME_MAX_LENGTH}
          disabled={isDisabled()}
          value={displayName()}
          placeholder="e.g. Emerald Troupe"
          onInput={(event) => handleDisplayNameInput(event.currentTarget.value)}
          data-testid="studio-display-name-input"
          class="mt-1.5 block w-full rounded-xl border border-slate-700 bg-slate-950/90 px-4 py-2.5 text-sm text-white placeholder-slate-500 transition focus:border-emerald-400 focus:outline-none disabled:cursor-not-allowed disabled:opacity-60"
        />
        <Show when={displayNameError()}>
          {(errorMessage) => (
            <p
              id="create-studio-display-name-error"
              role="alert"
              data-testid="studio-display-name-error"
              class="mt-1.5 text-xs font-medium text-rose-300"
            >
              {errorMessage()}
            </p>
          )}
        </Show>
      </div>

      <div>
        <label for="create-studio-alias" class="block text-sm font-semibold text-slate-100">
          Alias{" "}
          <span class="font-normal text-rose-300" aria-hidden="true">
            *
          </span>
        </label>
        <input
          ref={(element) => {
            aliasInputRef = element;
          }}
          id="create-studio-alias"
          name="alias"
          type="text"
          required
          aria-required="true"
          aria-invalid={aliasError() ? "true" : "false"}
          aria-describedby={
            aliasError()
              ? "create-studio-alias-hint create-studio-alias-error"
              : "create-studio-alias-hint"
          }
          maxlength={STUDIO_ALIAS_MAX_LENGTH}
          disabled={isDisabled()}
          value={alias()}
          placeholder="e.g. emerald-troupe"
          onInput={(event) => handleAliasInput(event.currentTarget.value)}
          data-testid="studio-alias-input"
          class="mt-1.5 block w-full rounded-xl border border-slate-700 bg-slate-950/90 px-4 py-2.5 font-mono text-sm text-white placeholder-slate-500 transition focus:border-emerald-400 focus:outline-none disabled:cursor-not-allowed disabled:opacity-60"
        />
        <p
          id="create-studio-alias-hint"
          data-testid="studio-alias-hint"
          class="mt-1.5 text-xs text-slate-400"
        >
          3–63 characters, lowercase letters, digits, and single hyphens; must start with a letter
          and cannot resemble a UUID.
        </p>
        <Show when={aliasError()}>
          {(errorMessage) => (
            <p
              id="create-studio-alias-error"
              role="alert"
              data-testid="studio-alias-error"
              class="mt-1.5 text-xs font-medium text-rose-300"
            >
              {errorMessage()}
            </p>
          )}
        </Show>
      </div>

      <div>
        <label for="create-studio-description" class="block text-sm font-semibold text-slate-100">
          Description <span class="font-normal text-slate-400">(optional)</span>
        </label>
        <textarea
          ref={(element) => {
            descriptionInputRef = element;
          }}
          id="create-studio-description"
          name="description"
          rows={3}
          maxlength={STUDIO_DESCRIPTION_MAX_LENGTH}
          aria-invalid={descriptionError() ? "true" : "false"}
          aria-describedby={
            descriptionError()
              ? "create-studio-description-hint create-studio-description-error"
              : "create-studio-description-hint"
          }
          disabled={isDisabled()}
          value={description()}
          placeholder="Describe your troupe, larp focus, or community style."
          onInput={(event) => handleDescriptionInput(event.currentTarget.value)}
          data-testid="studio-description-input"
          class="mt-1.5 block w-full rounded-xl border border-slate-700 bg-slate-950/90 px-4 py-2.5 text-sm text-white placeholder-slate-500 transition focus:border-emerald-400 focus:outline-none disabled:cursor-not-allowed disabled:opacity-60"
        />
        <p
          id="create-studio-description-hint"
          data-testid="studio-description-count"
          class="mt-1.5 text-xs text-slate-400"
        >
          Multi-line text supported. {description().length} / {STUDIO_DESCRIPTION_MAX_LENGTH}{" "}
          characters
        </p>
        <Show when={descriptionError()}>
          {(errorMessage) => (
            <p
              id="create-studio-description-error"
              role="alert"
              data-testid="studio-description-error"
              class="mt-1.5 text-xs font-medium text-rose-300"
            >
              {errorMessage()}
            </p>
          )}
        </Show>
      </div>

      <Show when={showOwnerEmailField()}>
        <div>
          <label for="create-studio-owner-email" class="block text-sm font-semibold text-slate-100">
            Owner email <span class="font-normal text-slate-400">(optional)</span>
          </label>
          <input
            ref={(element) => {
              ownerEmailInputRef = element;
            }}
            id="create-studio-owner-email"
            name="ownerEmail"
            type="email"
            maxlength={STUDIO_OWNER_EMAIL_MAX_LENGTH}
            aria-invalid={ownerEmailError() ? "true" : "false"}
            aria-describedby={
              ownerEmailError()
                ? "create-studio-owner-email-hint create-studio-owner-email-error"
                : "create-studio-owner-email-hint"
            }
            disabled={isDisabled()}
            value={ownerEmail()}
            placeholder="director@example.org"
            onInput={(event) => handleOwnerEmailInput(event.currentTarget.value)}
            data-testid="studio-owner-email-input"
            class="mt-1.5 block w-full rounded-xl border border-slate-700 bg-slate-950/90 px-4 py-2.5 text-sm text-white placeholder-slate-500 transition focus:border-amber-400 focus:outline-none disabled:cursor-not-allowed disabled:opacity-60"
          />
          <p id="create-studio-owner-email-hint" class="mt-1.5 text-xs text-slate-400">
            Leave blank to assign yourself as initial Studio Admin, or enter a verified user&apos;s
            email.
          </p>
          <Show when={ownerEmailError()}>
            {(errorMessage) => (
              <p
                id="create-studio-owner-email-error"
                role="alert"
                data-testid="studio-owner-email-error"
                class="mt-1.5 text-xs font-medium text-rose-300"
              >
                {errorMessage()}
              </p>
            )}
          </Show>
        </div>
      </Show>

      <div class="flex flex-wrap items-center justify-end gap-3 border-t border-slate-800 pt-4">
        <button
          type="button"
          data-testid="cancel-create-studio-button"
          disabled={submitting()}
          onClick={() => props.onCancel()}
          class="rounded-xl border border-slate-700 bg-slate-900 px-4 py-2 text-sm font-medium text-slate-200 transition hover:border-slate-500 hover:text-white disabled:cursor-not-allowed disabled:opacity-60"
        >
          Cancel
        </button>
        <button
          type="submit"
          data-testid="submit-create-studio-button"
          disabled={isDisabled()}
          class="rounded-xl border border-emerald-300/40 bg-emerald-400 px-5 py-2 text-sm font-semibold text-slate-950 transition hover:bg-emerald-300 disabled:cursor-not-allowed disabled:opacity-60"
        >
          {submitting() ? "Creating..." : "Create studio"}
        </button>
      </div>
    </form>
  );
}
