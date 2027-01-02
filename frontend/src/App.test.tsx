import { render } from "@solidjs/web";
import {
  fireEvent,
  getAllByTestId,
  getByRole,
  getByTestId,
  queryByTestId,
  waitFor,
} from "@testing-library/dom";
import { flush } from "solid-js";
import { afterEach, describe, expect, it, vi } from "vitest";
import { App } from "./App.tsx";

const disposers: Array<() => void> = [];

const ONBOARDED_USER = {
  id: "550e8400-e29b-41d4-a716-446655440000",
  displayName: "Ada Lovelace",
  primaryEmail: "ada@example.com",
  onboardingCompleted: true,
  instanceAdmin: false,
};

const NEW_USER = {
  id: "550e8400-e29b-41d4-a716-446655440001",
  displayName: "Alice Vane",
  primaryEmail: "alice@example.org",
  onboardingCompleted: false,
  instanceAdmin: false,
};

const DEFAULT_STUDIO_POLICY = {
  mode: "ADMIN_ONLY" as const,
  maxOwnedStudiosPerUser: 3,
  ownedStudioCount: 0,
  canCreateStudio: false,
  maxOpenRequestsPerUser: 1,
  openRequestCount: 0,
  canRequestStudio: false,
};

const SEEDED_PRESETS = [
  { name: "pronounPresets/01950000-0000-7000-8000-000000000001", displayName: "he/him" },
  { name: "pronounPresets/01950000-0000-7000-8000-000000000002", displayName: "she/her" },
  { name: "pronounPresets/01950000-0000-7000-8000-000000000003", displayName: "they/them" },
  { name: "pronounPresets/01950000-0000-7000-8000-000000000004", displayName: "she/they" },
  { name: "pronounPresets/01950000-0000-7000-8000-000000000005", displayName: "he/they" },
  { name: "pronounPresets/01950000-0000-7000-8000-000000000006", displayName: "xe/xem/xyr" },
  { name: "pronounPresets/01950000-0000-7000-8000-000000000007", displayName: "ask" },
  { name: "pronounPresets/01950000-0000-7000-8000-000000000008", displayName: "any" },
];

const ONBOARDED_PROFILE = {
  name: `users/${ONBOARDED_USER.id}/profile`,
  displayName: "Ada Lovelace",
  pronouns: "she/her",
  background: "Analytical engine architect.\nNordic larp enthusiast.",
  updateTime: "2026-12-26T20:00:00Z",
};

function mountIntoContainer(fetchImpl: typeof fetch, timeoutMs?: number): HTMLDivElement {
  const container = document.createElement("div");
  document.body.appendChild(container);
  const dispose = render(
    () =>
      timeoutMs === undefined ? (
        <App fetchImpl={fetchImpl} />
      ) : (
        <App fetchImpl={fetchImpl} timeoutMs={timeoutMs} />
      ),
    container,
  );
  disposers.push(() => {
    dispose();
    container.remove();
  });
  return container;
}

