import { render } from "@solidjs/web";
import {
  fireEvent,
  getAllByTestId,
  getByTestId,
  queryByTestId,
  waitFor,
} from "@testing-library/dom";
import { flush } from "solid-js";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { AuthenticatedUser, StudioRegistrationPolicy } from "../api/authClient.ts";
import type { Profile, ProfileUpdateRequest, PronounPreset } from "../api/profileClient.ts";
import type { CreateStudioRequest, Studio } from "../api/studioClient.ts";
import type { CreateStudioActionOutcome } from "../state/studioSessionActions.ts";
import type { PendingStudioInviteBannerProps } from "./PendingStudioInviteBanner.tsx";
import type { ProfileActionOutcome } from "./ProfileFormFields.tsx";
import { extractInitials, SignedInWorkspaceCard } from "./SignedInWorkspaceCard.tsx";
import type { StudioInvitesSectionProps } from "./StudioInvitesSection.tsx";

const disposers: Array<() => void> = [];

const SAMPLE_USER: AuthenticatedUser = {
  id: "550e8400-e29b-41d4-a716-446655440000",
  displayName: "Ada Lovelace",
  primaryEmail: "ada@example.com",
  onboardingCompleted: true,
  instanceAdmin: false,
};

const SAMPLE_POLICY: StudioRegistrationPolicy = {
  mode: "SELF_SERVE",
  maxOwnedStudiosPerUser: 3,
  ownedStudioCount: 0,
  canCreateStudio: true,
  maxOpenRequestsPerUser: 1,
  openRequestCount: 0,
  canRequestStudio: false,
};

const SAMPLE_PROFILE: Profile = {
  name: "users/550e8400-e29b-41d4-a716-446655440000/profile",
  displayName: "Ada Lovelace",
  pronouns: "she/her",
  background: "Parlor larp player.\n<b>Not HTML</b>",
  updateTime: "2026-12-26T20:00:00Z",
};

const SAMPLE_PRESETS: readonly PronounPreset[] = [
  { name: "pronounPresets/01950000-0000-7000-8000-000000000001", displayName: "he/him" },
  { name: "pronounPresets/01950000-0000-7000-8000-000000000002", displayName: "she/her" },
  { name: "pronounPresets/01950000-0000-7000-8000-000000000003", displayName: "they/them" },
];

function mountWorkspace(options?: {
  readonly user?: AuthenticatedUser;
  readonly studioRegistration?: StudioRegistrationPolicy;
  readonly profile?: Profile | null;
  readonly profileLoading?: boolean;
  readonly profileError?: string | null;
  readonly pronounPresets?: readonly PronounPreset[];
  readonly presetsLoading?: boolean;
  readonly studios?: readonly Studio[];
  readonly studiosLoading?: boolean;
  readonly studiosError?: string | null;
  readonly loggingOut?: boolean;
  readonly logoutError?: string | null;
  readonly pendingInvite?: PendingStudioInviteBannerProps | null;
  readonly usableInviteToken?: string | null;
  readonly adminInvites?: Omit<StudioInvitesSectionProps, "loggingOut"> | null;
  readonly onLogout?: () => void;
  readonly onRetryProfile?: () => void;
  readonly onEnsurePronounPresets?: () => void;
  readonly onSaveProfile?: (
    payload: ProfileUpdateRequest,
    updateMask: string,
  ) => Promise<ProfileActionOutcome>;
  readonly onRetryStudios?: () => void;
  readonly onCreateStudio?: (payload: CreateStudioRequest) => Promise<CreateStudioActionOutcome>;
}): HTMLDivElement {
  const container = document.createElement("div");
  document.body.appendChild(container);
  const dispose = render(
    () => (
      <SignedInWorkspaceCard
        user={options?.user ?? SAMPLE_USER}
        studioRegistration={options?.studioRegistration ?? SAMPLE_POLICY}
        profile={options?.profile ?? null}
        profileLoading={options?.profileLoading ?? false}
        profileError={options?.profileError ?? null}
        pronounPresets={options?.pronounPresets ?? SAMPLE_PRESETS}
        presetsLoading={options?.presetsLoading ?? false}
        studios={options?.studios ?? []}
        studiosLoading={options?.studiosLoading ?? false}
        studiosError={options?.studiosError ?? null}
        loggingOut={options?.loggingOut ?? false}
        logoutError={options?.logoutError ?? null}
        pendingInvite={options?.pendingInvite ?? null}
        usableInviteToken={options?.usableInviteToken ?? null}
        adminInvites={options?.adminInvites ?? null}
        onLogout={options?.onLogout ?? (() => {})}
        onRetryProfile={options?.onRetryProfile ?? (() => {})}
        onEnsurePronounPresets={options?.onEnsurePronounPresets ?? (() => {})}
        onSaveProfile={options?.onSaveProfile ?? (async () => ({ ok: true, errorDetail: null }))}
        onRetryStudios={options?.onRetryStudios ?? (() => {})}
        onCreateStudio={
          options?.onCreateStudio ??
          (async () => ({
            ok: false,
            studio: null,
            errorDetail: "Not stubbed",
          }))
        }
      />
    ),
    container,
  );
  disposers.push(() => {
    dispose();
    container.remove();
  });
  return container;
}

