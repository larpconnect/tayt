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

const disposers: Array<() => void> = [];
const TOKEN_B = "ZyXwVuTsRqPoNmLkJiHgFeDcBa9876543210_-ZyXwV";
const INV_1_UUID = "01950000-0000-7000-8000-000000000101";
const INV_2_UUID = "01950000-0000-7000-8000-000000000102";
const INV_3_UUID = "01950000-0000-7000-8000-000000000103";
const INV_4_UUID = "01950000-0000-7000-8000-000000000104";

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

const INV_1: StudioInvite = {
  name: `studioInvites/${INV_1_UUID}`,
  state: "ACTIVE",
  label: "Page 1 Newest",
  createTime: "2026-12-29T12:00:00Z",
  expireTime: "2027-01-05T12:00:00Z",
};

const INV_2: StudioInvite = {
  name: `studioInvites/${INV_2_UUID}`,
  state: "ACTIVE",
  label: "Page 1 Second",
  createTime: "2026-12-29T11:00:00Z",
  expireTime: "2027-01-05T11:00:00Z",
};

const INV_3_OLDEST: StudioInvite = {
  name: `studioInvites/${INV_3_UUID}`,
  state: "ACTIVE",
  label: "Page 2 Older",
  createTime: "2026-12-28T10:00:00Z",
  expireTime: "2027-01-04T10:00:00Z",
};

const INV_3_OLDEST_REVOKED: StudioInvite = {
  ...INV_3_OLDEST,
  state: "REVOKED",
  revokeTime: "2026-12-29T12:10:00Z",
};

const INV_4_OLDER: StudioInvite = {
  name: `studioInvites/${INV_4_UUID}`,
  state: "ACTIVE",
  label: "Page 2 Oldest",
  createTime: "2026-12-27T10:00:00Z",
  expireTime: "2027-01-03T10:00:00Z",
};

const INV_3_MINTED: StudioInvite = {
  name: `studioInvites/${INV_3_UUID}`,
  state: "ACTIVE",
  label: "Freshly Minted",
  createTime: "2026-12-29T13:00:00Z",
  expireTime: "2027-01-05T13:00:00Z",
};

