import { For, Show } from "solid-js";
import type { ProfileUpdateRequest, PronounPreset } from "../api/profileClient.ts";

export const DISPLAY_NAME_MAX_LENGTH = 200;
export const PRONOUNS_MAX_LENGTH = 100;
export const BACKGROUND_MAX_LENGTH = 2000;
export const PROFILE_UPDATE_MASK = "displayName,pronouns,background";

export interface ProfileActionOutcome {
  readonly ok: boolean;
  readonly errorDetail: string | null;
}

export interface ProfileFormFieldsProps {
  readonly idPrefix: string;
  readonly displayName: string;
  readonly onDisplayNameChange: (value: string) => void;
  readonly displayNameError: string | null;
  readonly pronouns: string;
  readonly onPronounsChange: (value: string) => void;
  readonly pronounPresets: readonly PronounPreset[];
  readonly presetsLoading?: boolean;
  readonly background: string;
  readonly onBackgroundChange: (value: string) => void;
  readonly disabled?: boolean;
}

export function validateProfileDisplayName(displayName: string): string | null {
  if (displayName.trim().length === 0) {
    return "Display name is required.";
  }
  return null;
}

export function buildProfileUpdateRequest(
  displayName: string,
  pronouns: string,
  background: string,
): ProfileUpdateRequest {
  const trimmedDisplayName = displayName.trim();
  const trimmedPronouns = pronouns.trim();
  const trimmedBackground = background.trim();
  return {
    displayName: trimmedDisplayName,
    ...(trimmedPronouns.length > 0 ? { pronouns: trimmedPronouns } : {}),
    ...(trimmedBackground.length > 0 ? { background: trimmedBackground } : {}),
  };
}

export function ProfileFormFields(props: ProfileFormFieldsProps) {
  const displayNameId = () => `${props.idPrefix}-display-name`;
  const displayNameErrorId = () => `${props.idPrefix}-display-name-error`;
  const pronounsId = () => `${props.idPrefix}-pronouns`;
  const backgroundId = () => `${props.idPrefix}-background`;
  const backgroundHintId = () => `${props.idPrefix}-background-hint`;

  const isPresetSelected = (presetDisplayName: string): boolean =>
    props.pronouns.trim() === presetDisplayName;

  return (
    <div class="space-y-5">
      <div>
        <label for={displayNameId()} class="block text-sm font-semibold text-slate-100">
          Display name{" "}
          <span class="font-normal text-rose-300" aria-hidden="true">
            *
          </span>
        </label>
        <input
          id={displayNameId()}
          name="displayName"
          type="text"
          required
          aria-required="true"
          aria-invalid={props.displayNameError ? "true" : "false"}
          aria-describedby={props.displayNameError ? displayNameErrorId() : undefined}
          maxlength={DISPLAY_NAME_MAX_LENGTH}
          disabled={props.disabled}
          value={props.displayName}
          onInput={(event) => props.onDisplayNameChange(event.currentTarget.value)}
          data-testid="profile-display-name-input"
          class="mt-1.5 block w-full rounded-xl border border-slate-700 bg-slate-950/90 px-4 py-2.5 text-sm text-white placeholder-slate-500 transition focus:border-sky-400 focus:outline-none disabled:cursor-not-allowed disabled:opacity-60"
        />
        <Show when={props.displayNameError}>
          {(errorMessage) => (
            <p
              id={displayNameErrorId()}
              role="alert"
              data-testid="profile-display-name-error"
              class="mt-1.5 text-xs font-medium text-rose-300"
            >
              {errorMessage()}
            </p>
          )}
        </Show>
      </div>

      <div>
        <label for={pronounsId()} class="block text-sm font-semibold text-slate-100">
          Pronouns <span class="font-normal text-slate-400">(optional)</span>
        </label>
        <input
          id={pronounsId()}
          name="pronouns"
          type="text"
          maxlength={PRONOUNS_MAX_LENGTH}
          disabled={props.disabled}
          value={props.pronouns}
          placeholder="e.g. she/they or enter your own"
          onInput={(event) => props.onPronounsChange(event.currentTarget.value)}
          data-testid="profile-pronouns-input"
          class="mt-1.5 block w-full rounded-xl border border-slate-700 bg-slate-950/90 px-4 py-2.5 text-sm text-white placeholder-slate-500 transition focus:border-sky-400 focus:outline-none disabled:cursor-not-allowed disabled:opacity-60"
        />

        <Show when={props.pronounPresets.length > 0}>
          <fieldset
            data-testid="pronoun-preset-chips"
            class="mt-2.5 flex flex-wrap gap-2 border-0 p-0"
          >
            <legend class="sr-only">Quick-pick pronouns</legend>
            <For each={props.pronounPresets}>
              {(preset) => (
                <button
                  type="button"
                  data-testid="pronoun-preset-chip"
                  aria-pressed={isPresetSelected(preset.displayName) ? "true" : "false"}
                  disabled={props.disabled}
                  onClick={() => props.onPronounsChange(preset.displayName)}
                  class={
                    isPresetSelected(preset.displayName)
                      ? "rounded-full border border-sky-300 bg-sky-400/20 px-3 py-1 text-xs font-semibold text-sky-100 transition hover:bg-sky-400/30 disabled:cursor-not-allowed disabled:opacity-60"
                      : "rounded-full border border-slate-700 bg-slate-900/90 px-3 py-1 text-xs font-medium text-slate-300 transition hover:border-sky-400/50 hover:text-white disabled:cursor-not-allowed disabled:opacity-60"
                  }
                >
                  {preset.displayName}
                </button>
              )}
            </For>
          </fieldset>
        </Show>

        <Show when={props.pronounPresets.length === 0 && props.presetsLoading}>
          <p data-testid="pronoun-presets-loading" class="mt-2 text-xs text-slate-400">
            Loading pronoun suggestions...
          </p>
        </Show>
      </div>

      <div>
        <label for={backgroundId()} class="block text-sm font-semibold text-slate-100">
          Background <span class="font-normal text-slate-400">(optional)</span>
        </label>
        <textarea
          id={backgroundId()}
          name="background"
          rows={4}
          maxlength={BACKGROUND_MAX_LENGTH}
          aria-describedby={backgroundHintId()}
          disabled={props.disabled}
          value={props.background}
          placeholder="Share a bit about your larp interests, play styles, or community background."
          onInput={(event) => props.onBackgroundChange(event.currentTarget.value)}
          data-testid="profile-background-input"
          class="mt-1.5 block w-full rounded-xl border border-slate-700 bg-slate-950/90 px-4 py-2.5 text-sm text-white placeholder-slate-500 transition focus:border-sky-400 focus:outline-none disabled:cursor-not-allowed disabled:opacity-60"
        />
        <p
          id={backgroundHintId()}
          data-testid="profile-background-count"
          class="mt-1.5 text-xs text-slate-400"
        >
          Multi-line text supported. {props.background.length} / {BACKGROUND_MAX_LENGTH} characters
        </p>
      </div>
    </div>
  );
}
