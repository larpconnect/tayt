import { render } from "@solidjs/web";
import { fireEvent, getByTestId, queryByTestId, waitFor } from "@testing-library/dom";
import { flush } from "solid-js";
import { afterEach, describe, expect, it, vi } from "vitest";
import { App } from "./App.tsx";
import type { StudioInvite } from "./api/studioInviteClient.ts";
import { PENDING_STUDIO_INVITE_STORAGE_KEY } from "./api/studioInviteStorage.ts";

const disposers: Array<() => void> = [];
const TOKEN_A = "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789-_AbCdE";
const TOKEN_B = "ZyXwVuTsRqPoNmLkJiHgFeDcBa9876543210_-ZyXwV";
const INVITE_UUID_1 = "01950000-0000-7000-8000-000000000011";

const REGULAR_USER = {
  id: "550e8400-e29b-41d4-a716-446655440000",
  displayName: "Ada Lovelace",
  primaryEmail: "ada@example.com",
  onboardingCompleted: true,
  instanceAdmin: false,
};

const ADMIN_USER = { ...REGULAR_USER, instanceAdmin: true };

const SAMPLE_PROFILE = {
  name: `users/${REGULAR_USER.id}/profile`,
  displayName: "Ada Lovelace",
  updateTime: "2026-12-29T10:00:00Z",
};

const SAMPLE_STUDIO = {
  name: "studios/550e8400-e29b-41d4-a716-446655440010",
  alias: "cobalt-guild",
  displayName: "Cobalt Guild",
  viewerIsStudioAdmin: true,
  createTime: "2026-12-29T11:00:00Z",
  updateTime: "2026-12-29T11:00:00Z",
};

const INVITE_1: StudioInvite = {
  name: `studioInvites/${INVITE_UUID_1}`,
  state: "ACTIVE",
  label: "Cohort Alpha",
  createTime: "2026-12-29T10:00:00Z",
  expireTime: "2027-01-05T10:00:00Z",
};

function mountApp(fetchImpl: typeof fetch): { container: HTMLDivElement; unmount: () => void } {
  const container = document.createElement("div");
  document.body.appendChild(container);
  let disposed = false;
  const dispose = render(() => <App fetchImpl={fetchImpl} />, container);
  const unmount = () => {
    if (!disposed) {
      disposed = true;
      dispose();
      container.remove();
    }
  };
  disposers.push(unmount);
  return { container, unmount };
}

function jsonResponse(status: number, body: unknown, contentType = "application/json"): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": contentType },
  });
}

function problemResponse(status: number, detail: string, instance: string): Response {
  return jsonResponse(
    status,
    { type: "about:blank", title: "Error", status, detail, instance },
    "application/problem+json",
  );
}

function workspaceBaseResponse(
  input: Parameters<typeof fetch>[0],
  user: typeof REGULAR_USER,
  canCreateStudio: boolean,
): Response | null {
  if (input === "/healthz") {
    return jsonResponse(200, { status: "UP" });
  }
  if (input === "/api/auth/session") {
    return jsonResponse(200, {
      authenticated: true,
      googleLoginEnabled: true,
      user,
      studioRegistration: {
        mode: "INVITE_ONLY",
        maxOwnedStudiosPerUser: 3,
        ownedStudioCount: 0,
        canCreateStudio,
        maxOpenRequestsPerUser: 1,
        openRequestCount: 0,
        canRequestStudio: false,
      },
    });
  }
  if (input === "/api/v1/users/me/profile") {
    return jsonResponse(200, SAMPLE_PROFILE);
  }
  if (input === "/api/v1/studios?mine=true&pageSize=100") {
    return jsonResponse(200, { studios: [], nextPageToken: "" });
  }
  if (user.instanceAdmin && input === "/api/v1/studioRequests?state=PENDING&pageSize=20") {
    return jsonResponse(200, { studioRequests: [] });
  }
  return null;
}

function dispatchHash(urlWithHash: string): void {
  window.history.replaceState(null, "", urlWithHash);
  window.dispatchEvent(new HashChangeEvent("hashchange"));
  flush();
}

afterEach(() => {
  while (disposers.length > 0) {
    disposers.pop()?.();
  }
  window.sessionStorage.clear();
  window.history.replaceState(null, "", "/");
  vi.restoreAllMocks();
});

