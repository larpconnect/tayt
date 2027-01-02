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
const INVITE_UUID_1 = "01950000-0000-7000-8000-000000000021";
const INVITE_UUID_2 = "01950000-0000-7000-8000-000000000022";
const INVITE_UUID_3 = "01950000-0000-7000-8000-000000000023";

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

afterEach(() => {
  while (disposers.length > 0) {
    disposers.pop()?.();
  }
  window.sessionStorage.clear();
  window.history.replaceState(null, "", "/");
  vi.restoreAllMocks();
});

describe("App Admin studio invites refresh, dismissal, and listVersion race hardening", () => {
  it("refreshes Admin invites after self-redemption and dismisses MintedStudioInvitePanel only when revoking that invite", async () => {
    window.sessionStorage.setItem(PENDING_STUDIO_INVITE_STORAGE_KEY, TOKEN_A);
    let redeemed = false;
    let listCalls = 0;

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
        const firstInvite: StudioInvite = redeemed
          ? {
              ...INVITE_1,
              state: "REDEEMED",
              redeemTime: "2026-12-29T11:00:00Z",
              redeemedStudio: SAMPLE_STUDIO.name,
              redeemedStudioAlias: SAMPLE_STUDIO.alias,
            }
          : INVITE_1;
        return jsonResponse(200, { studioInvites: [firstInvite, INVITE_2], nextPageToken: "" });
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
      if (input === `/api/v1/studioInvites/${INVITE_UUID_3}:revoke` && init?.method === "POST") {
        return jsonResponse(200, {
          ...INVITE_3,
          state: "REVOKED",
          revokeTime: "2026-12-29T12:06:00Z",
        });
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const { container } = mountApp(fetchMock);
    await waitFor(() => {
      expect(getAllByTestId(container, "studio-invite-list-item")).toHaveLength(2);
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
      expect(listCalls).toBe(2);
      const firstRow = getAllByTestId(container, "studio-invite-list-item")[0];
      expect(firstRow?.getAttribute("data-invite-state")).toBe("REDEEMED");
      expect(getByTestId(container, "studio-invite-redeemed-studio-alias").textContent).toContain(
        "cobalt-guild",
      );
    });

    fireEvent.click(getByTestId(container, "create-studio-invite-toggle"));
    flush();
    fireEvent.submit(getByTestId(container, "create-studio-invite-form"));
    await waitFor(() => {
      expect(getByTestId(container, "minted-studio-invite-panel")).not.toBeNull();
    });

    const revokeButtonsBefore = getAllByTestId(container, "revoke-studio-invite-button");
    fireEvent.click(revokeButtonsBefore[1] as HTMLElement);
    await waitFor(() => {
      const items = getAllByTestId(container, "studio-invite-list-item");
      expect(items[2]?.getAttribute("data-invite-state")).toBe("REVOKED");
    });
    expect(getByTestId(container, "minted-studio-invite-panel")).not.toBeNull();

    fireEvent.click(getByTestId(container, "revoke-studio-invite-button"));
    await waitFor(() => {
      expect(queryByTestId(container, "minted-studio-invite-panel")).toBeNull();
      const items = getAllByTestId(container, "studio-invite-list-item");
      expect(items[0]?.getAttribute("data-invite-state")).toBe("REVOKED");
    });
  });

  it("prevents slower in-flight initial GET from clobbering a faster POST mint", async () => {
    const initialGet = createDeferred<Response>();

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      const base = baseAdminResponse(input);
      if (base !== null) {
        return base;
      }
      if (input === "/api/v1/studioInvites?pageSize=20") {
        return initialGet.promise;
      }
      if (input === "/api/v1/studioInvites" && init?.method === "POST") {
        return jsonResponse(201, { studioInvite: INVITE_3, inviteToken: TOKEN_B });
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const { container } = mountApp(fetchMock);
    await waitFor(() => {
      expect(getByTestId(container, "studio-invites-loading")).not.toBeNull();
    });

    fireEvent.click(getByTestId(container, "create-studio-invite-toggle"));
    flush();
    fireEvent.submit(getByTestId(container, "create-studio-invite-form"));
    await waitFor(() => {
      expect(getAllByTestId(container, "studio-invite-list-item")).toHaveLength(1);
    });

    initialGet.resolve(jsonResponse(200, { studioInvites: [INVITE_1], nextPageToken: "tok2" }));
    await waitFor(() => {
      expect(queryByTestId(container, "studio-invites-loading")).toBeNull();
      const ids = getAllByTestId(container, "studio-invite-list-item").map((el) =>
        el.getAttribute("data-invite-id"),
      );
      expect(ids).toEqual([INVITE_UUID_3, INVITE_UUID_1]);
      expect(getByTestId(container, "studio-invites-next-page-button")).not.toBeNull();
    });
  });

  it("prevents slower retry GET from flipping a faster :revoke back to ACTIVE or showing stale failure error", async () => {
    let listCalls = 0;
    const slowRefresh = createDeferred<Response>();
    const slowFailingGet = createDeferred<Response>();

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      const base = baseAdminResponse(input);
      if (base !== null) {
        return base;
      }
      if (input === "/api/v1/studioInvites?pageSize=20") {
        listCalls += 1;
        if (listCalls === 1) {
          return jsonResponse(200, { studioInvites: [INVITE_1], nextPageToken: "tok2" });
        }
        if (listCalls === 2) {
          return slowRefresh.promise;
        }
        return slowFailingGet.promise;
      }
      if (input === "/api/v1/studioInvites?pageSize=20&pageToken=tok2") {
        return problemResponse(500, "Page load failed.", "/api/v1/studioInvites");
      }
      if (input === `/api/v1/studioInvites/${INVITE_UUID_1}:revoke` && init?.method === "POST") {
        return jsonResponse(200, {
          ...INVITE_1,
          state: "REVOKED",
          revokeTime: "2026-12-29T12:15:00Z",
        });
      }
      if (input === "/api/v1/studioInvites" && init?.method === "POST") {
        return jsonResponse(201, { studioInvite: INVITE_3, inviteToken: TOKEN_B });
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const { container } = mountApp(fetchMock);
    await waitFor(() => {
      expect(getByTestId(container, "studio-invites-next-page-button")).not.toBeNull();
    });

    fireEvent.click(getByTestId(container, "studio-invites-next-page-button"));
    await waitFor(() => {
      expect(getByTestId(container, "retry-studio-invites-button")).not.toBeNull();
    });

    fireEvent.click(getByTestId(container, "retry-studio-invites-button"));
    await waitFor(() => {
      expect(getByTestId(container, "studio-invites-loading")).not.toBeNull();
    });

    fireEvent.click(getByTestId(container, "revoke-studio-invite-button"));
    await waitFor(() => {
      expect(
        getByTestId(container, "studio-invite-list-item").getAttribute("data-invite-state"),
      ).toBe("REVOKED");
    });

    slowRefresh.resolve(jsonResponse(200, { studioInvites: [INVITE_1], nextPageToken: "tok2" }));
    await waitFor(() => {
      expect(queryByTestId(container, "studio-invites-loading")).toBeNull();
    });
    expect(
      getByTestId(container, "studio-invite-list-item").getAttribute("data-invite-state"),
    ).toBe("REVOKED");

    fireEvent.click(getByTestId(container, "studio-invites-next-page-button"));
    await waitFor(() => {
      expect(getByTestId(container, "retry-studio-invites-button")).not.toBeNull();
    });
    fireEvent.click(getByTestId(container, "retry-studio-invites-button"));
    await waitFor(() => {
      expect(getByTestId(container, "studio-invites-loading")).not.toBeNull();
    });

    fireEvent.click(getByTestId(container, "create-studio-invite-toggle"));
    flush();
    fireEvent.submit(getByTestId(container, "create-studio-invite-form"));
    await waitFor(() => {
      expect(getAllByTestId(container, "studio-invite-list-item")).toHaveLength(2);
    });

    slowFailingGet.resolve(problemResponse(500, "Stale failure", "/api/v1/studioInvites"));
    await waitFor(() => {
      expect(queryByTestId(container, "studio-invites-loading")).toBeNull();
    });
    expect(queryByTestId(container, "studio-invites-error")).toBeNull();
  });

  it("refreshes stale ACTIVE rows on 409 and 404 :revoke responses while preserving revokeError", async () => {
    let listCalls = 0;
    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      const base = baseAdminResponse(input);
      if (base !== null) {
        return base;
      }
      if (input === "/api/v1/studioInvites?pageSize=20") {
        listCalls += 1;
        if (listCalls === 1) {
          return jsonResponse(200, { studioInvites: [INVITE_1, INVITE_2], nextPageToken: "" });
        }
        if (listCalls === 2) {
          return jsonResponse(200, {
            studioInvites: [
              {
                ...INVITE_1,
                state: "REDEEMED",
                redeemTime: "2026-12-29T12:20:00Z",
                redeemedStudio: SAMPLE_STUDIO.name,
                redeemedStudioAlias: SAMPLE_STUDIO.alias,
              },
              INVITE_2,
            ],
            nextPageToken: "",
          });
        }
        return jsonResponse(200, {
          studioInvites: [
            {
              ...INVITE_1,
              state: "REDEEMED",
              redeemTime: "2026-12-29T12:20:00Z",
              redeemedStudio: SAMPLE_STUDIO.name,
              redeemedStudioAlias: SAMPLE_STUDIO.alias,
            },
          ],
          nextPageToken: "",
        });
      }
      if (input === `/api/v1/studioInvites/${INVITE_UUID_1}:revoke` && init?.method === "POST") {
        return problemResponse(
          409,
          "Studio invite was already redeemed.",
          `/api/v1/studioInvites/${INVITE_UUID_1}:revoke`,
        );
      }
      if (input === `/api/v1/studioInvites/${INVITE_UUID_2}:revoke` && init?.method === "POST") {
        return problemResponse(
          404,
          "Studio invite was not found.",
          `/api/v1/studioInvites/${INVITE_UUID_2}:revoke`,
        );
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const { container } = mountApp(fetchMock);
    await waitFor(() => {
      expect(getAllByTestId(container, "studio-invite-list-item")).toHaveLength(2);
    });

    const initialRevokeButtons = getAllByTestId(container, "revoke-studio-invite-button");
    fireEvent.click(initialRevokeButtons[0] as HTMLElement);
    await waitFor(() => {
      expect(listCalls).toBe(2);
      const rows = getAllByTestId(container, "studio-invite-list-item");
      expect(rows[0]?.getAttribute("data-invite-state")).toBe("REDEEMED");
      expect(getByTestId(container, "revoke-studio-invite-error").textContent).toBe(
        "Studio invite was already redeemed.",
      );
    });

    fireEvent.click(getByTestId(container, "revoke-studio-invite-button"));
    await waitFor(() => {
      expect(listCalls).toBe(3);
      expect(getAllByTestId(container, "studio-invite-list-item")).toHaveLength(1);
      expect(getByTestId(container, "revoke-studio-invite-error").textContent).toBe(
        "Studio invite was not found.",
      );
    });
  });
});
