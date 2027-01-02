import { render } from "@solidjs/web";
import { fireEvent, getByTestId, queryByTestId, waitFor } from "@testing-library/dom";
import { flush } from "solid-js";
import { afterEach, describe, expect, it, vi } from "vitest";
import { App } from "./App.tsx";
import { PENDING_STUDIO_INVITE_STORAGE_KEY } from "./api/studioInviteStorage.ts";

const disposers: Array<() => void> = [];
const TOKEN_A = "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789-_AbCdE";
const TOKEN_B = "ZyXwVuTsRqPoNmLkJiHgFeDcBa9876543210_-ZyXwV";

const REGULAR_USER = {
  id: "550e8400-e29b-41d4-a716-446655440000",
  displayName: "Ada Lovelace",
  primaryEmail: "ada@example.com",
  onboardingCompleted: true,
  instanceAdmin: false,
};

const ONBOARDING_USER = { ...REGULAR_USER, onboardingCompleted: false };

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
        canCreateStudio: false,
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
  if (input === "/api/v1/pronounPresets?pageSize=100") {
    return jsonResponse(200, { pronounPresets: [], nextPageToken: "" });
  }
  return null;
}

function createDeferred<T>(): {
  readonly promise: Promise<T>;
  readonly resolve: (value: T) => void;
} {
  let resolveFn: (value: T) => void = () => {};
  const promise = new Promise<T>((resolve) => {
    resolveFn = resolve;
  });
  return { promise, resolve: resolveFn };
}

function dispatchHash(urlWithHash: string): void {
  window.history.replaceState(null, "", urlWithHash);
  window.dispatchEvent(new HashChangeEvent("hashchange"));
  flush();
}

function submitCreateStudio(container: HTMLDivElement): void {
  fireEvent.click(getByTestId(container, "create-studio-toggle"));
  flush();
  fireEvent.input(getByTestId(container, "studio-display-name-input"), {
    target: { value: "Cobalt Guild" },
  });
  flush();
  fireEvent.submit(getByTestId(container, "create-studio-form"));
}

afterEach(() => {
  while (disposers.length > 0) {
    disposers.pop()?.();
  }
  window.sessionStorage.clear();
  window.history.replaceState(null, "", "/");
  vi.restoreAllMocks();
});

