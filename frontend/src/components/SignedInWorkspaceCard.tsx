import { createSignal, Show } from "solid-js";
import type { AuthenticatedUser, StudioRegistrationPolicy } from "../api/authClient.ts";
import type { Profile, ProfileUpdateRequest, PronounPreset } from "../api/profileClient.ts";
import type { CreateStudioRequest, Studio } from "../api/studioClient.ts";
import type { CreateStudioActionOutcome } from "../state/studioSessionActions.ts";
import {
  StudioAdminRequestsPanel,
  type StudioAdminRequestsPanelProps,
} from "../studios/StudioAdminRequestsPanel.tsx";
import {
  StudioRequestSection,
  type StudioRequestSectionProps,
} from "../studios/StudioRequestSection.tsx";
import {
  PendingStudioInviteBanner,
  type PendingStudioInviteBannerProps,
} from "./PendingStudioInviteBanner.tsx";
import {
  buildProfileUpdateRequest,
  PROFILE_UPDATE_MASK,
  type ProfileActionOutcome,
  ProfileFormFields,
  validateProfileDisplayName,
} from "./ProfileFormFields.tsx";
import { StudioInvitesSection, type StudioInvitesSectionProps } from "./StudioInvitesSection.tsx";
import { StudiosSection } from "./StudiosSection.tsx";

export type WorkspaceRequesterStudioRequestsProps = Omit<
  StudioRequestSectionProps,
  "user" | "studioRegistration" | "usableInviteToken" | "loggingOut"
>;

export interface SignedInWorkspaceCardProps {
  readonly user: AuthenticatedUser;
  readonly studioRegistration: StudioRegistrationPolicy;
  readonly profile: Profile | null;
  readonly profileLoading: boolean;
  readonly profileError: string | null;
  readonly pronounPresets: readonly PronounPreset[];
  readonly presetsLoading: boolean;
  readonly studios: readonly Studio[];
  readonly studiosLoading: boolean;
  readonly studiosError: string | null;
  readonly loggingOut: boolean;
  readonly logoutError: string | null;
  readonly pendingInvite?: PendingStudioInviteBannerProps | null;
  readonly usableInviteToken?: string | null;
  readonly myStudioRequests?: WorkspaceRequesterStudioRequestsProps | null;
  readonly adminInvites?: Omit<StudioInvitesSectionProps, "loggingOut"> | null;
  readonly adminStudioRequests?: Omit<StudioAdminRequestsPanelProps, "loggingOut"> | null;
  readonly onLogout: () => void;
  readonly onRetryProfile: () => void;
  readonly onEnsurePronounPresets: () => void;
  readonly onSaveProfile: (
    payload: ProfileUpdateRequest,
    updateMask: string,
  ) => Promise<ProfileActionOutcome>;
  readonly onRetryStudios: () => void;
  readonly onCreateStudio: (payload: CreateStudioRequest) => Promise<CreateStudioActionOutcome>;
}

export function extractInitials(displayName: string): string {
  const words = displayName.trim().split(/\s+/).filter(Boolean);
  const first = words[0];
  if (first === undefined) {
    return "U";
  }
  const last = words.length > 1 ? words[words.length - 1] : undefined;
  return last !== undefined
    ? `${first.charAt(0)}${last.charAt(0)}`.toUpperCase()
    : first.charAt(0).toUpperCase();
}

