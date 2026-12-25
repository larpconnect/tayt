import { render } from "@solidjs/web";
import { fireEvent, getByTestId, queryByTestId } from "@testing-library/dom";
import { afterEach, describe, expect, it, vi } from "vitest";
import { extractInitials, SignedInWorkspaceCard } from "./SignedInWorkspaceCard.tsx";

const disposers: Array<() => void> = [];

const SAMPLE_USER = {
  id: "550e8400-e29b-41d4-a716-446655440000",
  displayName: "Ada Lovelace",
  primaryEmail: "ada@example.com",
};

function mountWorkspace(options?: {
  readonly loggingOut?: boolean;
  readonly logoutError?: string | null;
  readonly onLogout?: () => void;
}): HTMLDivElement {
  const container = document.createElement("div");
  document.body.appendChild(container);
  const dispose = render(
    () => (
      <SignedInWorkspaceCard
        user={SAMPLE_USER}
        loggingOut={options?.loggingOut ?? false}
        logoutError={options?.logoutError ?? null}
        onLogout={options?.onLogout ?? (() => {})}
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
  it("displays authenticated user identity, workspace overview, and sign-out button without Google login prompt", () => {
    const onLogout = vi.fn();
    const container = mountWorkspace({ onLogout });

    const view = getByTestId(container, "signed-in-view");
    expect(view.textContent).toContain("Your Skein workspace");
    expect(getByTestId(container, "user-display-name").textContent).toBe("Ada Lovelace");
    expect(getByTestId(container, "user-primary-email").textContent).toBe("ada@example.com");
    expect(getByTestId(container, "workspace-overview").textContent).toContain("Studios");

    expect(queryByTestId(container, "google-login-link")).toBeNull();
    expect(queryByTestId(container, "signed-out-view")).toBeNull();
    expect(queryByTestId(container, "logout-error")).toBeNull();

    const logoutButton = getByTestId(container, "logout-button") as HTMLButtonElement;
    expect(logoutButton.disabled).toBe(false);
    expect(logoutButton.textContent).toBe("Sign out");

    fireEvent.click(logoutButton);
    expect(onLogout).toHaveBeenCalledTimes(1);
  });

  it("disables the button while signing out and renders logout errors cleanly", () => {
    const container = mountWorkspace({
      loggingOut: true,
      logoutError: "Cross-site request rejected.",
    });

    const logoutButton = getByTestId(container, "logout-button") as HTMLButtonElement;
    expect(logoutButton.disabled).toBe(true);
    expect(logoutButton.textContent).toBe("Signing out...");

    const errorAlert = getByTestId(container, "logout-error");
    expect(errorAlert.getAttribute("role")).toBe("alert");
    expect(errorAlert.textContent).toBe("Cross-site request rejected.");
  });
});