const INV_3_MINTED_REVOKED: StudioInvite = {
  ...INV_3_MINTED,
  state: "REVOKED",
  revokeTime: "2026-12-29T13:01:00Z",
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

function baseAdminResponse(input: Parameters<typeof fetch>[0]): Response | null {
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
        ownedStudioCount: 0,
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
    return jsonResponse(200, { studios: [], nextPageToken: "" });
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

describe("App Admin studio invites mintedVersions vs mutatedVersions merge races", () => {
  it("does not teleport a locally revoked Page-2 invite to index 0 when Page-1 refresh resolves", async () => {
    let page1Calls = 0;
    let inv3Revoked = false;
    const retryPage1Deferred = createDeferred<Response>();

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      const base = baseAdminResponse(input);
      if (base !== null) {
        return base;
      }
      if (input === "/api/v1/studioInvites?pageSize=20") {
        page1Calls += 1;
        if (page1Calls === 1) {
          return jsonResponse(200, { studioInvites: [INV_1, INV_2], nextPageToken: "tok2" });
        }
        return retryPage1Deferred.promise;
      }
      if (input === "/api/v1/studioInvites?pageSize=20&pageToken=tok2") {
        return jsonResponse(200, {
          studioInvites: [inv3Revoked ? INV_3_OLDEST_REVOKED : INV_3_OLDEST, INV_4_OLDER],
          nextPageToken: inv3Revoked ? "" : "tok3",
        });
      }
      if (input === "/api/v1/studioInvites?pageSize=20&pageToken=tok3") {
        return problemResponse(500, "Transient error loading page 3.", "/api/v1/studioInvites");
      }
      if (input === `/api/v1/studioInvites/${INV_3_UUID}:revoke` && init?.method === "POST") {
        inv3Revoked = true;
        return jsonResponse(200, INV_3_OLDEST_REVOKED);
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const { container } = mountApp(fetchMock);
    await waitFor(() => {
      expect(getAllByTestId(container, "studio-invite-list-item")).toHaveLength(2);
    });

    fireEvent.click(getByTestId(container, "studio-invites-next-page-button"));
    await waitFor(() => {
      expect(getAllByTestId(container, "studio-invite-list-item")).toHaveLength(4);
    });

    fireEvent.click(getByTestId(container, "studio-invites-next-page-button"));
    await waitFor(() => {
      expect(getByTestId(container, "retry-studio-invites-button")).not.toBeNull();
    });

    fireEvent.click(getByTestId(container, "retry-studio-invites-button"));
    await waitFor(() => {
      expect(page1Calls).toBe(2);
      expect(getByTestId(container, "studio-invites-loading")).not.toBeNull();
    });

    const revokeButtons = getAllByTestId(container, "revoke-studio-invite-button");
    fireEvent.click(revokeButtons[2] as HTMLElement);
    await waitFor(() => {
      const items = getAllByTestId(container, "studio-invite-list-item");
      expect(items[2]?.getAttribute("data-invite-state")).toBe("REVOKED");
    });

    retryPage1Deferred.resolve(
      jsonResponse(200, { studioInvites: [INV_1, INV_2], nextPageToken: "tok2" }),
    );
    await waitFor(() => {
      expect(queryByTestId(container, "studio-invites-loading")).toBeNull();
    });

    const page1Rows = getAllByTestId(container, "studio-invite-list-item");
    expect(page1Rows.map((row) => row.getAttribute("data-invite-id"))).toEqual([
      INV_1_UUID,
      INV_2_UUID,
    ]);
    expect(page1Rows.map((row) => row.getAttribute("data-invite-state"))).toEqual([
      "ACTIVE",
      "ACTIVE",
    ]);

    fireEvent.click(getByTestId(container, "studio-invites-next-page-button"));
    await waitFor(() => {
      expect(getAllByTestId(container, "studio-invite-list-item")).toHaveLength(4);
    });

    const allRows = getAllByTestId(container, "studio-invite-list-item");
    expect(allRows.map((row) => row.getAttribute("data-invite-id"))).toEqual([
      INV_1_UUID,
      INV_2_UUID,
      INV_3_UUID,
      INV_4_UUID,
    ]);
    expect(allRows.map((row) => row.getAttribute("data-invite-state"))).toEqual([
      "ACTIVE",
      "ACTIVE",
      "REVOKED",
      "ACTIVE",
    ]);
  });

  it("prepends an invite both minted and revoked during an in-flight Page-1 GET without duplicates", async () => {
    const initialPage1Deferred = createDeferred<Response>();

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      const base = baseAdminResponse(input);
      if (base !== null) {
        return base;
      }
      if (input === "/api/v1/studioInvites?pageSize=20") {
        return initialPage1Deferred.promise;
      }
      if (input === "/api/v1/studioInvites" && init?.method === "POST") {
        return jsonResponse(201, { studioInvite: INV_3_MINTED, inviteToken: TOKEN_B });
      }
      if (input === `/api/v1/studioInvites/${INV_3_UUID}:revoke` && init?.method === "POST") {
        return jsonResponse(200, INV_3_MINTED_REVOKED);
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

    fireEvent.click(getByTestId(container, "revoke-studio-invite-button"));
    await waitFor(() => {
      expect(
        getByTestId(container, "studio-invite-list-item").getAttribute("data-invite-state"),
      ).toBe("REVOKED");
    });

    initialPage1Deferred.resolve(
      jsonResponse(200, { studioInvites: [INV_1, INV_2], nextPageToken: "" }),
    );
    await waitFor(() => {
      expect(queryByTestId(container, "studio-invites-loading")).toBeNull();
    });

    const rows = getAllByTestId(container, "studio-invite-list-item");
    expect(rows.map((row) => row.getAttribute("data-invite-id"))).toEqual([
      INV_3_UUID,
      INV_1_UUID,
      INV_2_UUID,
    ]);
    expect(rows.map((row) => row.getAttribute("data-invite-state"))).toEqual([
      "REVOKED",
      "ACTIVE",
      "ACTIVE",
    ]);
  });
});
