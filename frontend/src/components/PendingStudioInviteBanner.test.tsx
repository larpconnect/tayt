import { render } from "@solidjs/web";
import { fireEvent, getByTestId, queryByTestId } from "@testing-library/dom";
import { afterEach, describe, expect, it, vi } from "vitest";
import {
  PendingStudioInviteBanner,
  type PendingStudioInviteBannerProps,
  type PendingStudioInviteBannerStatus,
} from "./PendingStudioInviteBanner.tsx";

const disposers: Array<() => void> = [];

function mountBanner(props: PendingStudioInviteBannerProps): HTMLDivElement {
  const container = document.createElement("div");
  document.body.appendChild(container);
  const dispose = render(() => <PendingStudioInviteBanner {...props} />, container);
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

describe("PendingStudioInviteBanner", () => {
  const statusCases: ReadonlyArray<{
    readonly status: PendingStudioInviteBannerStatus;
    readonly expectedRole: "status" | "alert";
    readonly expectedBusy: string | null;
  }> = [
    { status: "pending-auth", expectedRole: "status", expectedBusy: null },
    { status: "pending-onboarding", expectedRole: "status", expectedBusy: null },
    { status: "inspecting", expectedRole: "status", expectedBusy: "true" },
    { status: "USABLE", expectedRole: "status", expectedBusy: null },
    { status: "EMAIL_MISMATCH", expectedRole: "alert", expectedBusy: null },
    { status: "EXPIRED", expectedRole: "alert", expectedBusy: null },
    { status: "ALREADY_REDEEMED", expectedRole: "alert", expectedBusy: null },
    { status: "REVOKED", expectedRole: "alert", expectedBusy: null },
    { status: "INVALID_TOKEN", expectedRole: "alert", expectedBusy: null },
    { status: "ERROR", expectedRole: "alert", expectedBusy: null },
  ];

  it("renders all 10 data-invite-status states with accurate ARIA roles, non-blank messages, and conditional controls", () => {
    for (const testCase of statusCases) {
      const onDismiss = vi.fn();
      const onSwitchAccount = vi.fn();
      const onRetryInspect = vi.fn();

      const container = mountBanner({
        status: testCase.status,
        expireTime: "2027-01-05T10:00:00Z",
        onDismiss,
        onSwitchAccount,
        onRetryInspect,
      });

      const banner = getByTestId(container, "studio-invite-banner");
      expect(banner.getAttribute("data-invite-status")).toBe(testCase.status);
      expect(banner.getAttribute("role")).toBe(testCase.expectedRole);
      expect(banner.getAttribute("aria-live")).toBe(
        testCase.expectedRole === "status" ? "polite" : null,
      );
      expect(banner.getAttribute("aria-busy")).toBe(testCase.expectedBusy);

      const message = getByTestId(container, "studio-invite-banner-message").textContent ?? "";
      expect(message.trim().length).toBeGreaterThan(0);

      if (testCase.status === "USABLE") {
        expect(getByTestId(container, "studio-invite-banner-expire-time").textContent).toContain(
          "2027-01-05T10:00:00Z",
        );
      } else {
        expect(queryByTestId(container, "studio-invite-banner-expire-time")).toBeNull();
      }

      if (testCase.status === "EMAIL_MISMATCH") {
        const switchButton = getByTestId(container, "studio-invite-switch-account-button");
        expect(switchButton.textContent).toBe("Sign out to switch account");
        fireEvent.click(switchButton);
        expect(onSwitchAccount).toHaveBeenCalledTimes(1);
      } else {
        expect(queryByTestId(container, "studio-invite-switch-account-button")).toBeNull();
      }

      if (testCase.status === "ERROR") {
        const retryButton = getByTestId(container, "studio-invite-retry-inspect-button");
        fireEvent.click(retryButton);
        expect(onRetryInspect).toHaveBeenCalledTimes(1);
      } else {
        expect(queryByTestId(container, "studio-invite-retry-inspect-button")).toBeNull();
      }

      const dismissButton = getByTestId(container, "studio-invite-dismiss-button");
      expect(dismissButton.textContent).toBe("Dismiss invite");
      fireEvent.click(dismissButton);
      expect(onDismiss).toHaveBeenCalledTimes(1);
    }
  });

  it("handles blank/missing expireTime on USABLE, custom vs fallback ERROR detail, and disabled buttons", () => {
    const usableNoExpire = mountBanner({
      status: "USABLE",
      expireTime: "   ",
      onDismiss: () => {},
    });
    expect(queryByTestId(usableNoExpire, "studio-invite-banner-expire-time")).toBeNull();

    const customError = mountBanner({
      status: "ERROR",
      errorDetail: "Invite service temporarily throttled.",
      onDismiss: () => {},
    });
    expect(getByTestId(customError, "studio-invite-banner-message").textContent).toBe(
      "Invite service temporarily throttled.",
    );
    expect(queryByTestId(customError, "studio-invite-retry-inspect-button")).toBeNull();

    const blankError = mountBanner({
      status: "ERROR",
      errorDetail: "   ",
      disabled: true,
      onDismiss: () => {},
      onRetryInspect: () => {},
    });
    expect(getByTestId(blankError, "studio-invite-banner-message").textContent).toContain(
      "Unable to check your studio invitation link",
    );
    expect(
      (getByTestId(blankError, "studio-invite-retry-inspect-button") as HTMLButtonElement).disabled,
    ).toBe(true);
    expect(
      (getByTestId(blankError, "studio-invite-dismiss-button") as HTMLButtonElement).disabled,
    ).toBe(true);
  });

  it("renders accessible storage-unavailable warning when persisted is false on pending-auth and pending-onboarding only", () => {
    const authWarning = mountBanner({
      status: "pending-auth",
      persisted: false,
      onDismiss: () => {},
    });
    const authBanner = getByTestId(authWarning, "studio-invite-banner");
    expect(authBanner.getAttribute("role")).toBe("alert");
    expect(authBanner.getAttribute("aria-live")).toBeNull();
    expect(getByTestId(authWarning, "studio-invite-storage-warning").textContent).toContain(
      "session storage",
    );

    const onboardingWarning = mountBanner({
      status: "pending-onboarding",
      persisted: false,
      onDismiss: () => {},
    });
    const onboardingBanner = getByTestId(onboardingWarning, "studio-invite-banner");
    expect(onboardingBanner.getAttribute("role")).toBe("alert");
    expect(onboardingBanner.getAttribute("aria-live")).toBeNull();
    expect(
      getByTestId(onboardingWarning, "studio-invite-banner-message").textContent,
    ).not.toContain("is saved");
    expect(getByTestId(onboardingWarning, "studio-invite-storage-warning").textContent).toContain(
      "re-open the invite link after signing in",
    );

    const authPersisted = mountBanner({
      status: "pending-auth",
      persisted: true,
      onDismiss: () => {},
    });
    expect(queryByTestId(authPersisted, "studio-invite-storage-warning")).toBeNull();

    const usableUnpersisted = mountBanner({
      status: "USABLE",
      expireTime: "2027-01-05T10:00:00Z",
      persisted: false,
      onDismiss: () => {},
    });
    expect(queryByTestId(usableUnpersisted, "studio-invite-storage-warning")).toBeNull();
    expect(getByTestId(usableUnpersisted, "studio-invite-banner").getAttribute("role")).toBe(
      "status",
    );
  });
});
