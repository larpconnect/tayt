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
import type { CompleteOnboardingRequest } from "../api/profileClient.ts";
import { OnboardingCard } from "./OnboardingCard.tsx";
import type { PendingStudioInviteBannerProps } from "./PendingStudioInviteBanner.tsx";
import type { ProfileActionOutcome } from "./ProfileFormFields.tsx";

const disposers: Array<() => void> = [];

const SAMPLE_USER = {
  id: "550e8400-e29b-41d4-a716-446655440000",
  displayName: "Alice Vane",
  primaryEmail: "alice@example.org",
  onboardingCompleted: false,
  instanceAdmin: false,
};

const SAMPLE_PRESETS = [
  { name: "pronounPresets/01950000-0000-7000-8000-000000000001", displayName: "he/him" },
  { name: "pronounPresets/01950000-0000-7000-8000-000000000004", displayName: "she/they" },
];

function mountOnboarding(options?: {
  readonly presetsLoading?: boolean;
  readonly loggingOut?: boolean;
  readonly logoutError?: string | null;
  readonly pendingInvite?: PendingStudioInviteBannerProps | null;
  readonly onLogout?: () => void;
  readonly onCompleteOnboarding?: (
    payload: CompleteOnboardingRequest,
  ) => Promise<ProfileActionOutcome>;
}): HTMLDivElement {
  const container = document.createElement("div");
  document.body.appendChild(container);
  const dispose = render(
    () => (
      <OnboardingCard
        user={SAMPLE_USER}
        pronounPresets={options?.presetsLoading ? [] : SAMPLE_PRESETS}
        presetsLoading={options?.presetsLoading ?? false}
        loggingOut={options?.loggingOut ?? false}
        logoutError={options?.logoutError ?? null}
        pendingInvite={options?.pendingInvite ?? null}
        onLogout={options?.onLogout ?? (() => {})}
        onCompleteOnboarding={
          options?.onCompleteOnboarding ?? (async () => ({ ok: true, errorDetail: null }))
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

describe("OnboardingCard", () => {
  it("pre-fills display name, supports chip selection and multi-line background, and submits onboarding", async () => {
    const onCompleteOnboarding = vi.fn<
      (payload: CompleteOnboardingRequest) => Promise<ProfileActionOutcome>
    >(async () => ({ ok: true, errorDetail: null }));
    const onLogout = vi.fn();

    const container = mountOnboarding({ onCompleteOnboarding, onLogout });

    expect(getByTestId(container, "onboarding-view").textContent).toContain(
      "Finish setting up your Skein profile",
    );
    const displayNameInput = getByTestId(
      container,
      "profile-display-name-input",
    ) as HTMLInputElement;
    expect(displayNameInput.value).toBe("Alice Vane");

    const chips = getAllByTestId(container, "pronoun-preset-chip");
    fireEvent.click(chips[1] as HTMLButtonElement);
    flush();
    expect((getByTestId(container, "profile-pronouns-input") as HTMLInputElement).value).toBe(
      "she/they",
    );

    const backgroundInput = getByTestId(
      container,
      "profile-background-input",
    ) as HTMLTextAreaElement;
    fireEvent.input(backgroundInput, { target: { value: "Parlor & Nordic larp.\nHappy to NPC." } });
    flush();

    fireEvent.submit(getByTestId(container, "onboarding-form"));
    flush();

    await waitFor(() => {
      expect(onCompleteOnboarding).toHaveBeenCalledWith({
        profile: {
          displayName: "Alice Vane",
          pronouns: "she/they",
          background: "Parlor & Nordic larp.\nHappy to NPC.",
        },
      });
    });

    fireEvent.click(getByTestId(container, "logout-button"));
    expect(onLogout).toHaveBeenCalledTimes(0);
  });

  it("validates blank display name, clears error on edit, omits blank optional fields, and displays server errors", async () => {
    let attempts = 0;
    const onCompleteOnboarding = vi.fn<
      (payload: CompleteOnboardingRequest) => Promise<ProfileActionOutcome>
    >(async () => {
      attempts += 1;
      if (attempts === 1) {
        return { ok: false, errorDetail: "Display name contains disallowed characters." };
      }
      return { ok: false, errorDetail: null };
    });

    const container = mountOnboarding({ onCompleteOnboarding });
    const displayNameInput = getByTestId(
      container,
      "profile-display-name-input",
    ) as HTMLInputElement;

    fireEvent.input(displayNameInput, { target: { value: "   " } });
    flush();
    fireEvent.submit(getByTestId(container, "onboarding-form"));
    flush();

    expect(getByTestId(container, "profile-display-name-error").textContent).toBe(
      "Display name is required.",
    );
    expect(onCompleteOnboarding).not.toHaveBeenCalled();

    fireEvent.input(displayNameInput, { target: { value: "Rowan Vale" } });
    flush();
    expect(queryByTestId(container, "profile-display-name-error")).toBeNull();

    fireEvent.submit(getByTestId(container, "onboarding-form"));
    await waitFor(() => {
      expect(getByTestId(container, "onboarding-error").textContent).toBe(
        "Display name contains disallowed characters.",
      );
    });
    expect(onCompleteOnboarding).toHaveBeenCalledWith({
      profile: { displayName: "Rowan Vale" },
    });

    fireEvent.submit(getByTestId(container, "onboarding-form"));
    await waitFor(() => {
      expect(getByTestId(container, "onboarding-error").textContent).toBe(
        "Unable to complete onboarding right now.",
      );
    });
  });

  it("ignores duplicate submits while in-flight and renders logout error / signing-out state", async () => {
    let resolveSubmit: ((outcome: ProfileActionOutcome) => void) | undefined;
    const onCompleteOnboarding = vi.fn<
      (payload: CompleteOnboardingRequest) => Promise<ProfileActionOutcome>
    >(
      () =>
        new Promise<ProfileActionOutcome>((resolve) => {
          resolveSubmit = resolve;
        }),
    );
    const onLogout = vi.fn();
    const container1 = mountOnboarding({ onCompleteOnboarding, onLogout });

    fireEvent.submit(getByTestId(container1, "onboarding-form"));
    fireEvent.submit(getByTestId(container1, "onboarding-form"));
    flush();
    expect(onCompleteOnboarding).toHaveBeenCalledTimes(1);
    expect(getByTestId(container1, "complete-onboarding-button").textContent).toBe(
      "Saving profile...",
    );

    resolveSubmit?.({ ok: false, errorDetail: "Try again" });
    await waitFor(() => {
      expect(getByTestId(container1, "onboarding-error").textContent).toBe("Try again");
    });

    fireEvent.click(getByTestId(container1, "logout-button"));
    expect(onLogout).toHaveBeenCalledTimes(1);

    const container2 = mountOnboarding({
      loggingOut: true,
      logoutError: "Cross-site logout rejected.",
    });
    const logoutButton = getByTestId(container2, "logout-button") as HTMLButtonElement;
    expect(logoutButton.disabled).toBe(true);
    expect(logoutButton.textContent).toBe("Signing out...");
    expect(getByTestId(container2, "logout-error").textContent).toBe("Cross-site logout rejected.");
    fireEvent.submit(getByTestId(container2, "onboarding-form"));
  });

  it("renders PendingStudioInviteBanner during onboarding and disables Dismiss while logging out", () => {
    const onDismiss = vi.fn();
    const activeContainer = mountOnboarding({
      pendingInvite: {
        status: "pending-onboarding",
        onDismiss,
      },
    });
    expect(
      getByTestId(activeContainer, "studio-invite-banner").getAttribute("data-invite-status"),
    ).toBe("pending-onboarding");
    fireEvent.click(getByTestId(activeContainer, "studio-invite-dismiss-button"));
    expect(onDismiss).toHaveBeenCalledTimes(1);

    const loggingOutContainer = mountOnboarding({
      loggingOut: true,
      pendingInvite: {
        status: "pending-onboarding",
        onDismiss,
      },
    });
    expect(
      (getByTestId(loggingOutContainer, "studio-invite-dismiss-button") as HTMLButtonElement)
        .disabled,
    ).toBe(true);
  });
});
