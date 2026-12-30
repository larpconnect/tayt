import { render } from "@solidjs/web";
import { fireEvent, getByTestId, queryByTestId } from "@testing-library/dom";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { PendingStudioInviteBannerProps } from "./PendingStudioInviteBanner.tsx";
import { SignedOutWelcomeCard } from "./SignedOutWelcomeCard.tsx";

const disposers: Array<() => void> = [];

function mountCard(
  googleLoginEnabled: boolean,
  notice?: string | null,
  pendingInvite?: PendingStudioInviteBannerProps | null,
): HTMLDivElement {
  const container = document.createElement("div");
  document.body.appendChild(container);
  const dispose = render(
    () => (
      <SignedOutWelcomeCard
        googleLoginEnabled={googleLoginEnabled}
        notice={notice ?? null}
        pendingInvite={pendingInvite ?? null}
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

describe("SignedOutWelcomeCard", () => {
  it("renders welcome content and Google login link when googleLoginEnabled is true", () => {
    const container = mountCard(true);

    const view = getByTestId(container, "signed-out-view");
    expect(view.textContent).toContain("Welcome to Skein");
    expect(view.textContent).toContain("profile");
    expect(view.textContent).toContain("studios");
    expect(view.textContent).toContain("event schedules");

    const loginLink = getByTestId(container, "google-login-link") as HTMLAnchorElement;
    expect(loginLink.tagName).toBe("A");
    expect(loginLink.getAttribute("href")).toBe("/api/auth/login/google");
    expect(loginLink.textContent).toContain("Sign in with Google");

    expect(queryByTestId(container, "google-login-disabled-notice")).toBeNull();
    expect(queryByTestId(container, "signed-out-notice")).toBeNull();
    expect(queryByTestId(container, "logout-button")).toBeNull();
    expect(queryByTestId(container, "signed-in-view")).toBeNull();
  });

  it("omits Google login link and shows configuration notice when googleLoginEnabled is false", () => {
    const container = mountCard(false);

    expect(getByTestId(container, "signed-out-view")).not.toBeNull();
    expect(queryByTestId(container, "google-login-link")).toBeNull();
    const disabledNotice = getByTestId(container, "google-login-disabled-notice");
    expect(disabledNotice.textContent).toContain("Google sign-in is not currently configured");
  });

  it("renders optional status notice when provided", () => {
    const container = mountCard(false, "Service health is currently degraded.");

    const notice = getByTestId(container, "signed-out-notice");
    expect(notice.getAttribute("role")).toBe("status");
    expect(notice.textContent).toBe("Service health is currently degraded.");
    expect(queryByTestId(container, "studio-invite-banner")).toBeNull();
  });

  it("renders PendingStudioInviteBanner when pendingInvite is provided", () => {
    const onDismiss = vi.fn();
    const container = mountCard(true, null, {
      status: "pending-auth",
      onDismiss,
    });

    const banner = getByTestId(container, "studio-invite-banner");
    expect(banner.getAttribute("data-invite-status")).toBe("pending-auth");
    fireEvent.click(getByTestId(container, "studio-invite-dismiss-button"));
    expect(onDismiss).toHaveBeenCalledTimes(1);
  });
});