describe("App studio invite quiet re-inspect and hashchange hardening", () => {
  it("keeps CreateStudioForm mounted on duplicate-alias 409 via quiet re-inspect and preserves inputs on transient 503", async () => {
    window.sessionStorage.setItem(PENDING_STUDIO_INVITE_STORAGE_KEY, TOKEN_A);
    let inspectCalls = 0;
    let createCalls = 0;
    const observedStatuses: string[] = [];

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      const base = workspaceBaseResponse(input, REGULAR_USER, false);
      if (base !== null) {
        return base;
      }
      if (input === "/api/v1/studioInvites:inspect" && init?.method === "POST") {
        inspectCalls += 1;
        if (inspectCalls >= 2) {
          const banner = document.querySelector("[data-testid='studio-invite-banner']");
          observedStatuses.push(banner?.getAttribute("data-invite-status") ?? "missing");
        }
        if (inspectCalls === 3) {
          return problemResponse(503, "Temporarily busy", "/api/v1/studioInvites:inspect");
        }
        return jsonResponse(200, { status: "USABLE", expireTime: "2027-01-05T10:00:00Z" });
      }
      if (input === "/api/v1/studios" && init?.method === "POST") {
        createCalls += 1;
        if (createCalls <= 2) {
          return problemResponse(409, "Studio alias is already in use.", "/api/v1/studios");
        }
        return jsonResponse(201, SAMPLE_STUDIO);
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const { container } = mountApp(fetchMock);
    await waitFor(() => {
      expect(
        getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status"),
      ).toBe("USABLE");
    });

    fireEvent.click(getByTestId(container, "create-studio-toggle"));
    flush();
    fireEvent.input(getByTestId(container, "studio-display-name-input"), {
      target: { value: "Cobalt Guild" },
    });
    flush();
    fireEvent.submit(getByTestId(container, "create-studio-form"));

    await waitFor(() => {
      expect(getByTestId(container, "create-studio-error").textContent).toBe(
        "Studio alias is already in use.",
      );
    });
    expect(inspectCalls).toBe(2);
    expect(observedStatuses).toEqual(["USABLE"]);
    expect((getByTestId(container, "studio-display-name-input") as HTMLInputElement).value).toBe(
      "Cobalt Guild",
    );
    expect(window.sessionStorage.getItem(PENDING_STUDIO_INVITE_STORAGE_KEY)).toBe(TOKEN_A);

    fireEvent.submit(getByTestId(container, "create-studio-form"));
    await waitFor(() => {
      expect(inspectCalls).toBe(3);
      expect(getByTestId(container, "create-studio-error").textContent).toBe(
        "Studio alias is already in use.",
      );
    });
    expect(getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status")).toBe(
      "USABLE",
    );

    fireEvent.input(getByTestId(container, "studio-alias-input"), {
      target: { value: "cobalt-guild-2" },
    });
    flush();
    fireEvent.submit(getByTestId(container, "create-studio-form"));
    await waitFor(() => {
      expect(getByTestId(container, "create-studio-success")).not.toBeNull();
    });
    expect(window.sessionStorage.getItem(PENDING_STUDIO_INVITE_STORAGE_KEY)).toBeNull();
  });

  it("transitions stale USABLE invite to REVOKED on 409 so Instance Admin can retry without dead inviteToken", async () => {
    window.sessionStorage.setItem(PENDING_STUDIO_INVITE_STORAGE_KEY, TOKEN_A);
    let inspectCalls = 0;
    const submittedPayloads: Array<Record<string, unknown>> = [];

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      const base = workspaceBaseResponse(input, ADMIN_USER, true);
      if (base !== null) {
        return base;
      }
      if (input === "/api/v1/studioInvites?pageSize=20") {
        return jsonResponse(200, { studioInvites: [INVITE_1], nextPageToken: "" });
      }
      if (input === "/api/v1/studioInvites:inspect" && init?.method === "POST") {
        inspectCalls += 1;
        return inspectCalls === 1
          ? jsonResponse(200, { status: "USABLE", expireTime: "2027-01-05T10:00:00Z" })
          : jsonResponse(200, { status: "REVOKED" });
      }
      if (input === "/api/v1/studios" && init?.method === "POST") {
        const parsed = JSON.parse(String(init.body)) as Record<string, unknown>;
        submittedPayloads.push(parsed);
        if (parsed.inviteToken !== undefined) {
          return problemResponse(409, "This Studio invite has been revoked.", "/api/v1/studios");
        }
        return jsonResponse(201, SAMPLE_STUDIO);
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const { container } = mountApp(fetchMock);
    await waitFor(() => {
      expect(
        getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status"),
      ).toBe("USABLE");
    });

    fireEvent.click(getByTestId(container, "create-studio-toggle"));
    flush();
    expect(queryByTestId(container, "studio-owner-email-input")).toBeNull();
    fireEvent.input(getByTestId(container, "studio-display-name-input"), {
      target: { value: "Cobalt Guild" },
    });
    flush();
    fireEvent.submit(getByTestId(container, "create-studio-form"));

    await waitFor(() => {
      expect(
        getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status"),
      ).toBe("REVOKED");
      expect(getByTestId(container, "create-studio-error").textContent).toBe(
        "This Studio invite has been revoked.",
      );
      expect(getByTestId(container, "studio-owner-email-input")).not.toBeNull();
    });
    expect(window.sessionStorage.getItem(PENDING_STUDIO_INVITE_STORAGE_KEY)).toBeNull();

    fireEvent.submit(getByTestId(container, "create-studio-form"));
    await waitFor(() => {
      expect(getByTestId(container, "create-studio-success")).not.toBeNull();
    });
    expect(submittedPayloads).toHaveLength(2);
    expect(submittedPayloads[0]?.inviteToken).toBe(TOKEN_A);
    expect(submittedPayloads[1]?.inviteToken).toBeUndefined();
  });

  it("handles 403/404 quiet re-inspect transitions including 401 session expiry", async () => {
    window.sessionStorage.setItem(PENDING_STUDIO_INVITE_STORAGE_KEY, TOKEN_A);
    let inspectCalls = 0;

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      const base = workspaceBaseResponse(input, REGULAR_USER, false);
      if (base !== null) {
        return base;
      }
      if (input === "/api/v1/studioInvites:inspect" && init?.method === "POST") {
        inspectCalls += 1;
        return inspectCalls === 1
          ? jsonResponse(200, { status: "USABLE", expireTime: "2027-01-05T10:00:00Z" })
          : problemResponse(401, "Session expired.", "/api/v1/studioInvites:inspect");
      }
      if (input === "/api/v1/studios" && init?.method === "POST") {
        return problemResponse(403, "Email mismatch.", "/api/v1/studios");
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const { container } = mountApp(fetchMock);
    await waitFor(() => {
      expect(
        getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status"),
      ).toBe("USABLE");
    });

    fireEvent.click(getByTestId(container, "create-studio-toggle"));
    flush();
    fireEvent.input(getByTestId(container, "studio-display-name-input"), {
      target: { value: "Cobalt Guild" },
    });
    flush();
    fireEvent.submit(getByTestId(container, "create-studio-form"));

    await waitFor(() => {
      expect(getByTestId(container, "signed-out-view")).not.toBeNull();
      expect(getByTestId(container, "signed-out-notice").textContent).toBe("Session expired.");
    });
  });

  it("handles hashchange across signed-out, onboarding, and workspace views and resets creating state", async () => {
    const unauthFetch = vi.fn<typeof fetch>(async (input) => {
      if (input === "/healthz") {
        return jsonResponse(200, { status: "UP" });
      }
      if (input === "/api/auth/session") {
        return jsonResponse(200, { authenticated: false, googleLoginEnabled: true });
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const signedOut = mountApp(unauthFetch);
    await waitFor(() => {
      expect(getByTestId(signedOut.container, "signed-out-view")).not.toBeNull();
    });

    dispatchHash(`/#invite=${TOKEN_A}`);
    expect(window.location.hash).toBe("");
    expect(window.sessionStorage.getItem(PENDING_STUDIO_INVITE_STORAGE_KEY)).toBe(TOKEN_A);
    expect(
      getByTestId(signedOut.container, "studio-invite-banner").getAttribute("data-invite-status"),
    ).toBe("pending-auth");

    dispatchHash("/#section");
    expect(window.location.hash).toBe("#section");
    expect(window.sessionStorage.getItem(PENDING_STUDIO_INVITE_STORAGE_KEY)).toBe(TOKEN_A);

    dispatchHash("/#invite=bad!token");
    expect(window.location.hash).toBe("");
    expect(window.sessionStorage.getItem(PENDING_STUDIO_INVITE_STORAGE_KEY)).toBeNull();
    expect(
      getByTestId(signedOut.container, "studio-invite-banner").getAttribute("data-invite-status"),
    ).toBe("INVALID_TOKEN");
    signedOut.unmount();

    const onboardingFetch = vi.fn<typeof fetch>(async (input) => {
      const base = workspaceBaseResponse(
        input,
        { ...REGULAR_USER, onboardingCompleted: false },
        false,
      );
      if (base !== null) {
        return base;
      }
      if (input === "/api/v1/pronounPresets?pageSize=100") {
        return jsonResponse(200, { pronounPresets: [], nextPageToken: "" });
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const onboarding = mountApp(onboardingFetch);
    await waitFor(() => {
      expect(getByTestId(onboarding.container, "onboarding-form")).not.toBeNull();
    });
    dispatchHash(`/#invite=${TOKEN_A}`);
    expect(window.location.hash).toBe("");
    expect(
      getByTestId(onboarding.container, "studio-invite-banner").getAttribute("data-invite-status"),
    ).toBe("pending-onboarding");
    onboarding.unmount();

    const inspectedTokens: string[] = [];
    const workspaceFetch = vi.fn<typeof fetch>(async (input, init) => {
      const base = workspaceBaseResponse(input, REGULAR_USER, false);
      if (base !== null) {
        return base;
      }
      if (input === "/api/v1/studioInvites:inspect" && init?.method === "POST") {
        const body = JSON.parse(String(init.body)) as { inviteToken: string };
        inspectedTokens.push(body.inviteToken);
        return jsonResponse(200, { status: "USABLE", expireTime: "2027-01-05T10:00:00Z" });
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const workspace = mountApp(workspaceFetch);
    await waitFor(() => {
      expect(
        getByTestId(workspace.container, "studio-invite-banner").getAttribute("data-invite-status"),
      ).toBe("USABLE");
    });

    fireEvent.click(getByTestId(workspace.container, "create-studio-toggle"));
    flush();
    expect(getByTestId(workspace.container, "create-studio-form")).not.toBeNull();

    fireEvent.click(getByTestId(workspace.container, "studio-invite-dismiss-button"));
    flush();
    expect(queryByTestId(workspace.container, "create-studio-form")).toBeNull();

    dispatchHash(`/#invite=${TOKEN_B}`);
    expect(window.location.hash).toBe("");
    await waitFor(() => {
      expect(
        getByTestId(workspace.container, "studio-invite-banner").getAttribute("data-invite-status"),
      ).toBe("USABLE");
    });
    expect(inspectedTokens).toEqual([TOKEN_A, TOKEN_B]);
    expect(queryByTestId(workspace.container, "create-studio-form")).toBeNull();
  });

  it("scrubs URL fragment and surfaces storage warning on signed-out and onboarding views when sessionStorage.setItem throws", async () => {
    window.history.replaceState(null, "", `/#invite=${TOKEN_A}`);
    const setItemSpy = vi.spyOn(Storage.prototype, "setItem").mockImplementation(() => {
      throw new DOMException("Storage disabled", "SecurityError");
    });

    const signedOut = mountApp(
      vi.fn<typeof fetch>(async (input) => {
        if (input === "/healthz") {
          return jsonResponse(200, { status: "UP" });
        }
        if (input === "/api/auth/session") {
          return jsonResponse(200, { authenticated: false, googleLoginEnabled: true });
        }
        throw new Error(`Unexpected fetch: ${String(input)}`);
      }),
    );
    await waitFor(() => {
      expect(getByTestId(signedOut.container, "signed-out-view")).not.toBeNull();
    });
    expect(window.location.hash).toBe("");
    const authBanner = getByTestId(signedOut.container, "studio-invite-banner");
    expect(authBanner.getAttribute("data-invite-status")).toBe("pending-auth");
    expect(authBanner.getAttribute("role")).toBe("alert");
    expect(getByTestId(signedOut.container, "studio-invite-storage-warning").textContent).toContain(
      "session storage",
    );
    signedOut.unmount();

    window.history.replaceState(null, "", `/#invite=${TOKEN_B}`);
    const onboarding = mountApp(
      vi.fn<typeof fetch>(async (input) => {
        const base = workspaceBaseResponse(
          input,
          { ...REGULAR_USER, onboardingCompleted: false },
          false,
        );
        if (base !== null) {
          return base;
        }
        if (input === "/api/v1/pronounPresets?pageSize=100") {
          return jsonResponse(200, { pronounPresets: [], nextPageToken: "" });
        }
        throw new Error(`Unexpected fetch: ${String(input)}`);
      }),
    );
    await waitFor(() => {
      expect(getByTestId(onboarding.container, "onboarding-form")).not.toBeNull();
    });
    expect(window.location.hash).toBe("");
    const onboardingBanner = getByTestId(onboarding.container, "studio-invite-banner");
    expect(onboardingBanner.getAttribute("data-invite-status")).toBe("pending-onboarding");
    expect(onboardingBanner.getAttribute("role")).toBe("alert");
    expect(
      getByTestId(onboarding.container, "studio-invite-storage-warning").textContent,
    ).toContain("re-open the invite link after signing in");
    setItemSpy.mockRestore();
  });
});