function jsonResponse(status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

afterEach(() => {
  while (disposers.length > 0) {
    disposers.pop()?.();
  }
});

describe("App", () => {
  it("renders shell landmarks, checking state, UP health, and signed-out welcome view with Google login link", async () => {
    let resolveHealth: ((response: Response) => void) | undefined;
    const fetchMock = vi.fn<typeof fetch>((input) => {
      if (input === "/healthz") {
        return new Promise<Response>((resolve) => {
          resolveHealth = resolve;
        });
      }
      if (input === "/api/auth/session") {
        return Promise.resolve(
          jsonResponse(200, {
            authenticated: false,
            googleLoginEnabled: true,
          }),
        );
      }
      throw new Error(`Unexpected fetch URL: ${String(input)}`);
    });

    const container = mountIntoContainer(fetchMock);

    expect(container.querySelector("header")?.textContent).toContain("Skein");
    expect(container.querySelector("main")).not.toBeNull();
    const healthSection = getByTestId(container, "health-status-card");
    expect(healthSection.getAttribute("aria-busy")).toBe("true");
    const badge = getByTestId(container, "health-status");
    expect(badge.getAttribute("role")).toBe("status");
    expect(badge.getAttribute("aria-live")).toBe("polite");
    expect(badge.getAttribute("aria-label")).toBe("Service status: CHECKING");
    expect(badge.textContent).toBe("CHECKING");
    expect(getByTestId(container, "session-loading").getAttribute("aria-busy")).toBe("true");

    resolveHealth?.(jsonResponse(200, { status: "UP" }));

    await waitFor(() => {
      expect(getByTestId(container, "health-status").textContent).toBe("UP");
      expect(getByTestId(container, "signed-out-view")).not.toBeNull();
    });
    expect(healthSection.getAttribute("aria-busy")).toBe("false");
    expect(badge.getAttribute("aria-label")).toBe("Service status: UP");
    expect(container.textContent).toContain("HTTP 200");

    const loginLink = getByTestId(container, "google-login-link") as HTMLAnchorElement;
    expect(loginLink.getAttribute("href")).toBe("/api/auth/login/google");
    expect(loginLink.textContent).toContain("Sign in with Google");
    expect(queryByTestId(container, "onboarding-view")).toBeNull();
    expect(queryByTestId(container, "signed-in-view")).toBeNull();
    expect(queryByTestId(container, "logout-button")).toBeNull();
  });

  it("renders signed-out notice without login link when googleLoginEnabled is false", async () => {
    const fetchMock = vi.fn<typeof fetch>(async (input) => {
      if (input === "/healthz") {
        return jsonResponse(200, { status: "UP" });
      }
      if (input === "/api/auth/session") {
        return jsonResponse(200, {
          authenticated: false,
          googleLoginEnabled: false,
        });
      }
      throw new Error(`Unexpected fetch URL: ${String(input)}`);
    });

    const container = mountIntoContainer(fetchMock);

    await waitFor(() => {
      expect(getByTestId(container, "signed-out-view")).not.toBeNull();
    });
    expect(queryByTestId(container, "google-login-link")).toBeNull();
    expect(getByTestId(container, "google-login-disabled-notice").textContent).toContain(
      "not currently configured",
    );
  });

  it("gates newly authenticated users in OnboardingCard, loads pronoun chips, and transitions to workspace on submit", async () => {
    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      if (input === "/healthz") {
        return jsonResponse(200, { status: "UP" });
      }
      if (input === "/api/auth/session") {
        return jsonResponse(200, {
          authenticated: true,
          googleLoginEnabled: true,
          user: NEW_USER,
          studioRegistration: DEFAULT_STUDIO_POLICY,
        });
      }
      if (input === "/api/v1/pronounPresets?pageSize=100") {
        return jsonResponse(200, {
          pronounPresets: SEEDED_PRESETS,
          nextPageToken: "",
        });
      }
      if (input === "/api/v1/studios?mine=true&pageSize=100") {
        return jsonResponse(200, {
          studios: [],
          nextPageToken: "",
        });
      }
      if (input === "/api/v1/users/me:completeOnboarding" && init?.method === "POST") {
        return jsonResponse(200, {
          profile: {
            name: `users/${NEW_USER.id}/profile`,
            displayName: "Rowan Vale",
            pronouns: "she/they",
            background: "Parlor & Nordic larp.\nHappy to NPC.",
            updateTime: "2026-12-26T20:10:00Z",
          },
          completeTime: "2026-12-26T20:10:00Z",
        });
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const container = mountIntoContainer(fetchMock);

    await waitFor(() => {
      expect(getByTestId(container, "onboarding-view")).not.toBeNull();
      expect(getAllByTestId(container, "pronoun-preset-chip")).toHaveLength(8);
    });

    expect(container.querySelector("header")?.textContent).toContain("Onboarding");
    expect(queryByTestId(container, "signed-in-view")).toBeNull();

    const displayNameInput = getByTestId(
      container,
      "profile-display-name-input",
    ) as HTMLInputElement;
    expect(displayNameInput.value).toBe("Alice Vane");
    fireEvent.input(displayNameInput, { target: { value: "Rowan Vale" } });

    const chips = getAllByTestId(container, "pronoun-preset-chip");
    expect(chips.map((chip) => chip.textContent)).toEqual([
      "he/him",
      "she/her",
      "they/them",
      "she/they",
      "he/they",
      "xe/xem/xyr",
      "ask",
      "any",
    ]);
    fireEvent.click(chips[3] as HTMLButtonElement);
    flush();
    expect(chips[3]?.getAttribute("aria-pressed")).toBe("true");

    fireEvent.input(getByTestId(container, "profile-background-input"), {
      target: { value: "Parlor & Nordic larp.\nHappy to NPC." },
    });
    flush();

    fireEvent.submit(getByTestId(container, "onboarding-form"));

    await waitFor(() => {
      expect(getByTestId(container, "signed-in-view")).not.toBeNull();
    });

    expect(container.querySelector("header")?.textContent).toContain("Workspace");
    expect(queryByTestId(container, "onboarding-view")).toBeNull();
    expect(getByTestId(container, "user-display-name").textContent).toBe("Rowan Vale");
    expect(getByTestId(container, "user-primary-email").textContent).toBe("alice@example.org");
    expect(getByTestId(container, "user-pronouns").textContent).toBe("she/they");
    expect(getByTestId(container, "user-background").textContent).toBe(
      "Parlor & Nordic larp.\nHappy to NPC.",
    );

    // Opening Edit profile reuses already-loaded pronounPresets without refetching.
    const presetCallsBeforeEdit = fetchMock.mock.calls.filter(
      ([url]) => url === "/api/v1/pronounPresets?pageSize=100",
    ).length;
    fireEvent.click(getByTestId(container, "edit-profile-button"));
    flush();
    expect(getAllByTestId(container, "pronoun-preset-chip")).toHaveLength(8);
    const presetCallsAfterEdit = fetchMock.mock.calls.filter(
      ([url]) => url === "/api/v1/pronounPresets?pageSize=100",
    ).length;
    expect(presetCallsAfterEdit).toBe(presetCallsBeforeEdit);
  });

  it("handles onboarding submission errors, preset fetch failure, and sign-out from onboarding view", async () => {
    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      if (input === "/healthz") {
        return jsonResponse(200, { status: "UP" });
      }
      if (input === "/api/auth/session") {
        return jsonResponse(200, {
          authenticated: true,
          googleLoginEnabled: true,
          user: NEW_USER,
          studioRegistration: DEFAULT_STUDIO_POLICY,
        });
      }
      if (input === "/api/v1/pronounPresets?pageSize=100") {
        return jsonResponse(500, {
          type: "about:blank",
          title: "Internal Server Error",
          status: 500,
          detail: "Preset store unavailable.",
          instance: "/api/v1/pronounPresets",
        });
      }
      if (input === "/api/v1/users/me:completeOnboarding" && init?.method === "POST") {
        return jsonResponse(400, {
          type: "about:blank",
          title: "Bad Request",
          status: 400,
          detail: "Pronouns must not contain control characters.",
          instance: "/api/v1/users/me:completeOnboarding",
        });
      }
      if (input === "/api/auth/logout" && init?.method === "POST") {
        return new Response(null, { status: 204 });
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const container = mountIntoContainer(fetchMock);

    await waitFor(() => {
      expect(getByTestId(container, "onboarding-view")).not.toBeNull();
      expect(queryByTestId(container, "pronoun-presets-loading")).toBeNull();
    });

    // User can still type custom pronouns even if preset fetch failed.
    fireEvent.input(getByTestId(container, "profile-pronouns-input"), {
      target: { value: "ze/zir" },
    });
    fireEvent.submit(getByTestId(container, "onboarding-form"));

    await waitFor(() => {
      expect(getByTestId(container, "onboarding-error").textContent).toBe(
        "Pronouns must not contain control characters.",
      );
    });
    expect(getByTestId(container, "onboarding-view")).not.toBeNull();

    // Sign out directly from onboarding view.
    fireEvent.click(getByTestId(container, "logout-button"));
    await waitFor(() => {
      expect(getByTestId(container, "signed-out-view")).not.toBeNull();
    });
    expect(queryByTestId(container, "onboarding-view")).toBeNull();
  });

  it("renders signed-in workspace, hydrates profile, edits and clears optional fields, and signs out", async () => {
    let patchCount = 0;
    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      if (input === "/healthz") {
        return jsonResponse(200, { status: "UP" });
      }
      if (input === "/api/auth/session") {
        return jsonResponse(200, {
          authenticated: true,
          googleLoginEnabled: true,
          user: ONBOARDED_USER,
          studioRegistration: DEFAULT_STUDIO_POLICY,
        });
      }
      if (input === "/api/v1/users/me/profile" && (init?.method ?? "GET") === "GET") {
        return jsonResponse(200, ONBOARDED_PROFILE);
      }
      if (input === "/api/v1/studios?mine=true&pageSize=100") {
        return jsonResponse(200, {
          studios: [],
          nextPageToken: "",
        });
      }
      if (input === "/api/v1/pronounPresets?pageSize=100") {
        return jsonResponse(200, {
          pronounPresets: SEEDED_PRESETS,
          nextPageToken: "",
        });
      }
      if (
        input === "/api/v1/users/me/profile?updateMask=displayName,pronouns,background" &&
        init?.method === "PATCH"
      ) {
        patchCount += 1;
        if (patchCount === 1) {
          return jsonResponse(400, {
            type: "about:blank",
            title: "Bad Request",
            status: 400,
            detail: "Invalid profile update.",
            instance: "/api/v1/users/me/profile",
          });
        }
        return jsonResponse(200, {
          name: `users/${ONBOARDED_USER.id}/profile`,
          displayName: "Ada Byron",
          updateTime: "2026-12-26T20:15:00Z",
        });
      }
      if (input === "/api/auth/logout" && init?.method === "POST") {
        return new Response(null, { status: 204 });
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const container = mountIntoContainer(fetchMock);

    await waitFor(() => {
      expect(getByTestId(container, "signed-in-view")).not.toBeNull();
      expect(getByTestId(container, "user-pronouns").textContent).toBe("she/her");
    });

    expect(getByTestId(container, "user-display-name").textContent).toBe("Ada Lovelace");
    expect(getByTestId(container, "user-primary-email").textContent).toBe("ada@example.com");
    expect(getByTestId(container, "user-background").textContent).toBe(
      "Analytical engine architect.\nNordic larp enthusiast.",
    );
    expect(queryByTestId(container, "google-login-link")).toBeNull();
    expect(container.querySelector("header")?.textContent).toContain("Workspace");

    // Open inline edit form -> triggers lazy pronounPresets fetch.
    fireEvent.click(getByTestId(container, "edit-profile-button"));
    await waitFor(() => {
      expect(getAllByTestId(container, "pronoun-preset-chip")).toHaveLength(8);
    });

    fireEvent.input(getByTestId(container, "profile-display-name-input"), {
      target: { value: "Ada Byron" },
    });
    fireEvent.input(getByTestId(container, "profile-pronouns-input"), { target: { value: "" } });
    fireEvent.input(getByTestId(container, "profile-background-input"), { target: { value: "" } });
    flush();

    // First PATCH fails with ProblemDetail.
    fireEvent.submit(getByTestId(container, "edit-profile-form"));
    await waitFor(() => {
      expect(getByTestId(container, "edit-profile-error").textContent).toBe(
        "Invalid profile update.",
      );
    });

    // Retry succeeds and clears optional fields in workspace display.
    fireEvent.submit(getByTestId(container, "edit-profile-form"));
    await waitFor(() => {
      expect(queryByTestId(container, "edit-profile-form")).toBeNull();
    });
    expect(getByTestId(container, "user-display-name").textContent).toBe("Ada Byron");
    expect(queryByTestId(container, "user-pronouns")).toBeNull();
    expect(queryByTestId(container, "user-background")).toBeNull();

    fireEvent.click(getByTestId(container, "logout-button"));

    await waitFor(() => {
      expect(getByTestId(container, "signed-out-view")).not.toBeNull();
    });
    expect(queryByTestId(container, "signed-in-view")).toBeNull();
    expect(getByTestId(container, "google-login-link").getAttribute("href")).toBe(
      "/api/auth/login/google",
    );
    expect(fetchMock).toHaveBeenCalledWith(
      "/api/auth/logout",
      expect.objectContaining({
        method: "POST",
        credentials: "same-origin",
      }),
    );
  });

  it("disables Edit profile while loading or errored and recovers via Retry button without wiping fields", async () => {
    let profileFetchCount = 0;
    let resolveInitialProfile: ((response: Response) => void) | undefined;
    const fetchMock = vi.fn<typeof fetch>((input) => {
      if (input === "/healthz") {
        return Promise.resolve(jsonResponse(200, { status: "UP" }));
      }
      if (input === "/api/auth/session") {
        return Promise.resolve(
          jsonResponse(200, {
            authenticated: true,
            googleLoginEnabled: true,
            user: ONBOARDED_USER,
            studioRegistration: DEFAULT_STUDIO_POLICY,
          }),
        );
      }
      if (input === "/api/v1/studios?mine=true&pageSize=100") {
        return Promise.resolve(jsonResponse(200, { studios: [], nextPageToken: "" }));
      }
      if (input === "/api/v1/users/me/profile") {
        profileFetchCount += 1;
        if (profileFetchCount === 1) {
          return new Promise<Response>((resolve) => {
            resolveInitialProfile = resolve;
          });
        }
        return Promise.resolve(jsonResponse(200, ONBOARDED_PROFILE));
      }
      if (input === "/api/v1/pronounPresets?pageSize=100") {
        return Promise.resolve(
          jsonResponse(200, {
            pronounPresets: SEEDED_PRESETS,
            nextPageToken: "",
          }),
        );
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const container = mountIntoContainer(fetchMock);

    // While GET /api/v1/users/me/profile is in flight, Edit profile is disabled.
    await waitFor(() => {
      expect(getByTestId(container, "signed-in-view")).not.toBeNull();
      expect(getByTestId(container, "profile-loading")).not.toBeNull();
    });
    expect((getByTestId(container, "edit-profile-button") as HTMLButtonElement).disabled).toBe(
      true,
    );

    // First profile fetch fails with 500 -> Edit profile stays disabled, Retry button renders.
    resolveInitialProfile?.(
      jsonResponse(500, {
        type: "about:blank",
        title: "Internal Server Error",
        status: 500,
        detail: "Profile temporarily unavailable.",
        instance: "/api/v1/users/me/profile",
      }),
    );

    await waitFor(() => {
      expect(getByTestId(container, "profile-error").textContent).toBe(
        "Profile temporarily unavailable.",
      );
    });
    expect(getByTestId(container, "user-display-name").textContent).toBe("Ada Lovelace");
    expect(getByTestId(container, "user-primary-email").textContent).toBe("ada@example.com");
    expect((getByTestId(container, "edit-profile-button") as HTMLButtonElement).disabled).toBe(
      true,
    );

    const retryButton = getByRole(container, "button", { name: "Retry" }) as HTMLButtonElement;
    expect(retryButton.disabled).toBe(false);
    fireEvent.click(retryButton);

    // Retry loads ONBOARDED_PROFILE, clears error, and enables Edit profile with hydrated fields.
    await waitFor(() => {
      expect(queryByTestId(container, "profile-error")).toBeNull();
      expect(getByTestId(container, "user-pronouns").textContent).toBe("she/her");
      expect((getByTestId(container, "edit-profile-button") as HTMLButtonElement).disabled).toBe(
        false,
      );
    });

    fireEvent.click(getByTestId(container, "edit-profile-button"));
    flush();
    expect((getByTestId(container, "profile-pronouns-input") as HTMLInputElement).value).toBe(
      "she/her",
    );
    expect((getByTestId(container, "profile-background-input") as HTMLTextAreaElement).value).toBe(
      ONBOARDED_PROFILE.background,
    );
  });

  it("keeps signed-in view and shows error when logout fails, allowing retry", async () => {
    let logoutAttempts = 0;
    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      if (input === "/healthz") {
        return jsonResponse(200, { status: "UP" });
      }
      if (input === "/api/auth/session") {
        return jsonResponse(200, {
          authenticated: true,
          googleLoginEnabled: true,
          user: ONBOARDED_USER,
          studioRegistration: DEFAULT_STUDIO_POLICY,
        });
      }
      if (input === "/api/v1/users/me/profile") {
        return jsonResponse(200, ONBOARDED_PROFILE);
      }
      if (input === "/api/v1/studios?mine=true&pageSize=100") {
        return jsonResponse(200, { studios: [], nextPageToken: "" });
      }
      if (input === "/api/auth/logout" && init?.method === "POST") {
        logoutAttempts += 1;
        if (logoutAttempts === 1) {
          return jsonResponse(403, {
            type: "about:blank",
            title: "Forbidden",
            status: 403,
            detail: "Origin check failed.",
            instance: "/api/auth/logout",
          });
        }
        return new Response(null, { status: 204 });
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const container = mountIntoContainer(fetchMock);

    await waitFor(() => {
      expect(getByTestId(container, "signed-in-view")).not.toBeNull();
    });

    fireEvent.click(getByTestId(container, "logout-button"));

    await waitFor(() => {
      expect(getByTestId(container, "logout-error").textContent).toBe("Origin check failed.");
    });
    expect(getByTestId(container, "signed-in-view")).not.toBeNull();

    fireEvent.click(getByTestId(container, "logout-button"));

    await waitFor(() => {
      expect(getByTestId(container, "signed-out-view")).not.toBeNull();
    });
  });

  it("recovers cleanly without stuck Loading flags when logout fails while profile or presets fetch is in flight", async () => {
    // Part 1: Failed logout while GET /api/v1/users/me/profile is in flight.
    let profileCalls = 0;
    let firstProfileSignal: AbortSignal | null | undefined;
    const workspaceFetchMock = vi.fn<typeof fetch>((input, init) => {
      if (input === "/healthz") {
        return Promise.resolve(jsonResponse(200, { status: "UP" }));
      }
      if (input === "/api/auth/session") {
        return Promise.resolve(
          jsonResponse(200, {
            authenticated: true,
            googleLoginEnabled: true,
            user: ONBOARDED_USER,
            studioRegistration: DEFAULT_STUDIO_POLICY,
          }),
        );
      }
      if (input === "/api/v1/studios?mine=true&pageSize=100") {
        return Promise.resolve(jsonResponse(200, { studios: [], nextPageToken: "" }));
      }
      if (input === "/api/v1/users/me/profile") {
        profileCalls += 1;
        if (profileCalls === 1) {
          firstProfileSignal = init?.signal;
          return new Promise<Response>((_resolve, reject) => {
            init?.signal?.addEventListener("abort", () => {
              reject(new DOMException("Aborted", "AbortError"));
            });
          });
        }
        return Promise.resolve(jsonResponse(200, ONBOARDED_PROFILE));
      }
      if (input === "/api/auth/logout" && init?.method === "POST") {
        return Promise.resolve(
          jsonResponse(500, {
            type: "about:blank",
            title: "Internal Server Error",
            status: 500,
            detail: "Session store unavailable.",
            instance: "/api/auth/logout",
          }),
        );
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const workspaceContainer = mountIntoContainer(workspaceFetchMock);
    await waitFor(() => {
      expect(getByTestId(workspaceContainer, "profile-loading")).not.toBeNull();
    });

    fireEvent.click(getByTestId(workspaceContainer, "logout-button"));
    expect(firstProfileSignal?.aborted).toBe(true);

    await waitFor(() => {
      expect(getByTestId(workspaceContainer, "logout-error").textContent).toBe(
        "Session store unavailable.",
      );
      expect(queryByTestId(workspaceContainer, "profile-loading")).toBeNull();
      expect(getByTestId(workspaceContainer, "user-pronouns").textContent).toBe("she/her");
    });
    expect(
      (getByTestId(workspaceContainer, "edit-profile-button") as HTMLButtonElement).disabled,
    ).toBe(false);
    expect(profileCalls).toBe(2);

    // Part 2: Failed logout while GET /api/v1/pronounPresets?pageSize=100 is in flight during onboarding.
    let presetCalls = 0;
    let firstPresetSignal: AbortSignal | null | undefined;
    const onboardingFetchMock = vi.fn<typeof fetch>((input, init) => {
      if (input === "/healthz") {
        return Promise.resolve(jsonResponse(200, { status: "UP" }));
      }
      if (input === "/api/auth/session") {
        return Promise.resolve(
          jsonResponse(200, {
            authenticated: true,
            googleLoginEnabled: true,
            user: NEW_USER,
            studioRegistration: DEFAULT_STUDIO_POLICY,
          }),
        );
      }
      if (input === "/api/v1/pronounPresets?pageSize=100") {
        presetCalls += 1;
        if (presetCalls === 1) {
          firstPresetSignal = init?.signal;
          return new Promise<Response>((_resolve, reject) => {
            init?.signal?.addEventListener("abort", () => {
              reject(new DOMException("Aborted", "AbortError"));
            });
          });
        }
        return Promise.resolve(
          jsonResponse(200, {
            pronounPresets: SEEDED_PRESETS,
            nextPageToken: "",
          }),
        );
      }
      if (input === "/api/auth/logout" && init?.method === "POST") {
        return Promise.resolve(
          jsonResponse(500, {
            type: "about:blank",
            title: "Internal Server Error",
            status: 500,
            detail: "Logout temporarily unavailable.",
            instance: "/api/auth/logout",
          }),
        );
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const onboardingContainer = mountIntoContainer(onboardingFetchMock);
    await waitFor(() => {
      expect(getByTestId(onboardingContainer, "pronoun-presets-loading")).not.toBeNull();
    });

    fireEvent.click(getByTestId(onboardingContainer, "logout-button"));
    expect(firstPresetSignal?.aborted).toBe(true);

    await waitFor(() => {
      expect(getByTestId(onboardingContainer, "logout-error").textContent).toBe(
        "Logout temporarily unavailable.",
      );
      expect(queryByTestId(onboardingContainer, "pronoun-presets-loading")).toBeNull();
      expect(getAllByTestId(onboardingContainer, "pronoun-preset-chip")).toHaveLength(8);
    });
    expect(presetCalls).toBe(2);
  });

  it("transitions to unauthenticated with notice and clears profile/user views on HTTP 401 from /api/v1/*", async () => {
    const unauthorizedProblem = (instance: string, detail: string) =>
      jsonResponse(401, {
        type: "about:blank",
        title: "Unauthorized",
        status: 401,
        detail,
        instance,
      });

    // 1. 401 from GET /api/v1/users/me/profile
    const profile401Container = mountIntoContainer(
      vi.fn<typeof fetch>(async (input) => {
        if (input === "/healthz") {
          return jsonResponse(200, { status: "UP" });
        }
        if (input === "/api/auth/session") {
          return jsonResponse(200, {
            authenticated: true,
            googleLoginEnabled: true,
            user: ONBOARDED_USER,
            studioRegistration: DEFAULT_STUDIO_POLICY,
          });
        }
        if (input === "/api/v1/studios?mine=true&pageSize=100") {
          return jsonResponse(200, { studios: [], nextPageToken: "" });
        }
        if (input === "/api/v1/users/me/profile") {
          return unauthorizedProblem("/api/v1/users/me/profile", "Your session has expired.");
        }
        throw new Error(`Unexpected fetch: ${String(input)}`);
      }),
    );

    await waitFor(() => {
      expect(getByTestId(profile401Container, "signed-out-view")).not.toBeNull();
    });
    expect(queryByTestId(profile401Container, "signed-in-view")).toBeNull();
    expect(queryByTestId(profile401Container, "user-display-name")).toBeNull();
    expect(getByTestId(profile401Container, "signed-out-notice").textContent).toBe(
      "Your session has expired.",
    );
    expect(getByTestId(profile401Container, "google-login-link")).not.toBeNull();

    // 2. 401 from GET /api/v1/pronounPresets?pageSize=100
    const presets401Container = mountIntoContainer(
      vi.fn<typeof fetch>(async (input) => {
        if (input === "/healthz") {
          return jsonResponse(200, { status: "UP" });
        }
        if (input === "/api/auth/session") {
          return jsonResponse(200, {
            authenticated: true,
            googleLoginEnabled: false,
            user: NEW_USER,
            studioRegistration: DEFAULT_STUDIO_POLICY,
          });
        }
        if (input === "/api/v1/pronounPresets?pageSize=100") {
          return unauthorizedProblem("/api/v1/pronounPresets", "Authentication is required.");
        }
        throw new Error(`Unexpected fetch: ${String(input)}`);
      }),
    );

    await waitFor(() => {
      expect(getByTestId(presets401Container, "signed-out-view")).not.toBeNull();
    });
    expect(queryByTestId(presets401Container, "onboarding-view")).toBeNull();
    expect(getByTestId(presets401Container, "signed-out-notice").textContent).toBe(
      "Authentication is required.",
    );
    expect(queryByTestId(presets401Container, "google-login-link")).toBeNull();

    // 3. 401 from POST /api/v1/users/me:completeOnboarding
    const onboarding401Container = mountIntoContainer(
      vi.fn<typeof fetch>(async (input, init) => {
        if (input === "/healthz") {
          return jsonResponse(200, { status: "UP" });
        }
        if (input === "/api/auth/session") {
          return jsonResponse(200, {
            authenticated: true,
            googleLoginEnabled: true,
            user: NEW_USER,
            studioRegistration: DEFAULT_STUDIO_POLICY,
          });
        }
        if (input === "/api/v1/pronounPresets?pageSize=100") {
          return jsonResponse(200, { pronounPresets: [], nextPageToken: "" });
        }
        if (input === "/api/v1/users/me:completeOnboarding" && init?.method === "POST") {
          return unauthorizedProblem(
            "/api/v1/users/me:completeOnboarding",
            "Session revoked while completing onboarding.",
          );
        }
        throw new Error(`Unexpected fetch: ${String(input)}`);
      }),
    );

    await waitFor(() => {
      expect(getByTestId(onboarding401Container, "onboarding-view")).not.toBeNull();
    });
    fireEvent.submit(getByTestId(onboarding401Container, "onboarding-form"));

    await waitFor(() => {
      expect(getByTestId(onboarding401Container, "signed-out-view")).not.toBeNull();
    });
    expect(queryByTestId(onboarding401Container, "onboarding-view")).toBeNull();
    expect(getByTestId(onboarding401Container, "signed-out-notice").textContent).toBe(
      "Session revoked while completing onboarding.",
    );

    // 4. 401 from PATCH /api/v1/users/me/profile aborts concurrent authenticated fetch and signs out.
    let concurrentPresetsSignal: AbortSignal | null | undefined;
    const save401Container = mountIntoContainer(
      vi.fn<typeof fetch>((input, init) => {
        if (input === "/healthz") {
          return Promise.resolve(jsonResponse(200, { status: "UP" }));
        }
        if (input === "/api/auth/session") {
          return Promise.resolve(
            jsonResponse(200, {
              authenticated: true,
              googleLoginEnabled: true,
              user: ONBOARDED_USER,
              studioRegistration: DEFAULT_STUDIO_POLICY,
            }),
          );
        }
        if (input === "/api/v1/studios?mine=true&pageSize=100") {
          return Promise.resolve(jsonResponse(200, { studios: [], nextPageToken: "" }));
        }
        if (input === "/api/v1/users/me/profile" && (init?.method ?? "GET") === "GET") {
          return Promise.resolve(jsonResponse(200, ONBOARDED_PROFILE));
        }
        if (input === "/api/v1/pronounPresets?pageSize=100") {
          concurrentPresetsSignal = init?.signal;
          return new Promise<Response>((_resolve, reject) => {
            init?.signal?.addEventListener("abort", () => {
              reject(new DOMException("Aborted", "AbortError"));
            });
          });
        }
        if (
          input === "/api/v1/users/me/profile?updateMask=displayName,pronouns,background" &&
          init?.method === "PATCH"
        ) {
          return Promise.resolve(
            unauthorizedProblem("/api/v1/users/me/profile", "Session expired before saving."),
          );
        }
        throw new Error(`Unexpected fetch: ${String(input)}`);
      }),
    );

    await waitFor(() => {
      expect(getByTestId(save401Container, "user-pronouns").textContent).toBe("she/her");
    });
    fireEvent.click(getByTestId(save401Container, "edit-profile-button"));
    flush();
    fireEvent.submit(getByTestId(save401Container, "edit-profile-form"));

    await waitFor(() => {
      expect(getByTestId(save401Container, "signed-out-view")).not.toBeNull();
    });
    expect(concurrentPresetsSignal?.aborted).toBe(true);
    expect(queryByTestId(save401Container, "signed-in-view")).toBeNull();
    expect(queryByTestId(save401Container, "user-pronouns")).toBeNull();
    expect(getByTestId(save401Container, "signed-out-notice").textContent).toBe(
      "Session expired before saving.",
    );
  });

  it("does not call /api/auth/session when /healthz is DOWN and recovers cleanly after refresh", async () => {
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValueOnce(jsonResponse(500, { status: "DOWN" }))
      .mockResolvedValueOnce(jsonResponse(200, { status: "UP" }))
      .mockResolvedValueOnce(jsonResponse(200, { authenticated: false, googleLoginEnabled: true }));

    const container = mountIntoContainer(fetchMock);

    await waitFor(() => {
      expect(getByTestId(container, "health-status").textContent).toBe("DOWN");
      expect(getByTestId(container, "signed-out-view")).not.toBeNull();
    });
    expect(container.textContent).toContain("HTTP 500");
    expect(queryByTestId(container, "google-login-link")).toBeNull();
    expect(getByTestId(container, "signed-out-notice").textContent).toContain(
      "currently unavailable",
    );
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(fetchMock).toHaveBeenCalledWith("/healthz", expect.any(Object));

    fireEvent.click(getByRole(container, "button", { name: "Refresh status" }));

    await waitFor(() => {
      expect(getByTestId(container, "health-status").textContent).toBe("UP");
      expect(getByTestId(container, "google-login-link")).not.toBeNull();
    });
    expect(fetchMock).toHaveBeenCalledTimes(3);
  });

  it("renders DOWN with HTTP status on non-JSON gateway responses without calling /api/auth/session", async () => {
    const fetchMock = vi.fn<typeof fetch>(
      async () =>
        new Response("<html>502 Bad Gateway</html>", {
          status: 502,
          headers: { "Content-Type": "text/html" },
        }),
    );

    const container = mountIntoContainer(fetchMock);

    await waitFor(() => {
      expect(getByTestId(container, "health-status").textContent).toBe("DOWN");
      expect(getByTestId(container, "signed-out-view")).not.toBeNull();
    });
    expect(container.textContent).toContain("HTTP 502");
    expect(getByTestId(container, "health-detail").textContent).toContain("unexpected response");
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it("renders DOWN when fetch rejects with a network error without calling /api/auth/session", async () => {
    const fetchMock = vi.fn<typeof fetch>(async () => {
      throw new TypeError("offline");
    });

    const container = mountIntoContainer(fetchMock);

    await waitFor(() => {
      expect(getByTestId(container, "health-status").textContent).toBe("DOWN");
      expect(getByTestId(container, "signed-out-view")).not.toBeNull();
    });
    expect(getByTestId(container, "health-detail").textContent).toContain("Unable to reach");
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it("degrades cleanly to signed-out view when /api/auth/session rejects with a network error", async () => {
    const fetchMock = vi.fn<typeof fetch>(async (input) => {
      if (input === "/healthz") {
        return jsonResponse(200, { status: "UP" });
      }
      throw new TypeError("session endpoint unreachable");
    });

    const container = mountIntoContainer(fetchMock);

    await waitFor(() => {
      expect(getByTestId(container, "health-status").textContent).toBe("UP");
      expect(getByTestId(container, "signed-out-view")).not.toBeNull();
    });
    expect(queryByTestId(container, "google-login-link")).toBeNull();
    expect(getByTestId(container, "signed-out-notice").textContent).toContain(
      "Unable to reach the authentication service.",
    );
  });

  it("aborts hung health requests on timeout and re-enables refresh", async () => {
    const fetchMock = vi.fn<typeof fetch>(
      (_input, init) =>
        new Promise<Response>((_resolve, reject) => {
          init?.signal?.addEventListener("abort", () => {
            reject(new DOMException("Timed out", "AbortError"));
          });
        }),
    );

    const container = mountIntoContainer(fetchMock, 15);

    await waitFor(() => {
      expect(getByTestId(container, "health-status").textContent).toBe("DOWN");
    });
    const refreshButton = getByRole(container, "button", {
      name: "Refresh status",
    }) as HTMLButtonElement;
    expect(refreshButton.disabled).toBe(false);
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it("aborts in-flight requests and ignores late responses after unmount", async () => {
    let capturedSignal: AbortSignal | null | undefined;
    let resolveFetch: ((response: Response) => void) | undefined;
    const fetchMock = vi.fn<typeof fetch>(
      (_input, init) =>
        new Promise<Response>((resolve) => {
          capturedSignal = init?.signal;
          resolveFetch = resolve;
        }),
    );

    const container = mountIntoContainer(fetchMock);
    expect(capturedSignal?.aborted).toBe(false);
    const dispose = disposers.pop();
    dispose?.();

    expect(capturedSignal?.aborted).toBe(true);
    resolveFetch?.(jsonResponse(200, { status: "UP" }));
    await Promise.resolve();

    expect(container.textContent).toBe("");
  });

  it("aborts in-flight session, onboarding, profile edit, and logout requests cleanly on unmount", async () => {
    let resolveSession: ((response: Response) => void) | undefined;
    let sessionSignal: AbortSignal | null | undefined;
    const sessionFetchMock = vi.fn<typeof fetch>((input, init) => {
      if (input === "/healthz") {
        return Promise.resolve(jsonResponse(200, { status: "UP" }));
      }
      sessionSignal = init?.signal;
      return new Promise<Response>((resolve) => {
        resolveSession = resolve;
      });
    });

    const container1 = mountIntoContainer(sessionFetchMock);
    await waitFor(() => {
      expect(sessionSignal).toBeDefined();
    });
    disposers.pop()?.();
    expect(sessionSignal?.aborted).toBe(true);
    resolveSession?.(jsonResponse(200, { authenticated: false, googleLoginEnabled: true }));
    await Promise.resolve();
    expect(container1.textContent).toBe("");

    let resolveLogout: ((response: Response) => void) | undefined;
    let logoutSignal: AbortSignal | null | undefined;
    const logoutFetchMock = vi.fn<typeof fetch>((input, init) => {
      if (input === "/healthz") {
        return Promise.resolve(jsonResponse(200, { status: "UP" }));
      }
      if (input === "/api/auth/session") {
        return Promise.resolve(
          jsonResponse(200, {
            authenticated: true,
            googleLoginEnabled: true,
            user: ONBOARDED_USER,
            studioRegistration: DEFAULT_STUDIO_POLICY,
          }),
        );
      }
      if (input === "/api/v1/users/me/profile") {
        return Promise.resolve(jsonResponse(200, ONBOARDED_PROFILE));
      }
      if (input === "/api/v1/studios?mine=true&pageSize=100") {
        return Promise.resolve(jsonResponse(200, { studios: [], nextPageToken: "" }));
      }
      logoutSignal = init?.signal;
      return new Promise<Response>((resolve) => {
        resolveLogout = resolve;
      });
    });

    const container2 = mountIntoContainer(logoutFetchMock);
    await waitFor(() => {
      expect(getByTestId(container2, "signed-in-view")).not.toBeNull();
    });

    const logoutButton = getByTestId(container2, "logout-button") as HTMLButtonElement;
    fireEvent.click(logoutButton);
    await waitFor(() => {
      expect(logoutSignal).toBeDefined();
      expect(logoutButton.disabled).toBe(true);
    });
    disposers.pop()?.();
    expect(logoutSignal?.aborted).toBe(true);
    resolveLogout?.(new Response(null, { status: 204 }));
    await Promise.resolve();
    expect(container2.textContent).toBe("");

    // Unmount during in-flight onboarding submit.
    let resolveOnboarding: ((response: Response) => void) | undefined;
    let onboardingSignal: AbortSignal | null | undefined;
    const onboardingFetchMock = vi.fn<typeof fetch>((input, init) => {
      if (input === "/healthz") {
        return Promise.resolve(jsonResponse(200, { status: "UP" }));
      }
      if (input === "/api/auth/session") {
        return Promise.resolve(
          jsonResponse(200, {
            authenticated: true,
            googleLoginEnabled: true,
            user: NEW_USER,
            studioRegistration: DEFAULT_STUDIO_POLICY,
          }),
        );
      }
      if (input === "/api/v1/pronounPresets?pageSize=100") {
        return Promise.resolve(jsonResponse(200, { pronounPresets: [], nextPageToken: "" }));
      }
      onboardingSignal = init?.signal;
      return new Promise<Response>((resolve) => {
        resolveOnboarding = resolve;
      });
    });

    const container3 = mountIntoContainer(onboardingFetchMock);
    await waitFor(() => {
      expect(getByTestId(container3, "onboarding-view")).not.toBeNull();
    });
    fireEvent.submit(getByTestId(container3, "onboarding-form"));
    await waitFor(() => {
      expect(onboardingSignal).toBeDefined();
    });
    disposers.pop()?.();
    expect(onboardingSignal?.aborted).toBe(true);
    resolveOnboarding?.(
      jsonResponse(200, {
        profile: ONBOARDED_PROFILE,
        completeTime: "2026-12-26T20:10:00Z",
      }),
    );
    await Promise.resolve();
    expect(container3.textContent).toBe("");

    // Unmount during in-flight profile PATCH.
    let resolvePatch: ((response: Response) => void) | undefined;
    let patchSignal: AbortSignal | null | undefined;
    const patchFetchMock = vi.fn<typeof fetch>((input, init) => {
      if (input === "/healthz") {
        return Promise.resolve(jsonResponse(200, { status: "UP" }));
      }
      if (input === "/api/auth/session") {
        return Promise.resolve(
          jsonResponse(200, {
            authenticated: true,
            googleLoginEnabled: true,
            user: ONBOARDED_USER,
            studioRegistration: DEFAULT_STUDIO_POLICY,
          }),
        );
      }
      if (input === "/api/v1/users/me/profile" && (init?.method ?? "GET") === "GET") {
        return Promise.resolve(jsonResponse(200, ONBOARDED_PROFILE));
      }
      if (input === "/api/v1/studios?mine=true&pageSize=100") {
        return Promise.resolve(jsonResponse(200, { studios: [], nextPageToken: "" }));
      }
      if (input === "/api/v1/pronounPresets?pageSize=100") {
        return Promise.resolve(jsonResponse(200, { pronounPresets: [], nextPageToken: "" }));
      }
      patchSignal = init?.signal;
      return new Promise<Response>((resolve) => {
        resolvePatch = resolve;
      });
    });

    const container4 = mountIntoContainer(patchFetchMock);
    await waitFor(() => {
      expect(getByTestId(container4, "signed-in-view")).not.toBeNull();
      expect((getByTestId(container4, "edit-profile-button") as HTMLButtonElement).disabled).toBe(
        false,
      );
    });
    fireEvent.click(getByTestId(container4, "edit-profile-button"));
    flush();
    fireEvent.submit(getByTestId(container4, "edit-profile-form"));
    await waitFor(() => {
      expect(patchSignal).toBeDefined();
    });
    disposers.pop()?.();
    expect(patchSignal?.aborted).toBe(true);
    resolvePatch?.(jsonResponse(200, ONBOARDED_PROFILE));
    await Promise.resolve();
    expect(container4.textContent).toBe("");
  });
});
