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
import { App } from "./App.tsx";
import type { StudioInvite } from "./api/studioInviteClient.ts";
import { PENDING_STUDIO_INVITE_STORAGE_KEY } from "./api/studioInviteStorage.ts";

const disposers: Array<() => void> = [];
const TOKEN_A = "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789-_AbCdE";
const TOKEN_B = "ZyXwVuTsRqPoNmLkJiHgFeDcBa9876543210_-ZyXwV";
const INVITE_UUID_1 = "01950000-0000-7000-8000-000000000031";
const INVITE_UUID_2 = "01950000-0000-7000-8000-000000000032";
const INVITE_UUID_3 = "01950000-0000-7000-8000-000000000033";

const ADMIN_USER = {
  id: "550e8400-e29b-41d4-a716-446655440000",
  displayName: "Ada Lovelace",
  primaryEmail: "ada@example.com",
  onboardingCompleted: true,
  instanceAdmin: true,
};

const SAMPLE_PROFILE = {
  name: `users/${ADMIN_USER.id}/profile`,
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

const INVITE_1_REDEEMED: StudioInvite = {
  ...INVITE_1,
  state: "REDEEMED",
  redeemTime: "2026-12-29T11:00:00Z",
  redeemedStudio: SAMPLE_STUDIO.name,
  redeemedStudioAlias: SAMPLE_STUDIO.alias,
};

const INVITE_2: StudioInvite = {
  name: `studioInvites/${INVITE_UUID_2}`,
  state: "ACTIVE",
  label: "Cohort Beta",
  createTime: "2026-12-28T10:00:00Z",
  expireTime: "2027-01-04T10:00:00Z",
};

const INVITE_3: StudioInvite = {
  name: `studioInvites/${INVITE_UUID_3}`,
  state: "ACTIVE",
  label: "Fresh Mint",
  createTime: "2026-12-29T12:00:00Z",
  expireTime: "2027-01-05T12:00:00Z",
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

function jsonResponse(status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

function baseAdminResponse(
  input: Parameters<typeof fetch>[0],
  ownedStudioCount = 0,
  studios: readonly (typeof SAMPLE_STUDIO)[] = [],
): Response | null {
  if (input === "/healthz") {
    return jsonResponse(200, { status: "UP" });
  }
  if (input === "/api/auth/session") {
    return jsonResponse(200, {
      authenticated: true,
      googleLoginEnabled: true,
      user: ADMIN_USER,
      studioRegistration: {
        mode: "INVITE_ONLY",
        maxOwnedStudiosPerUser: 3,
        ownedStudioCount,
        canCreateStudio: true,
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
    return jsonResponse(200, { studios, nextPageToken: "" });
  }
  if (input === "/api/v1/studioRequests?state=PENDING&pageSize=20") {
    return jsonResponse(200, { studioRequests: [] });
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

function submitSelfRedeemStudio(container: HTMLDivElement): void {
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

describe("App Admin studio invites per-item mutation merge and supersede guards", () => {
  it("merges fresh server REDEEMED state and authoritative nextPageToken while preserving concurrent mint and revoke", async () => {
    window.sessionStorage.setItem(PENDING_STUDIO_INVITE_STORAGE_KEY, TOKEN_A);
    let listCalls = 0;
    let redeemed = false;
    const refreshGet = createDeferred<Response>();

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      const base = baseAdminResponse(input, redeemed ? 1 : 0, redeemed ? [SAMPLE_STUDIO] : []);
      if (base !== null) {
        return base;
      }
      if (input === "/api/v1/studioInvites:inspect" && init?.method === "POST") {
        return jsonResponse(200, { status: "USABLE", expireTime: "2027-01-05T10:00:00Z" });
      }
      if (input === "/api/v1/studios" && init?.method === "POST") {
        redeemed = true;
        return jsonResponse(201, SAMPLE_STUDIO);
      }
      if (input === "/api/v1/studioInvites?pageSize=20") {
        listCalls += 1;
        if (listCalls === 1) {
          return jsonResponse(200, { studioInvites: [INVITE_1, INVITE_2], nextPageToken: "tok2" });
        }
        return refreshGet.promise;
      }
      if (input === "/api/v1/studioInvites" && init?.method === "POST") {
        return jsonResponse(201, { studioInvite: INVITE_3, inviteToken: TOKEN_B });
      }
      if (input === `/api/v1/studioInvites/${INVITE_UUID_2}:revoke` && init?.method === "POST") {
        return jsonResponse(200, {
          ...INVITE_2,
          state: "REVOKED",
          revokeTime: "2026-12-29T12:05:00Z",
        });
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const { container } = mountApp(fetchMock);
    await waitFor(() => {
      expect(getAllByTestId(container, "studio-invite-list-item")).toHaveLength(2);
      expect(getByTestId(container, "studio-invites-next-page-button")).not.toBeNull();
      expect(
        getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status"),
      ).toBe("USABLE");
    });

    submitSelfRedeemStudio(container);
    await waitFor(() => {
      expect(listCalls).toBe(2);
      expect(getByTestId(container, "studio-invites-loading")).not.toBeNull();
    });

    fireEvent.click(getByTestId(container, "create-studio-invite-toggle"));
    flush();
    fireEvent.submit(getByTestId(container, "create-studio-invite-form"));
    await waitFor(() => {
      expect(getAllByTestId(container, "studio-invite-list-item")).toHaveLength(3);
    });

    const revokeButtons = getAllByTestId(container, "revoke-studio-invite-button");
    fireEvent.click(revokeButtons[2] as HTMLElement);
    await waitFor(() => {
      const items = getAllByTestId(container, "studio-invite-list-item");
      expect(items[2]?.getAttribute("data-invite-state")).toBe("REVOKED");
    });

    refreshGet.resolve(
      jsonResponse(200, { studioInvites: [INVITE_1_REDEEMED, INVITE_2], nextPageToken: "" }),
    );
    await waitFor(() => {
      expect(queryByTestId(container, "studio-invites-loading")).toBeNull();
    });

    const rows = getAllByTestId(container, "studio-invite-list-item");
    expect(rows.map((row) => row.getAttribute("data-invite-id"))).toEqual([
      INVITE_UUID_3,
      INVITE_UUID_1,
      INVITE_UUID_2,
    ]);
    expect(rows.map((row) => row.getAttribute("data-invite-state"))).toEqual([
      "ACTIVE",
      "REDEEMED",
      "REVOKED",
    ]);
    expect(getByTestId(container, "studio-invite-redeemed-studio-alias").textContent).toContain(
      "cobalt-guild",
    );
    expect(queryByTestId(container, "studio-invites-next-page-button")).toBeNull();
  });

  it("discards stale initial GET when a newer self-redemption refresh GET settles first", async () => {
    window.sessionStorage.setItem(PENDING_STUDIO_INVITE_STORAGE_KEY, TOKEN_A);
    let listCalls = 0;
    let redeemed = false;
    const initialGet = createDeferred<Response>();

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      const base = baseAdminResponse(input, redeemed ? 1 : 0, redeemed ? [SAMPLE_STUDIO] : []);
      if (base !== null) {
        return base;
      }
      if (input === "/api/v1/studioInvites:inspect" && init?.method === "POST") {
        return jsonResponse(200, { status: "USABLE", expireTime: "2027-01-05T10:00:00Z" });
      }
      if (input === "/api/v1/studios" && init?.method === "POST") {
        redeemed = true;
        return jsonResponse(201, SAMPLE_STUDIO);
      }
      if (input === "/api/v1/studioInvites?pageSize=20") {
        listCalls += 1;
        if (listCalls === 1) {
          return initialGet.promise;
        }
        return jsonResponse(200, { studioInvites: [INVITE_1_REDEEMED], nextPageToken: "" });
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const { container } = mountApp(fetchMock);
    await waitFor(() => {
      expect(getByTestId(container, "studio-invites-loading")).not.toBeNull();
      expect(
        getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status"),
      ).toBe("USABLE");
    });

    submitSelfRedeemStudio(container);
    await waitFor(() => {
      expect(listCalls).toBe(2);
      expect(queryByTestId(container, "studio-invites-loading")).toBeNull();
      expect(
        getByTestId(container, "studio-invite-list-item").getAttribute("data-invite-state"),
      ).toBe("REDEEMED");
    });

    initialGet.resolve(jsonResponse(200, { studioInvites: [INVITE_1], nextPageToken: "tok-old" }));
    await Promise.resolve();
    await Promise.resolve();
    flush();

    expect(
      getByTestId(container, "studio-invite-list-item").getAttribute("data-invite-state"),
    ).toBe("REDEEMED");
    expect(getByTestId(container, "studio-invite-redeemed-studio-alias").textContent).toContain(
      "cobalt-guild",
    );
    expect(queryByTestId(container, "studio-invites-next-page-button")).toBeNull();
  });

  it("discards stale page-2 GET when a newer self-redemption refresh GET supersedes it", async () => {
    window.sessionStorage.setItem(PENDING_STUDIO_INVITE_STORAGE_KEY, TOKEN_A);
    let listCalls = 0;
    let redeemed = false;
    const page2Get = createDeferred<Response>();

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      const base = baseAdminResponse(input, redeemed ? 1 : 0, redeemed ? [SAMPLE_STUDIO] : []);
      if (base !== null) {
        return base;
      }
      if (input === "/api/v1/studioInvites:inspect" && init?.method === "POST") {
        return jsonResponse(200, { status: "USABLE", expireTime: "2027-01-05T10:00:00Z" });
      }
      if (input === "/api/v1/studios" && init?.method === "POST") {
        redeemed = true;
        return jsonResponse(201, SAMPLE_STUDIO);
      }
      if (input === "/api/v1/studioInvites?pageSize=20") {
        listCalls += 1;
        if (listCalls === 1) {
          return jsonResponse(200, { studioInvites: [INVITE_1], nextPageToken: "tok2" });
        }
        return jsonResponse(200, { studioInvites: [INVITE_1_REDEEMED], nextPageToken: "" });
      }
      if (input === "/api/v1/studioInvites?pageSize=20&pageToken=tok2") {
        return page2Get.promise;
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const { container } = mountApp(fetchMock);
    await waitFor(() => {
      expect(getByTestId(container, "studio-invites-next-page-button")).not.toBeNull();
      expect(
        getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status"),
      ).toBe("USABLE");
    });

    fireEvent.click(getByTestId(container, "studio-invites-next-page-button"));
    flush();

    submitSelfRedeemStudio(container);
    await waitFor(() => {
      expect(listCalls).toBe(2);
      expect(
        getByTestId(container, "studio-invite-list-item").getAttribute("data-invite-state"),
      ).toBe("REDEEMED");
      expect(queryByTestId(container, "studio-invites-next-page-button")).toBeNull();
    });

    page2Get.resolve(jsonResponse(200, { studioInvites: [INVITE_2], nextPageToken: "tok3" }));
    await Promise.resolve();
    await Promise.resolve();
    flush();

    const rows = getAllByTestId(container, "studio-invite-list-item");
    expect(rows).toHaveLength(1);
    expect(rows[0]?.getAttribute("data-invite-id")).toBe(INVITE_UUID_1);
    expect(rows[0]?.getAttribute("data-invite-state")).toBe("REDEEMED");
    expect(queryByTestId(container, "studio-invites-next-page-button")).toBeNull();
  });
});