afterEach(() => {
  while (disposers.length > 0) {
    disposers.pop()?.();
  }
});

describe("extractInitials", () => {
  it("extracts initials for multi-word, single-word, and blank display names", () => {
    expect(extractInitials("Ada Lovelace")).toBe("AL");
    expect(extractInitials("Ada Augusta King Lovelace")).toBe("AL");
    expect(extractInitials("Cher")).toBe("C");
    expect(extractInitials("   ")).toBe("U");
  });
});

describe("SignedInWorkspaceCard", () => {
  it("displays authenticated user identity, optional pronouns, plain-text multi-line background, studios section, and sign-out button", () => {
    const onLogout = vi.fn();
    const container = mountWorkspace({ profile: SAMPLE_PROFILE, onLogout });

    const view = getByTestId(container, "signed-in-view");
    expect(view.textContent).toContain("Your Skein workspace");
    expect(queryByTestId(container, "instance-admin-badge")).toBeNull();
    expect(getByTestId(container, "user-display-name").textContent).toBe("Ada Lovelace");
    expect(getByTestId(container, "user-primary-email").textContent).toBe("ada@example.com");
    expect(getByTestId(container, "user-pronouns").textContent).toBe("she/her");

    const backgroundEl = getByTestId(container, "user-background");
    expect(backgroundEl.className).toContain("whitespace-pre-line");
    expect(backgroundEl.textContent).toBe("Parlor larp player.\n<b>Not HTML</b>");
    expect(backgroundEl.querySelector("b")).toBeNull();

    expect(getByTestId(container, "studios-section")).not.toBeNull();
    expect(getByTestId(container, "workspace-overview").textContent).toContain("Studios");
    expect(queryByTestId(container, "google-login-link")).toBeNull();
    expect(queryByTestId(container, "signed-out-view")).toBeNull();
    expect(queryByTestId(container, "logout-error")).toBeNull();
    expect(queryByTestId(container, "retry-profile-button")).toBeNull();

    const logoutButton = getByTestId(container, "logout-button") as HTMLButtonElement;
    expect(logoutButton.disabled).toBe(false);
    expect(logoutButton.textContent).toBe("Sign out");

    fireEvent.click(logoutButton);
    expect(onLogout).toHaveBeenCalledTimes(1);
  });

  it("displays the Instance Admin badge when user.instanceAdmin is true", () => {
    const container = mountWorkspace({
      user: { ...SAMPLE_USER, instanceAdmin: true },
      studioRegistration: {
        mode: "ADMIN_ONLY",
        maxOwnedStudiosPerUser: 3,
        ownedStudioCount: 0,
        canCreateStudio: true,
        maxOpenRequestsPerUser: 1,
        openRequestCount: 0,
        canRequestStudio: false,
      },
      profile: SAMPLE_PROFILE,
    });

    expect(getByTestId(container, "instance-admin-badge").textContent).toBe("Instance Admin");
  });

  it("disables Edit profile when profile is null, loading, or errored, guards openEditMode, and wires Retry button", () => {
    const onEnsurePronounPresets = vi.fn();
    const onRetryProfile = vi.fn();

    // Case 1: profile === null (not yet hydrated), even if profileLoading is false.
    const unloadedContainer = mountWorkspace({
      profile: null,
      profileLoading: false,
      onEnsurePronounPresets,
    });
    const unloadedEditButton = getByTestId(
      unloadedContainer,
      "edit-profile-button",
    ) as HTMLButtonElement;
    expect(unloadedEditButton.disabled).toBe(true);
    // Force-enable in DOM to verify openEditMode JS guard still blocks opening with null profile.
    unloadedEditButton.disabled = false;
    fireEvent.click(unloadedEditButton);
    flush();
    expect(queryByTestId(unloadedContainer, "edit-profile-form")).toBeNull();
    expect(onEnsurePronounPresets).not.toHaveBeenCalled();

    // Case 2: profileLoading === true (even if a stale profile object existed).
    const loadingContainer = mountWorkspace({
      profile: SAMPLE_PROFILE,
      profileLoading: true,
      onEnsurePronounPresets,
    });
    const loadingEditButton = getByTestId(
      loadingContainer,
      "edit-profile-button",
    ) as HTMLButtonElement;
    expect(loadingEditButton.disabled).toBe(true);
    loadingEditButton.disabled = false;
    fireEvent.click(loadingEditButton);
    flush();
    expect(queryByTestId(loadingContainer, "edit-profile-form")).toBeNull();

    // Case 3: profileError !== null renders accessible Retry button and disables Edit profile.
    const errorContainer = mountWorkspace({
      profile: null,
      profileLoading: false,
      profileError: "Profile service temporarily unavailable.",
      onRetryProfile,
      onEnsurePronounPresets,
    });

    expect(getByTestId(errorContainer, "user-display-name").textContent).toBe("Ada Lovelace");
    expect(getByTestId(errorContainer, "user-primary-email").textContent).toBe("ada@example.com");
    expect(queryByTestId(errorContainer, "user-pronouns")).toBeNull();
    expect(queryByTestId(errorContainer, "user-background")).toBeNull();
    expect(getByTestId(errorContainer, "profile-error").textContent).toBe(
      "Profile service temporarily unavailable.",
    );
    expect((getByTestId(errorContainer, "edit-profile-button") as HTMLButtonElement).disabled).toBe(
      true,
    );

    const retryButton = getByTestId(errorContainer, "retry-profile-button") as HTMLButtonElement;
    expect(retryButton.disabled).toBe(false);
    expect(retryButton.textContent).toBe("Retry");
    fireEvent.click(retryButton);
    expect(onRetryProfile).toHaveBeenCalledTimes(1);
  });

  it("supports inline Edit profile, chip selection, clearing optional fields, cancel, and error recovery", async () => {
    const onEnsurePronounPresets = vi.fn();
    let saveAttempts = 0;
    const onSaveProfile = vi.fn<
      (payload: ProfileUpdateRequest, updateMask: string) => Promise<ProfileActionOutcome>
    >(async () => {
      saveAttempts += 1;
      if (saveAttempts === 1) {
        return { ok: false, errorDetail: "Background contains disallowed characters." };
      }
      if (saveAttempts === 2) {
        return { ok: false, errorDetail: null };
      }
      return { ok: true, errorDetail: null };
    });

    const container = mountWorkspace({
      profile: SAMPLE_PROFILE,
      onEnsurePronounPresets,
      onSaveProfile,
    });

    fireEvent.click(getByTestId(container, "edit-profile-button"));
    flush();
    expect(onEnsurePronounPresets).toHaveBeenCalledTimes(1);
    expect(getByTestId(container, "edit-profile-form")).not.toBeNull();

    const displayNameInput = getByTestId(
      container,
      "profile-display-name-input",
    ) as HTMLInputElement;
    expect(displayNameInput.value).toBe("Ada Lovelace");
    expect((getByTestId(container, "profile-pronouns-input") as HTMLInputElement).value).toBe(
      "she/her",
    );

    // Cancel closes edit mode cleanly.
    fireEvent.click(getByTestId(container, "cancel-edit-profile-button"));
    flush();
    expect(queryByTestId(container, "edit-profile-form")).toBeNull();

    // Re-open, test blank validation, then save failure, then clear optional fields and save.
    fireEvent.click(getByTestId(container, "edit-profile-button"));
    flush();
    const reopenedDisplayName = getByTestId(
      container,
      "profile-display-name-input",
    ) as HTMLInputElement;
    fireEvent.input(reopenedDisplayName, { target: { value: "   " } });
    flush();
    fireEvent.submit(getByTestId(container, "edit-profile-form"));
    flush();
    expect(getByTestId(container, "profile-display-name-error").textContent).toBe(
      "Display name is required.",
    );
    expect(onSaveProfile).not.toHaveBeenCalled();

    fireEvent.input(reopenedDisplayName, { target: { value: "Ada Byron" } });
    flush();
    expect(queryByTestId(container, "profile-display-name-error")).toBeNull();

    const chips = getAllByTestId(container, "pronoun-preset-chip");
    fireEvent.click(chips[2] as HTMLButtonElement);
    flush();
    expect((getByTestId(container, "profile-pronouns-input") as HTMLInputElement).value).toBe(
      "they/them",
    );

    fireEvent.submit(getByTestId(container, "edit-profile-form"));
    await waitFor(() => {
      expect(getByTestId(container, "edit-profile-error").textContent).toBe(
        "Background contains disallowed characters.",
      );
    });

    fireEvent.submit(getByTestId(container, "edit-profile-form"));
    await waitFor(() => {
      expect(getByTestId(container, "edit-profile-error").textContent).toBe(
        "Unable to save profile changes right now.",
      );
    });

    // Clear pronouns & background and save successfully.
    fireEvent.input(getByTestId(container, "profile-pronouns-input"), { target: { value: "" } });
    fireEvent.input(getByTestId(container, "profile-background-input"), {
      target: { value: "   " },
    });
    flush();
    fireEvent.submit(getByTestId(container, "edit-profile-form"));

    await waitFor(() => {
      expect(queryByTestId(container, "edit-profile-form")).toBeNull();
    });
    expect(onSaveProfile).toHaveBeenLastCalledWith(
      { displayName: "Ada Byron" },
      "displayName,pronouns,background",
    );
  });

  it("initializes optional inputs to empty string when editing a minimal profile and disables buttons while signing out", async () => {
    let resolveSave: ((outcome: ProfileActionOutcome) => void) | undefined;
    const onSaveProfile = vi.fn<
      (payload: ProfileUpdateRequest, updateMask: string) => Promise<ProfileActionOutcome>
    >(
      () =>
        new Promise<ProfileActionOutcome>((resolve) => {
          resolveSave = resolve;
        }),
    );

    const minimalProfile: Profile = {
      name: SAMPLE_PROFILE.name,
      displayName: "Ada Lovelace",
      updateTime: SAMPLE_PROFILE.updateTime,
    };
    const container1 = mountWorkspace({ profile: minimalProfile, onSaveProfile });
    fireEvent.click(getByTestId(container1, "edit-profile-button"));
    flush();
    expect((getByTestId(container1, "profile-pronouns-input") as HTMLInputElement).value).toBe("");
    expect((getByTestId(container1, "profile-background-input") as HTMLTextAreaElement).value).toBe(
      "",
    );
    fireEvent.submit(getByTestId(container1, "edit-profile-form"));
    fireEvent.submit(getByTestId(container1, "edit-profile-form"));
    flush();
    expect(onSaveProfile).toHaveBeenCalledTimes(1);
    expect(getByTestId(container1, "save-profile-button").textContent).toBe("Saving...");

    resolveSave?.({ ok: true, errorDetail: null });
    await waitFor(() => {
      expect(queryByTestId(container1, "edit-profile-form")).toBeNull();
    });

    const container2 = mountWorkspace({
      profile: SAMPLE_PROFILE,
      loggingOut: true,
      logoutError: "Cross-site request rejected.",
    });

    const logoutButton = getByTestId(container2, "logout-button") as HTMLButtonElement;
    expect(logoutButton.disabled).toBe(true);
    expect(logoutButton.textContent).toBe("Signing out...");
    expect((getByTestId(container2, "edit-profile-button") as HTMLButtonElement).disabled).toBe(
      true,
    );

    const errorAlert = getByTestId(container2, "logout-error");
    expect(errorAlert.getAttribute("role")).toBe("alert");
    expect(errorAlert.textContent).toBe("Cross-site request rejected.");
  });

  it("renders StudioInvitesSection only for Instance Admins and wires PendingStudioInviteBanner + usableInviteToken", () => {
    const adminInvitesProp: Omit<StudioInvitesSectionProps, "loggingOut"> = {
      invites: [],
      nextPageToken: "",
      invitesLoading: false,
      loadingMore: false,
      invitesError: null,
      mintedInvite: null,
      revokingIds: [],
      onRetryInvites: () => {},
      onLoadMoreInvites: () => {},
      onCreateInvite: async () => ({ ok: false, data: null, errorDetail: null }),
      onRevokeInvite: async () => ({ ok: false, errorDetail: null }),
      onDismissMintedInvite: () => {},
    };

    const regularContainer = mountWorkspace({
      user: SAMPLE_USER,
      studioRegistration: {
        mode: "INVITE_ONLY",
        maxOwnedStudiosPerUser: 3,
        ownedStudioCount: 0,
        canCreateStudio: false,
        maxOpenRequestsPerUser: 1,
        openRequestCount: 0,
        canRequestStudio: false,
      },
      profile: SAMPLE_PROFILE,
      pendingInvite: {
        status: "USABLE",
        expireTime: "2027-01-05T12:00:00Z",
        onDismiss: () => {},
      },
      usableInviteToken: "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijk012345",
      adminInvites: adminInvitesProp,
    });
    expect(queryByTestId(regularContainer, "studio-invites-section")).toBeNull();
    expect(
      getByTestId(regularContainer, "studio-invite-banner").getAttribute("data-invite-status"),
    ).toBe("USABLE");
    expect(getByTestId(regularContainer, "create-studio-toggle")).not.toBeNull();

    const adminContainer = mountWorkspace({
      user: { ...SAMPLE_USER, instanceAdmin: true },
      profile: SAMPLE_PROFILE,
      adminInvites: adminInvitesProp,
    });
    expect(getByTestId(adminContainer, "studio-invites-section")).not.toBeNull();
  });
});
