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

const VALID_TOKEN = "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789-_AbCdE";
const SECOND_TOKEN = "ZyXwVuTsRqPoNmLkJiHgFeDcBa9876543210_-ZyXwV";
const INVITE_UUID_1 = "01950000-0000-7000-8000-000000000001";
const INVITE_UUID_2 = "01950000-0000-7000-8000-000000000002";

const INSTANCE_ADMIN_USER = {
  id: "550e8400-e29b-41d4-a716-446655440000",
  displayName: "Ada Lovelace",
  primaryEmail: "ada@example.com",
  onboardingCompleted: true,
  instanceAdmin: true,
};

const SAMPLE_PROFILE = {
  name: `users/${INSTANCE_ADMIN_USER.id}/profile`,
  displayName: "Ada Lovelace",
  updateTime: "2026-12-29T10:00:00Z",
};

const INVITE_1: StudioInvite = {
  name: `studioInvites/${INVITE_UUID_1}`,
  state: "ACTIVE",
  label: "Launch Guild Invite",
  restrictedEmail: "founder@example.org",
  createTime: "2026-12-29T10:00:00Z",
  expireTime: "2027-01-05T10:00:00Z",
};

const INVITE_2: StudioInvite = {
  name: `studioInvites/${INVITE_UUID_2}`,
  state: "REDEEMED",
  createTime: "2026-12-28T10:00:00Z",
  expireTime: "2027-01-04T10:00:00Z",
  redeemTime: "2026-12-28T12:00:00Z",
  redeemedStudio: "studios/550e8400-e29b-41d4-a716-446655440010",
  redeemedStudioAlias: "cobalt-guild",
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
      user: INSTANCE_ADMIN_USER,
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

function abortablePendingResponse(signal?: AbortSignal | null): Promise<Response> {
  return new Promise<Response>((_resolve, reject) => {
    signal?.addEventListener("abort", () => {
      reject(new DOMException("Aborted", "AbortError"));
    });
  });
}

afterEach(() => {
  while (disposers.length > 0) {
    disposers.pop()?.();
  }
  window.sessionStorage.clear();
  window.history.replaceState(null, "", "/");
  vi.restoreAllMocks();
});

describe("App Instance Admin studio invites lifecycle", () => {
  it("loads invites, retries on error, mints, dismisses minted link, paginates, revokes, and logs out", async () => {
    const cookieSpy = vi.spyOn(document, "cookie", "get").mockReturnValue("XSRF-TOKEN=csrf-admin");
    let listAttempts = 0;
    let page2Attempts = 0;

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      const base = baseAdminResponse(input);
      if (base !== null) {
        return base;
      }
      if (input === "/api/v1/studioInvites?pageSize=20") {
        listAttempts += 1;
        if (listAttempts === 1) {
          return problemResponse(503, "Admin invite bulkhead busy.", "/api/v1/studioInvites");
        }
        return jsonResponse(200, { studioInvites: [INVITE_1], nextPageToken: "page-2-cursor" });
      }
      if (input === "/api/v1/studioInvites?pageSize=20&pageToken=page-2-cursor") {
        page2Attempts += 1;
        if (page2Attempts === 1) {
          return problemResponse(503, "Page 2 busy.", "/api/v1/studioInvites");
        }
        return jsonResponse(200, { studioInvites: [INVITE_1, INVITE_2], nextPageToken: "" });
      }
      if (input === "/api/v1/studioInvites" && init?.method === "POST") {
        return jsonResponse(201, {
          studioInvite: {
            ...INVITE_1,
            name: "studioInvites/01950000-0000-7000-8000-000000000099",
            label: "Second Invite",
          },
          inviteToken: SECOND_TOKEN,
        });
      }
      if (input === `/api/v1/studioInvites/${INVITE_UUID_1}:revoke` && init?.method === "POST") {
        return jsonResponse(200, {
          ...INVITE_1,
          state: "REVOKED",
          revokeTime: "2026-12-29T12:00:00Z",
        });
      }
      if (input === "/api/auth/logout" && init?.method === "POST") {
        return new Response(null, { status: 204 });
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    try {
      const { container } = mountApp(fetchMock);

      await waitFor(() => {
        expect(getByTestId(container, "studio-invites-error").textContent).toBe(
          "Admin invite bulkhead busy.",
        );
      });

      fireEvent.click(getByTestId(container, "retry-studio-invites-button"));
      await waitFor(() => {
        expect(getAllByTestId(container, "studio-invite-list-item")).toHaveLength(1);
      });

      // Load next page error then success with deduping
      fireEvent.click(getByTestId(container, "studio-invites-next-page-button"));
      await waitFor(() => {
        expect(getByTestId(container, "studio-invites-error").textContent).toBe("Page 2 busy.");
      });
      fireEvent.click(getByTestId(container, "studio-invites-next-page-button"));
      await waitFor(() => {
        expect(getAllByTestId(container, "studio-invite-list-item")).toHaveLength(2);
      });
      expect(queryByTestId(container, "studio-invites-next-page-button")).toBeNull();

      // Mint invite and dismiss minted link
      fireEvent.click(getByTestId(container, "create-studio-invite-toggle"));
      flush();
      fireEvent.input(getByTestId(container, "studio-invite-label-input"), {
        target: { value: "Second Invite" },
      });
      flush();
      fireEvent.submit(getByTestId(container, "create-studio-invite-form"));

      await waitFor(() => {
        expect(getByTestId(container, "minted-studio-invite-panel")).not.toBeNull();
        expect(getAllByTestId(container, "studio-invite-list-item")).toHaveLength(3);
      });
      expect(
        (getByTestId(container, "minted-studio-invite-link") as HTMLInputElement).value,
      ).toContain(`/#invite=${SECOND_TOKEN}`);
      fireEvent.click(getByTestId(container, "dismiss-minted-studio-invite-button"));
      flush();
      expect(queryByTestId(container, "minted-studio-invite-panel")).toBeNull();

      // Revoke INVITE_1
      const invite1Row = getAllByTestId(container, "studio-invite-list-item").find(
        (el) => el.getAttribute("data-invite-id") === INVITE_UUID_1,
      );
      const revokeButton = invite1Row?.querySelector(
        "[data-testid='revoke-studio-invite-button']",
      ) as HTMLButtonElement;
      fireEvent.click(revokeButton);

      await waitFor(() => {
        const updatedRow = getAllByTestId(container, "studio-invite-list-item").find(
          (el) => el.getAttribute("data-invite-id") === INVITE_UUID_1,
        );
        expect(updatedRow?.getAttribute("data-invite-state")).toBe("REVOKED");
      });
      expect(fetchMock).toHaveBeenCalledWith(
        `/api/v1/studioInvites/${INVITE_UUID_1}:revoke`,
        expect.objectContaining({
          method: "POST",
          headers: expect.objectContaining({
            "Content-Type": "application/json",
            "X-XSRF-TOKEN": "csrf-admin",
          }),
          body: "{}",
        }),
      );

      fireEvent.click(getByTestId(container, "logout-button"));
      await waitFor(() => {
        expect(getByTestId(container, "signed-out-view")).not.toBeNull();
      });
    } finally {
      cookieSpy.mockRestore();
    }
  });

  it("expires session cleanly on 401 from list, next-page, create, or revoke admin invite calls", async () => {
    const scenarios = ["list", "nextPage", "create", "revoke"] as const;
    for (const scenario of scenarios) {
      const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
        const base = baseAdminResponse(input);
        if (base !== null) {
          return base;
        }
        if (input === "/api/v1/studioInvites?pageSize=20") {
          if (scenario === "list") {
            return problemResponse(401, "List session expired.", "/api/v1/studioInvites");
          }
          return jsonResponse(200, {
            studioInvites: [INVITE_1],
            nextPageToken: scenario === "nextPage" ? "cursor-2" : "",
          });
        }
        if (input === "/api/v1/studioInvites?pageSize=20&pageToken=cursor-2") {
          return problemResponse(401, "Next page expired.", "/api/v1/studioInvites");
        }
        if (input === "/api/v1/studioInvites" && init?.method === "POST") {
          return problemResponse(401, "Create expired.", "/api/v1/studioInvites");
        }
        if (input === `/api/v1/studioInvites/${INVITE_UUID_1}:revoke` && init?.method === "POST") {
          return problemResponse(
            401,
            "Revoke expired.",
            `/api/v1/studioInvites/${INVITE_UUID_1}:revoke`,
          );
        }
        throw new Error(`Unexpected fetch: ${String(input)}`);
      });

      const { container, unmount } = mountApp(fetchMock);
      if (scenario === "list") {
        await waitFor(() => {
          expect(getByTestId(container, "signed-out-notice").textContent).toBe(
            "List session expired.",
          );
        });
      } else if (scenario === "nextPage") {
        await waitFor(() => {
          expect(getByTestId(container, "studio-invites-next-page-button")).not.toBeNull();
        });
        fireEvent.click(getByTestId(container, "studio-invites-next-page-button"));
        await waitFor(() => {
          expect(getByTestId(container, "signed-out-notice").textContent).toBe(
            "Next page expired.",
          );
        });
      } else if (scenario === "create") {
        await waitFor(() => {
          expect(getByTestId(container, "create-studio-invite-toggle")).not.toBeNull();
        });
        fireEvent.click(getByTestId(container, "create-studio-invite-toggle"));
        flush();
        fireEvent.submit(getByTestId(container, "create-studio-invite-form"));
        await waitFor(() => {
          expect(getByTestId(container, "signed-out-notice").textContent).toBe("Create expired.");
        });
      } else {
        await waitFor(() => {
          expect(getByTestId(container, "revoke-studio-invite-button")).not.toBeNull();
        });
        fireEvent.click(getByTestId(container, "revoke-studio-invite-button"));
        await waitFor(() => {
          expect(getByTestId(container, "signed-out-notice").textContent).toBe("Revoke expired.");
        });
      }
      unmount();
    }
  });

  it("reloads aborted admin invites and pending invite inspection when logout fails", async () => {
    window.sessionStorage.setItem(PENDING_STUDIO_INVITE_STORAGE_KEY, VALID_TOKEN);
    let inspectCalls = 0;
    let listCalls = 0;
    let abortSignalCaptured: AbortSignal | undefined;

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      const base = baseAdminResponse(input);
      if (base !== null) {
        return base;
      }
      if (input === "/api/v1/studioInvites:inspect") {
        inspectCalls += 1;
        if (inspectCalls === 1) {
          abortSignalCaptured = init?.signal ?? undefined;
          return new Promise<Response>(() => {});
        }
        return jsonResponse(200, { status: "REVOKED" });
      }
      if (input === "/api/v1/studioInvites?pageSize=20") {
        listCalls += 1;
        if (listCalls === 1) {
          return new Promise<Response>(() => {});
        }
        return jsonResponse(200, { studioInvites: [], nextPageToken: "" });
      }
      if (input === "/api/auth/logout" && init?.method === "POST") {
        return problemResponse(503, "Logout temporarily unavailable.", "/api/auth/logout");
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const { container } = mountApp(fetchMock);
    await waitFor(() => {
      expect(
        getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status"),
      ).toBe("inspecting");
    });

    fireEvent.click(getByTestId(container, "logout-button"));
    await waitFor(() => {
      expect(getByTestId(container, "logout-error").textContent).toBe(
        "Logout temporarily unavailable.",
      );
      expect(
        getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status"),
      ).toBe("REVOKED");
      expect(getByTestId(container, "studio-invites-empty")).not.toBeNull();
    });
    expect(abortSignalCaptured?.aborted).toBe(true);
  });

  it("clears in-flight Retry, Revoke, and Load more state after failed logout once loaded", async () => {
    let listCalls = 0;
    let page2Calls = 0;
    let revokeCalls = 0;
    let logoutCalls = 0;
    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      const base = baseAdminResponse(input);
      if (base !== null) {
        return base;
      }
      if (input === "/api/v1/studioInvites?pageSize=20") {
        listCalls += 1;
        return listCalls === 1
          ? jsonResponse(200, { studioInvites: [INVITE_1], nextPageToken: "cursor-2" })
          : abortablePendingResponse(init?.signal);
      }
      if (input === "/api/v1/studioInvites?pageSize=20&pageToken=cursor-2") {
        page2Calls += 1;
        if (page2Calls === 1) {
          return problemResponse(503, "Page 2 error.", "/api/v1/studioInvites");
        }
        if (page2Calls === 2) {
          return abortablePendingResponse(init?.signal);
        }
        return jsonResponse(200, { studioInvites: [INVITE_2], nextPageToken: "" });
      }
      if (input === `/api/v1/studioInvites/${INVITE_UUID_1}:revoke` && init?.method === "POST") {
        revokeCalls += 1;
        return revokeCalls === 1
          ? abortablePendingResponse(init?.signal)
          : jsonResponse(200, {
              ...INVITE_1,
              state: "REVOKED",
              revokeTime: "2026-12-29T12:00:00Z",
            });
      }
      if (input === "/api/auth/logout" && init?.method === "POST") {
        logoutCalls += 1;
        return problemResponse(500, `Logout failed #${logoutCalls}.`, "/api/auth/logout");
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const { container } = mountApp(fetchMock);
    await waitFor(() => {
      expect(getByTestId(container, "studio-invites-next-page-button")).not.toBeNull();
    });

    // Trigger page-2 error while loaded === true so Retry button appears, then start Retry + Revoke.
    fireEvent.click(getByTestId(container, "studio-invites-next-page-button"));
    await waitFor(() => {
      expect(getByTestId(container, "retry-studio-invites-button")).not.toBeNull();
    });
    fireEvent.click(getByTestId(container, "retry-studio-invites-button"));
    fireEvent.click(getByTestId(container, "revoke-studio-invite-button"));
    flush();
    expect(getByTestId(container, "studio-invites-loading")).not.toBeNull();
    expect(getByTestId(container, "revoke-studio-invite-button").textContent).toBe("Revoking...");

    // Failed logout #1 aborts Retry & Revoke without leaving loading/revoking stuck or showing revoke error.
    fireEvent.click(getByTestId(container, "logout-button"));
    await waitFor(() => {
      expect(getByTestId(container, "logout-error").textContent).toBe("Logout failed #1.");
    });
    expect(queryByTestId(container, "studio-invites-loading")).toBeNull();
    expect(queryByTestId(container, "revoke-studio-invite-error")).toBeNull();
    const revokeBtn = getByTestId(container, "revoke-studio-invite-button") as HTMLButtonElement;
    const nextPageBtn = getByTestId(
      container,
      "studio-invites-next-page-button",
    ) as HTMLButtonElement;
    expect(revokeBtn.disabled).toBe(false);
    expect(revokeBtn.textContent).toBe("Revoke");
    expect(nextPageBtn.disabled).toBe(false);

    // Failed logout #2 while Load more is in flight must not leave loadingMore stuck true.
    fireEvent.click(nextPageBtn);
    flush();
    expect(nextPageBtn.textContent).toBe("Loading more...");
    fireEvent.click(getByTestId(container, "logout-button"));
    await waitFor(() => {
      expect(getByTestId(container, "logout-error").textContent).toBe("Logout failed #2.");
    });
    expect(nextPageBtn.disabled).toBe(false);
    expect(nextPageBtn.textContent).toBe("Load more invites");

    // Both Load more and Revoke succeed cleanly after recovery.
    fireEvent.click(nextPageBtn);
    await waitFor(() => {
      expect(getAllByTestId(container, "studio-invite-list-item")).toHaveLength(2);
    });
    fireEvent.click(revokeBtn);
    await waitFor(() => {
      const updated = getAllByTestId(container, "studio-invite-list-item").find(
        (el) => el.getAttribute("data-invite-id") === INVITE_UUID_1,
      );
      expect(updated?.getAttribute("data-invite-state")).toBe("REVOKED");
    });
  });
});