describe("App studio invite inspectSequence and failing-logout hashchange race hardening", () => {
  it("prevents an older in-flight :inspect(TOKEN_A) from overwriting a newer REVOKED status", async () => {
    window.sessionStorage.setItem(PENDING_STUDIO_INVITE_STORAGE_KEY, TOKEN_A);
    let inspectCalls = 0;
    const firstInspect = createDeferred<Response>();

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      const base = workspaceBaseResponse(input, REGULAR_USER);
      if (base !== null) {
        return base;
      }
      if (input === "/api/v1/studioInvites:inspect" && init?.method === "POST") {
        inspectCalls += 1;
        if (inspectCalls === 1) {
          return firstInspect.promise;
        }
        return jsonResponse(200, { status: "REVOKED" });
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const { container } = mountApp(fetchMock);
    await waitFor(() => {
      expect(inspectCalls).toBe(1);
      expect(
        getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status"),
      ).toBe("inspecting");
    });

    dispatchHash(`/#invite=${TOKEN_A}`);
    await waitFor(() => {
      expect(inspectCalls).toBe(2);
      expect(
        getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status"),
      ).toBe("REVOKED");
    });
    expect(queryByTestId(container, "create-studio-toggle")).toBeNull();

    firstInspect.resolve(
      jsonResponse(200, { status: "USABLE", expireTime: "2027-01-05T10:00:00Z" }),
    );
    await Promise.resolve();
    await Promise.resolve();
    flush();

    expect(getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status")).toBe(
      "REVOKED",
    );
    expect(queryByTestId(container, "create-studio-toggle")).toBeNull();
  });

  it("does not resurrect dismissed invite banner when in-flight quiet :inspect resolves USABLE", async () => {
    window.sessionStorage.setItem(PENDING_STUDIO_INVITE_STORAGE_KEY, TOKEN_A);
    let inspectCalls = 0;
    const quietInspect = createDeferred<Response>();

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      const base = workspaceBaseResponse(input, REGULAR_USER);
      if (base !== null) {
        return base;
      }
      if (input === "/api/v1/studioInvites:inspect" && init?.method === "POST") {
        inspectCalls += 1;
        if (inspectCalls === 1) {
          return jsonResponse(200, { status: "USABLE", expireTime: "2027-01-05T10:00:00Z" });
        }
        return quietInspect.promise;
      }
      if (input === "/api/v1/studios" && init?.method === "POST") {
        return problemResponse(409, "Studio alias is already in use.", "/api/v1/studios");
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const { container } = mountApp(fetchMock);
    await waitFor(() => {
      expect(
        getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status"),
      ).toBe("USABLE");
    });

    submitCreateStudio(container);

    await waitFor(() => {
      expect(inspectCalls).toBe(2);
    });

    fireEvent.click(getByTestId(container, "studio-invite-dismiss-button"));
    flush();
    expect(queryByTestId(container, "studio-invite-banner")).toBeNull();

    quietInspect.resolve(
      jsonResponse(200, { status: "USABLE", expireTime: "2027-01-05T10:00:00Z" }),
    );
    await Promise.resolve();
    await Promise.resolve();
    flush();

    expect(queryByTestId(container, "studio-invite-banner")).toBeNull();
    expect(window.sessionStorage.getItem(PENDING_STUDIO_INVITE_STORAGE_KEY)).toBeNull();
  });

  it("ignores stale 401 from an in-flight quiet :inspect after the user dismisses the invite", async () => {
    window.sessionStorage.setItem(PENDING_STUDIO_INVITE_STORAGE_KEY, TOKEN_A);
    let inspectCalls = 0;
    const quietInspect = createDeferred<Response>();

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      const base = workspaceBaseResponse(input, REGULAR_USER);
      if (base !== null) {
        return base;
      }
      if (input === "/api/v1/studioInvites:inspect" && init?.method === "POST") {
        inspectCalls += 1;
        if (inspectCalls === 1) {
          return jsonResponse(200, { status: "USABLE", expireTime: "2027-01-05T10:00:00Z" });
        }
        return quietInspect.promise;
      }
      if (input === "/api/v1/studios" && init?.method === "POST") {
        return problemResponse(409, "Studio alias is already in use.", "/api/v1/studios");
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const { container } = mountApp(fetchMock);
    await waitFor(() => {
      expect(
        getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status"),
      ).toBe("USABLE");
    });

    submitCreateStudio(container);

    await waitFor(() => {
      expect(inspectCalls).toBe(2);
    });

    fireEvent.click(getByTestId(container, "studio-invite-dismiss-button"));
    flush();
    expect(queryByTestId(container, "studio-invite-banner")).toBeNull();

    quietInspect.resolve(problemResponse(401, "Session expired.", "/api/v1/studioInvites:inspect"));
    await Promise.resolve();
    await Promise.resolve();
    flush();

    expect(queryByTestId(container, "studio-invite-banner")).toBeNull();
    expect(queryByTestId(container, "signed-out-view")).toBeNull();
  });

  it("automatically inspects a pending-auth invite captured via hashchange during a failing logout", async () => {
    const logoutDeferred = createDeferred<Response>();
    const inspectedTokens: string[] = [];

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      const base = workspaceBaseResponse(input, REGULAR_USER);
      if (base !== null) {
        return base;
      }
      if (input === "/api/auth/logout" && init?.method === "POST") {
        return logoutDeferred.promise;
      }
      if (input === "/api/v1/studioInvites:inspect" && init?.method === "POST") {
        const body = JSON.parse(String(init.body)) as { inviteToken: string };
        inspectedTokens.push(body.inviteToken);
        return jsonResponse(200, { status: "USABLE", expireTime: "2027-01-05T10:00:00Z" });
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const { container } = mountApp(fetchMock);
    await waitFor(() => {
      expect(getByTestId(container, "logout-button")).not.toBeNull();
    });

    fireEvent.click(getByTestId(container, "logout-button"));
    flush();

    dispatchHash(`/#invite=${TOKEN_B}`);
    expect(window.location.hash).toBe("");
    expect(window.sessionStorage.getItem(PENDING_STUDIO_INVITE_STORAGE_KEY)).toBe(TOKEN_B);
    expect(inspectedTokens).toEqual([]);

    logoutDeferred.resolve(problemResponse(500, "Logout failed.", "/api/auth/logout"));
    await waitFor(() => {
      expect(inspectedTokens).toEqual([TOKEN_B]);
      expect(
        getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status"),
      ).toBe("USABLE");
    });
    expect(getByTestId(container, "create-studio-toggle")).not.toBeNull();
  });

  it("keeps pending-onboarding status without inspecting when hashchange arrives during failing onboarding logout", async () => {
    const logoutDeferred = createDeferred<Response>();
    let inspectCalls = 0;

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      const base = workspaceBaseResponse(input, ONBOARDING_USER);
      if (base !== null) {
        return base;
      }
      if (input === "/api/auth/logout" && init?.method === "POST") {
        return logoutDeferred.promise;
      }
      if (input === "/api/v1/studioInvites:inspect" && init?.method === "POST") {
        inspectCalls += 1;
        return jsonResponse(200, { status: "USABLE", expireTime: "2027-01-05T10:00:00Z" });
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const { container } = mountApp(fetchMock);
    await waitFor(() => {
      expect(getByTestId(container, "onboarding-form")).not.toBeNull();
    });

    fireEvent.click(getByTestId(container, "logout-button"));
    flush();

    dispatchHash(`/#invite=${TOKEN_B}`);
    expect(getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status")).toBe(
      "pending-onboarding",
    );

    logoutDeferred.resolve(problemResponse(500, "Logout failed.", "/api/auth/logout"));
    await waitFor(() => {
      expect(getByTestId(container, "logout-error")).not.toBeNull();
    });
    expect(getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status")).toBe(
      "pending-onboarding",
    );
    expect(inspectCalls).toBe(0);
  });

  it("does not deadlock in-flight :inspect(TOKEN_B) when stale POST /api/v1/studios(TOKEN_A) fails with 409", async () => {
    window.sessionStorage.setItem(PENDING_STUDIO_INVITE_STORAGE_KEY, TOKEN_A);
    const inspectedTokens: string[] = [];
    const createStudioDeferred = createDeferred<Response>();
    const inspectBDeferred = createDeferred<Response>();

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      const base = workspaceBaseResponse(input, REGULAR_USER);
      if (base !== null) {
        return base;
      }
      if (input === "/api/v1/studioInvites:inspect" && init?.method === "POST") {
        const body = JSON.parse(String(init.body)) as { inviteToken: string };
        inspectedTokens.push(body.inviteToken);
        if (body.inviteToken === TOKEN_B) {
          return inspectBDeferred.promise;
        }
        return jsonResponse(200, { status: "USABLE", expireTime: "2027-01-05T10:00:00Z" });
      }
      if (input === "/api/v1/studios" && init?.method === "POST") {
        return createStudioDeferred.promise;
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const { container } = mountApp(fetchMock);
    await waitFor(() => {
      expect(
        getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status"),
      ).toBe("USABLE");
    });

    submitCreateStudio(container);
    dispatchHash(`/#invite=${TOKEN_B}`);
    await waitFor(() => {
      expect(inspectedTokens).toEqual([TOKEN_A, TOKEN_B]);
      expect(
        getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status"),
      ).toBe("inspecting");
    });

    createStudioDeferred.resolve(
      problemResponse(409, "Studio alias is already in use.", "/api/v1/studios"),
    );
    await Promise.resolve();
    await Promise.resolve();
    flush();

    expect(inspectedTokens).toEqual([TOKEN_A, TOKEN_B]);

    inspectBDeferred.resolve(
      jsonResponse(200, { status: "USABLE", expireTime: "2027-01-06T10:00:00Z" }),
    );
    await waitFor(() => {
      expect(
        getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status"),
      ).toBe("USABLE");
    });
    expect(window.sessionStorage.getItem(PENDING_STUDIO_INVITE_STORAGE_KEY)).toBe(TOKEN_B);
    expect((getByTestId(container, "create-studio-toggle") as HTMLButtonElement).disabled).toBe(
      false,
    );
  });

  it("preserves replacement TOKEN_B in sessionStorage and banner when stale POST /api/v1/studios(TOKEN_A) resolves 201", async () => {
    window.sessionStorage.setItem(PENDING_STUDIO_INVITE_STORAGE_KEY, TOKEN_A);
    const inspectedTokens: string[] = [];
    const createStudioDeferred = createDeferred<Response>();
    let studioCreated = false;

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      if (input === "/api/v1/studios?mine=true&pageSize=100") {
        return jsonResponse(200, {
          studios: studioCreated ? [SAMPLE_STUDIO] : [],
          nextPageToken: "",
        });
      }
      const base = workspaceBaseResponse(input, REGULAR_USER);
      if (base !== null) {
        return base;
      }
      if (input === "/api/v1/studioInvites:inspect" && init?.method === "POST") {
        const body = JSON.parse(String(init.body)) as { inviteToken: string };
        inspectedTokens.push(body.inviteToken);
        return jsonResponse(200, { status: "USABLE", expireTime: "2027-01-06T10:00:00Z" });
      }
      if (input === "/api/v1/studios" && init?.method === "POST") {
        return createStudioDeferred.promise;
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const { container } = mountApp(fetchMock);
    await waitFor(() => {
      expect(
        getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status"),
      ).toBe("USABLE");
    });

    submitCreateStudio(container);
    dispatchHash(`/#invite=${TOKEN_B}`);
    await waitFor(() => {
      expect(inspectedTokens).toEqual([TOKEN_A, TOKEN_B]);
      expect(
        getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status"),
      ).toBe("USABLE");
    });

    studioCreated = true;
    createStudioDeferred.resolve(jsonResponse(201, SAMPLE_STUDIO));
    await waitFor(() => {
      expect(getByTestId(container, "studio-list-item")).not.toBeNull();
    });

    expect(window.sessionStorage.getItem(PENDING_STUDIO_INVITE_STORAGE_KEY)).toBe(TOKEN_B);
    expect(getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status")).toBe(
      "USABLE",
    );
  });
});