export function SignedInWorkspaceCard(props: SignedInWorkspaceCardProps) {
  const [editing, setEditing] = createSignal(false);
  const [displayName, setDisplayName] = createSignal("");
  const [pronouns, setPronouns] = createSignal("");
  const [background, setBackground] = createSignal("");
  const [displayNameError, setDisplayNameError] = createSignal<string | null>(null);
  const [saveError, setSaveError] = createSignal<string | null>(null);
  const [saving, setSaving] = createSignal(false);
  let saveInFlight = false;

  const activeDisplayName = () => props.profile?.displayName ?? props.user.displayName;
  const editProfileDisabled = (): boolean =>
    props.loggingOut ||
    props.profile === null ||
    props.profileLoading ||
    props.profileError !== null;

  const openEditMode = (): void => {
    const currentProfile = props.profile;
    if (
      props.loggingOut ||
      currentProfile === null ||
      props.profileLoading ||
      props.profileError !== null
    ) {
      return;
    }
    setDisplayName(currentProfile.displayName);
    setPronouns(currentProfile.pronouns ?? "");
    setBackground(currentProfile.background ?? "");
    setDisplayNameError(null);
    setSaveError(null);
    setEditing(true);
    props.onEnsurePronounPresets();
  };

  const cancelEditMode = (): void => {
    setEditing(false);
    setDisplayNameError(null);
    setSaveError(null);
  };

  const handleDisplayNameChange = (value: string): void => {
    setDisplayName(value);
    if (displayNameError() !== null) {
      setDisplayNameError(validateProfileDisplayName(value));
    }
  };

  const handleSave = async (event: SubmitEvent): Promise<void> => {
    event.preventDefault();
    if (saveInFlight || props.loggingOut) {
      return;
    }

    const validationError = validateProfileDisplayName(displayName());
    if (validationError !== null) {
      setDisplayNameError(validationError);
      return;
    }

    saveInFlight = true;
    setDisplayNameError(null);
    setSaveError(null);
    setSaving(true);

    const payload = buildProfileUpdateRequest(displayName(), pronouns(), background());
    const outcome = await props.onSaveProfile(payload, PROFILE_UPDATE_MASK);
    saveInFlight = false;
    setSaving(false);

    if (outcome.ok) {
      setEditing(false);
    } else {
      setSaveError(outcome.errorDetail ?? "Unable to save profile changes right now.");
    }
  };

  return (
    <section
      data-testid="signed-in-view"
      aria-labelledby="signed-in-heading"
      class="rounded-2xl border border-emerald-500/35 bg-gradient-to-br from-slate-900 via-slate-900 to-emerald-950/35 p-6 shadow-xl shadow-slate-950/60 sm:p-8"
    >
      <div class="flex flex-wrap items-start justify-between gap-4">
        <div>
          <div class="flex flex-wrap items-center gap-2">
            <span class="inline-flex items-center rounded-full border border-emerald-400/40 bg-emerald-500/15 px-3 py-1 text-xs font-semibold tracking-wide text-emerald-200">
              Authenticated workspace
            </span>
            <Show when={props.user.instanceAdmin}>
              <span
                data-testid="instance-admin-badge"
                class="inline-flex items-center rounded-full border border-amber-400/50 bg-amber-500/15 px-3 py-1 text-xs font-semibold tracking-wide text-amber-200"
              >
                Instance Admin
              </span>
            </Show>
          </div>
          <h2 id="signed-in-heading" class="mt-3 text-2xl font-bold tracking-tight text-white">
            Your Skein workspace
          </h2>
          <p class="mt-1 text-sm text-slate-300">
            You are signed in and ready to manage your profile, studios, and event schedules.
          </p>
        </div>

        <button
          type="button"
          data-testid="logout-button"
          disabled={props.loggingOut || saving()}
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

      <Show when={props.pendingInvite}>
        {(invite) => (
          <PendingStudioInviteBanner
            status={invite().status}
            expireTime={invite().expireTime}
            errorDetail={invite().errorDetail}
            persisted={invite().persisted}
            disabled={Boolean(invite().disabled) || props.loggingOut}
            onDismiss={invite().onDismiss}
            onSwitchAccount={invite().onSwitchAccount}
            onRetryInspect={invite().onRetryInspect}
          />
        )}
      </Show>

      <div class="mt-6 rounded-xl border border-emerald-500/25 bg-slate-950/70 p-5">
        <Show
          when={!editing()}
          fallback={
            <form
              novalidate
              onSubmit={(event) => void handleSave(event)}
              data-testid="edit-profile-form"
              class="space-y-5"
            >
              <div class="flex flex-wrap items-center justify-between gap-2 border-b border-slate-800 pb-3">
                <h3 class="text-base font-semibold text-white">Edit profile</h3>
                <span class="text-xs text-slate-400">{props.user.primaryEmail}</span>
              </div>

              <Show when={saveError()}>
                {(errorMessage) => (
                  <div
                    role="alert"
                    data-testid="edit-profile-error"
                    class="rounded-xl border border-rose-400/40 bg-rose-500/15 px-4 py-3 text-sm text-rose-200"
                  >
                    {errorMessage()}
                  </div>
                )}
              </Show>

              <ProfileFormFields
                idPrefix="workspace-profile"
                displayName={displayName()}
                onDisplayNameChange={handleDisplayNameChange}
                displayNameError={displayNameError()}
                pronouns={pronouns()}
                onPronounsChange={setPronouns}
                pronounPresets={props.pronounPresets}
                presetsLoading={props.presetsLoading}
                background={background()}
                onBackgroundChange={setBackground}
                disabled={saving() || props.loggingOut}
              />

              <div class="flex flex-wrap items-center justify-end gap-3 border-t border-slate-800 pt-4">
                <button
                  type="button"
                  data-testid="cancel-edit-profile-button"
                  disabled={saving()}
                  onClick={cancelEditMode}
                  class="rounded-xl border border-slate-700 bg-slate-900 px-4 py-2 text-sm font-medium text-slate-200 transition hover:border-slate-500 hover:text-white disabled:cursor-not-allowed disabled:opacity-60"
                >
                  Cancel
                </button>
                <button
                  type="submit"
                  data-testid="save-profile-button"
                  disabled={saving() || props.loggingOut}
                  class="rounded-xl border border-emerald-300/40 bg-emerald-400 px-5 py-2 text-sm font-semibold text-slate-950 transition hover:bg-emerald-300 disabled:cursor-not-allowed disabled:opacity-60"
                >
                  {saving() ? "Saving..." : "Save changes"}
                </button>
              </div>
            </form>
          }
        >
          <div class="flex flex-wrap items-start justify-between gap-4">
            <div class="flex min-w-0 flex-wrap items-center gap-4">
              <div
                aria-hidden="true"
                class="flex h-12 w-12 shrink-0 items-center justify-center rounded-full border border-emerald-400/40 bg-emerald-500/20 text-base font-bold text-emerald-100"
              >
                {extractInitials(activeDisplayName())}
              </div>
              <div class="min-w-0">
                <p class="text-xs font-medium uppercase tracking-wider text-emerald-300">
                  Signed in as
                </p>
                <div class="mt-0.5 flex flex-wrap items-center gap-2">
                  <p
                    data-testid="user-display-name"
                    class="truncate text-lg font-semibold text-white"
                  >
                    {activeDisplayName()}
                  </p>
                  <Show when={props.profile?.pronouns}>
                    {(pronounsText) => (
                      <span
                        data-testid="user-pronouns"
                        class="inline-flex items-center rounded-full border border-emerald-400/35 bg-emerald-500/15 px-2.5 py-0.5 text-xs font-medium text-emerald-200"
                      >
                        {pronounsText()}
                      </span>
                    )}
                  </Show>
                </div>
                <p data-testid="user-primary-email" class="truncate text-sm text-slate-300">
                  {props.user.primaryEmail}
                </p>
              </div>
            </div>

            <button
              type="button"
              data-testid="edit-profile-button"
              disabled={editProfileDisabled()}
              onClick={openEditMode}
              class="inline-flex items-center rounded-xl border border-emerald-400/40 bg-emerald-500/15 px-4 py-2 text-sm font-semibold text-emerald-100 transition hover:bg-emerald-500/25 disabled:cursor-not-allowed disabled:opacity-60"
            >
              Edit profile
            </button>
          </div>

          <Show when={props.profile?.background}>
            {(backgroundText) => (
              <div class="mt-4 border-t border-slate-800/80 pt-4">
                <p class="text-xs font-medium uppercase tracking-wider text-slate-400">
                  Background
                </p>
                <p
                  data-testid="user-background"
                  class="mt-1.5 whitespace-pre-line text-sm leading-6 text-slate-200"
                >
                  {backgroundText()}
                </p>
              </div>
            )}
          </Show>

          <Show when={props.profileLoading}>
            <p data-testid="profile-loading" class="mt-4 text-xs text-slate-400">
              Loading profile details...
            </p>
          </Show>

          <Show when={props.profileError}>
            {(errorMessage) => (
              <div class="mt-4 flex flex-wrap items-center justify-between gap-3 rounded-xl border border-amber-400/35 bg-amber-500/10 px-3.5 py-2.5 text-xs text-amber-200">
                <p role="status" data-testid="profile-error">
                  {errorMessage()}
                </p>
                <button
                  type="button"
                  data-testid="retry-profile-button"
                  disabled={props.profileLoading || props.loggingOut}
                  onClick={() => props.onRetryProfile()}
                  class="rounded-lg border border-amber-300/40 bg-amber-400/15 px-2.5 py-1 text-xs font-semibold text-amber-100 transition hover:bg-amber-400/25 disabled:cursor-not-allowed disabled:opacity-60"
                >
                  Retry
                </button>
              </div>
            )}
          </Show>
        </Show>
      </div>

      <StudiosSection
        user={props.user}
        studioRegistration={props.studioRegistration}
        usableInviteToken={props.usableInviteToken ?? null}
        studios={props.studios}
        studiosLoading={props.studiosLoading}
        studiosError={props.studiosError}
        loggingOut={props.loggingOut}
        onRetryStudios={props.onRetryStudios}
        onCreateStudio={props.onCreateStudio}
      />

      <Show when={props.myStudioRequests}>
        {(myRequests) => (
          <StudioRequestSection
            user={props.user}
            studioRegistration={props.studioRegistration}
            usableInviteToken={props.usableInviteToken ?? null}
            loggingOut={props.loggingOut}
            {...myRequests()}
          />
        )}
      </Show>

      <Show when={props.user.instanceAdmin ? props.adminStudioRequests : null}>
        {(adminRequests) => (
          <StudioAdminRequestsPanel loggingOut={props.loggingOut} {...adminRequests()} />
        )}
      </Show>

      <Show when={props.user.instanceAdmin ? props.adminInvites : null}>
        {(invites) => (
          <StudioInvitesSection
            invites={invites().invites}
            nextPageToken={invites().nextPageToken}
            invitesLoading={invites().invitesLoading}
            loadingMore={invites().loadingMore}
            invitesError={invites().invitesError}
            mintedInvite={invites().mintedInvite}
            revokingIds={invites().revokingIds}
            loggingOut={props.loggingOut}
            origin={invites().origin}
            onRetryInvites={invites().onRetryInvites}
            onLoadMoreInvites={invites().onLoadMoreInvites}
            onCreateInvite={invites().onCreateInvite}
            onRevokeInvite={invites().onRevokeInvite}
            onDismissMintedInvite={invites().onDismissMintedInvite}
          />
        )}
      </Show>

      <div
        data-testid="workspace-overview"
        class="mt-6 grid gap-4 border-t border-slate-800 pt-6 sm:grid-cols-3"
      >
        <div class="rounded-xl border border-slate-800/90 bg-slate-950/60 p-4">
          <h3 class="text-sm font-semibold text-emerald-200">Profile active</h3>
          <p class="mt-1 text-xs leading-5 text-slate-300">
            Verified account identity connected for {activeDisplayName()}.
          </p>
        </div>
        <div class="rounded-xl border border-slate-800/90 bg-slate-950/60 p-4">
          <h3 class="text-sm font-semibold text-emerald-200">Studios</h3>
          <p class="mt-1 text-xs leading-5 text-slate-300">
            Studio memberships and organizer spaces will appear here as you join them.
          </p>
        </div>
        <div class="rounded-xl border border-slate-800/90 bg-slate-950/60 p-4">
          <h3 class="text-sm font-semibold text-emerald-200">Event schedules</h3>
          <p class="mt-1 text-xs leading-5 text-slate-300">
            Upcoming larp sessions and calendar updates will sync to this workspace.
          </p>
        </div>
      </div>
    </section>
  );
}
