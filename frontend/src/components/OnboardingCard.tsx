import { createSignal, Show, untrack } from "solid-js";
import type { AuthenticatedUser } from "../api/authClient.ts";
import type { CompleteOnboardingRequest, PronounPreset } from "../api/profileClient.ts";
import {
  PendingStudioInviteBanner,
  type PendingStudioInviteBannerProps,
} from "./PendingStudioInviteBanner.tsx";
import {
  buildProfileUpdateRequest,
  type ProfileActionOutcome,
  ProfileFormFields,
  validateProfileDisplayName,
} from "./ProfileFormFields.tsx";

export interface OnboardingCardProps {
  readonly user: AuthenticatedUser;
  readonly pronounPresets: readonly PronounPreset[];
  readonly presetsLoading: boolean;
  readonly loggingOut: boolean;
  readonly logoutError: string | null;
  readonly pendingInvite?: PendingStudioInviteBannerProps | null;
  readonly onLogout: () => void;
  readonly onCompleteOnboarding: (
    payload: CompleteOnboardingRequest,
  ) => Promise<ProfileActionOutcome>;
}

export function OnboardingCard(props: OnboardingCardProps) {
  const [displayName, setDisplayName] = createSignal(untrack(() => props.user.displayName));
  const [pronouns, setPronouns] = createSignal("");
  const [background, setBackground] = createSignal("");
  const [displayNameError, setDisplayNameError] = createSignal<string | null>(null);
  const [submitError, setSubmitError] = createSignal<string | null>(null);
  const [submitting, setSubmitting] = createSignal(false);
  let submitInFlight = false;

  const handleDisplayNameChange = (value: string): void => {
    setDisplayName(value);
    if (displayNameError() !== null) {
      setDisplayNameError(validateProfileDisplayName(value));
    }
  };

  const handleSubmit = async (event: SubmitEvent): Promise<void> => {
    event.preventDefault();
    if (submitInFlight || props.loggingOut) {
      return;
    }

    const validationError = validateProfileDisplayName(displayName());
    if (validationError !== null) {
      setDisplayNameError(validationError);
      return;
    }

    submitInFlight = true;
    setDisplayNameError(null);
    setSubmitError(null);
    setSubmitting(true);

    const payload: CompleteOnboardingRequest = {
      profile: buildProfileUpdateRequest(displayName(), pronouns(), background()),
    };

    const outcome = await props.onCompleteOnboarding(payload);
    if (!outcome.ok) {
      submitInFlight = false;
      setSubmitError(outcome.errorDetail ?? "Unable to complete onboarding right now.");
      setSubmitting(false);
    }
  };

  return (
    <section
      data-testid="onboarding-view"
      aria-labelledby="onboarding-heading"
      class="rounded-2xl border border-sky-500/35 bg-gradient-to-br from-slate-900 via-slate-900 to-sky-950/35 p-6 shadow-xl shadow-slate-950/60 sm:p-8"
    >
      <div class="flex flex-wrap items-start justify-between gap-4">
        <div>
          <span class="inline-flex items-center rounded-full border border-sky-400/40 bg-sky-500/15 px-3 py-1 text-xs font-semibold tracking-wide text-sky-200">
            Account setup
          </span>
          <h2 id="onboarding-heading" class="mt-3 text-2xl font-bold tracking-tight text-white">
            Finish setting up your Skein profile
          </h2>
          <p class="mt-1 max-w-2xl text-sm text-slate-300">
            Confirm how you want to appear to studios and fellow players before entering your
            workspace. You can update these details anytime.
          </p>
        </div>

        <button
          type="button"
          data-testid="logout-button"
          disabled={props.loggingOut || submitting()}
          onClick={() => props.onLogout()}
          class="inline-flex items-center rounded-xl border border-slate-600 bg-slate-800/90 px-4 py-2.5 text-sm font-semibold text-slate-100 transition hover:border-rose-400/50 hover:bg-rose-500/15 hover:text-rose-100 disabled:cursor-not-allowed disabled:opacity-60"
        >
          {props.loggingOut ? "Signing out..." : "Sign out"}
        </button>
      </div>

      <Show when={props.logoutError}>
        {(errorMessage) => (
          <div
            role="alert"
            data-testid="logout-error"
            class="mt-5 rounded-xl border border-rose-400/40 bg-rose-500/15 px-4 py-3 text-sm text-rose-200"
          >
            {errorMessage()}
          </div>
        )}
      </Show>

      <Show when={submitError()}>
        {(errorMessage) => (
          <div
            role="alert"
            data-testid="onboarding-error"
            class="mt-5 rounded-xl border border-rose-400/40 bg-rose-500/15 px-4 py-3 text-sm text-rose-200"
          >
            {errorMessage()}
          </div>
        )}
      </Show>

      <Show when={props.pendingInvite}>
        {(invite) => (
          <PendingStudioInviteBanner
            status={invite().status}
            expireTime={invite().expireTime}
            errorDetail={invite().errorDetail}
            persisted={invite().persisted}
            disabled={Boolean(invite().disabled) || submitting() || props.loggingOut}
            onDismiss={invite().onDismiss}
            onSwitchAccount={invite().onSwitchAccount}
            onRetryInspect={invite().onRetryInspect}
          />
        )}
      </Show>

      <form
        novalidate
        onSubmit={(event) => void handleSubmit(event)}
        data-testid="onboarding-form"
        class="mt-6 space-y-6 rounded-xl border border-slate-800 bg-slate-950/60 p-5 sm:p-6"
      >
        <ProfileFormFields
          idPrefix="onboarding"
          displayName={displayName()}
          onDisplayNameChange={handleDisplayNameChange}
          displayNameError={displayNameError()}
          pronouns={pronouns()}
          onPronounsChange={setPronouns}
          pronounPresets={props.pronounPresets}
          presetsLoading={props.presetsLoading}
          background={background()}
          onBackgroundChange={setBackground}
          disabled={submitting() || props.loggingOut}
        />

        <div class="flex flex-wrap items-center justify-between gap-4 border-t border-slate-800 pt-5">
          <p class="text-xs text-slate-400">Signed in as {props.user.primaryEmail}</p>
          <button
            type="submit"
            data-testid="complete-onboarding-button"
            disabled={submitting() || props.loggingOut}
            class="inline-flex items-center rounded-xl border border-sky-300/40 bg-sky-400 px-5 py-2.5 text-sm font-semibold text-slate-950 shadow-lg shadow-sky-950/50 transition hover:bg-sky-300 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-sky-300 disabled:cursor-not-allowed disabled:opacity-60"
          >
            {submitting() ? "Saving profile..." : "Complete setup"}
          </button>
        </div>
      </form>
    </section>
  );
}
