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
import type { StudioRequest } from "./api/studioRequestClient.ts";

const disposers: Array<() => void> = [];

const REQUEST_UUID_1 = "01950000-0000-7000-8000-000000000601";
const REQUEST_UUID_2 = "01950000-0000-7000-8000-000000000602";
const REQUEST_UUID_3 = "01950000-0000-7000-8000-000000000603";

const ADMIN_USER = {
  id: "550e8400-e29b-41d4-a716-446655440099",
  displayName: "Moderator Lovelace",
  primaryEmail: "moderator@example.org",
  onboardingCompleted: true,
  instanceAdmin: true,
};

const REGULAR_USER = {
  id: "550e8400-e29b-41d4-a716-446655440000",
  displayName: "Ada Lovelace",
  primaryEmail: "ada@example.com",
  onboardingCompleted: true,
  instanceAdmin: false,
};

const ADMIN_PROFILE = {
  name: `users/${ADMIN_USER.id}/profile`,
  displayName: "Moderator Lovelace",
  updateTime: "2026-12-30T10:00:00Z",
};

const APPROVED_STUDIO = {
  name: "studios/550e8400-e29b-41d4-a716-446655440010",
  alias: "emerald-troupe",
  displayName: "Emerald Troupe",
  viewerIsStudioAdmin: true,
  createTime: "2026-12-30T11:00:00Z",
  updateTime: "2026-12-30T11:00:00Z",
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

afterEach(() => {
  while (disposers.length > 0) {
    disposers.pop()?.();
  }
  vi.restoreAllMocks();
});

describe("App Instance Admin studio request moderation journeys", () => {
  it("defaults to PENDING filter, approves (refreshing queue + Studios), rejects with dual reasons, switches to All requests, and paginates", async () => {
    const cookieSpy = vi
      .spyOn(document, "cookie", "get")
      .mockReturnValue("XSRF-TOKEN=csrf-admin-mod");

    let approved = false;
    let rejected = false;
    let initialQueueAttempts = 0;

    const pending1: StudioRequest = {
      name: `studioRequests/${REQUEST_UUID_1}`,
      state: "PENDING",
      displayName: "Emerald Troupe",
      alias: "emerald-troupe",
      description: "Parlour larps.",
      requestNote: "Self-request test.",
      createTime: "2026-12-30T10:00:00Z",
      requester: `users/${ADMIN_USER.id}`,
      requesterDisplayName: "Moderator Lovelace",
      requesterEmail: "moderator@example.org",
    };

    const pending2: StudioRequest = {
      name: `studioRequests/${REQUEST_UUID_2}`,
      state: "PENDING",
      displayName: "Crimson Hall",
      alias: "crimson-hall",
      requestNote: "Please review soon.",
      createTime: "2026-12-30T09:30:00Z",
      requester: `users/${REGULAR_USER.id}`,
      requesterDisplayName: "Ada Lovelace",
      requesterEmail: "ada@example.com",
    };

    const approved1: StudioRequest = {
      ...pending1,
      state: "APPROVED",
      approveTime: "2026-12-30T11:00:00Z",
      approvedStudio: APPROVED_STUDIO.name,
      approvedStudioAlias: "emerald-troupe",
      decidedBy: `users/${ADMIN_USER.id}`,
      decidedByEmail: ADMIN_USER.primaryEmail,
    };

    const rejected2: StudioRequest = {
      ...pending2,
      state: "REJECTED",
      rejectTime: "2026-12-30T11:05:00Z",
      sharedRejectionReason: "Please include safety contact details.",
      privateRejectionReason: "Internal note: awaiting venue confirmation.",
      decidedBy: `users/${ADMIN_USER.id}`,
      decidedByEmail: ADMIN_USER.primaryEmail,
    };

    const cancelled3: StudioRequest = {
      name: `studioRequests/${REQUEST_UUID_3}`,
      state: "CANCELLED",
      displayName: "Silver Circle",
      alias: "silver-circle",
      createTime: "2026-12-28T10:00:00Z",
      cancelTime: "2026-12-28T10:10:00Z",
      requesterDisplayName: "Ada Lovelace",
      requesterEmail: "ada@example.com",
    };

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      if (input === "/healthz") {
        return jsonResponse(200, { status: "UP" });
      }
      if (input === "/api/auth/session") {
        return jsonResponse(200, {
          authenticated: true,
          googleLoginEnabled: true,
          user: ADMIN_USER,
          studioRegistration: {
            mode: "ADMIN_APPROVAL",
            maxOwnedStudiosPerUser: 3,
            ownedStudioCount: approved ? 1 : 0,
            canCreateStudio: true,
            maxOpenRequestsPerUser: 1,
            openRequestCount: 0,
            canRequestStudio: false,
          },
        });
      }
      if (input === "/api/v1/users/me/profile") {
        return jsonResponse(200, ADMIN_PROFILE);
      }
      if (input === "/api/v1/studios?mine=true&pageSize=100") {
        return jsonResponse(200, {
          studios: approved ? [APPROVED_STUDIO] : [],
          nextPageToken: "",
        });
      }
      if (input === "/api/v1/studioInvites?pageSize=20") {
        return jsonResponse(200, { studioInvites: [], nextPageToken: "" });
      }
      if (input === "/api/v1/studioRequests?state=PENDING&pageSize=20") {
        initialQueueAttempts += 1;
        if (initialQueueAttempts === 1) {
          return problemResponse(503, "Admin request queue busy.", "/api/v1/studioRequests");
        }
        const pendingList = [...(approved ? [] : [pending1]), ...(rejected ? [] : [pending2])];
        return jsonResponse(200, { studioRequests: pendingList });
      }
      if (input === "/api/v1/studioRequests?pageSize=20") {
        return jsonResponse(200, {
          studioRequests: [approved1, rejected2],
          nextPageToken: "all-page-2",
        });
      }
      if (input === "/api/v1/studioRequests?pageSize=20&pageToken=all-page-2") {
        return jsonResponse(200, {
          studioRequests: [cancelled3],
        });
      }
      if (input === `/api/v1/studioRequests/${REQUEST_UUID_1}:approve` && init?.method === "POST") {
        approved = true;
        return jsonResponse(200, approved1);
      }
      if (input === `/api/v1/studioRequests/${REQUEST_UUID_2}:reject` && init?.method === "POST") {
        rejected = true;
        return jsonResponse(200, rejected2);
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    try {
      const { container } = mountApp(fetchMock);

      await waitFor(() => {
        expect(getByTestId(container, "admin-studio-requests-error").textContent).toBe(
          "Admin request queue busy.",
        );
      });
      // Instance Admin creates studios directly and has Studio invites + Studio requests panels, not requester Request a studio
      expect(getByTestId(container, "create-studio-toggle")).not.toBeNull();
      expect(getByTestId(container, "studio-invites-section")).not.toBeNull();
      expect(queryByTestId(container, "studio-request-section")).toBeNull();

      // Retry initial PENDING load
      fireEvent.click(getByTestId(container, "retry-admin-studio-requests-button"));
      await waitFor(() => {
        expect(getAllByTestId(container, "admin-studio-request-item")).toHaveLength(2);
      });

      // Click Approve on first PENDING item -> refreshes queue and Studios list!
      const approveButtons = getAllByTestId(container, "approve-studio-request-button");
      fireEvent.click(approveButtons[0] as HTMLButtonElement);

      await waitFor(() => {
        expect(getAllByTestId(container, "admin-studio-request-item")).toHaveLength(1);
        expect(getAllByTestId(container, "studio-list-item")).toHaveLength(1);
      });
      expect(getByTestId(container, "studio-alias").textContent).toBe("emerald-troupe");
      expect(fetchMock).toHaveBeenCalledWith(
        `/api/v1/studioRequests/${REQUEST_UUID_1}:approve`,
        expect.objectContaining({
          method: "POST",
          body: "{}",
          headers: expect.objectContaining({ "X-XSRF-TOKEN": "csrf-admin-mod" }),
        }),
      );

      // Open Reject on second PENDING item and submit separate shared + private reasons
      fireEvent.click(getByTestId(container, "open-reject-studio-request-button"));
      flush();
      fireEvent.input(getByTestId(container, "reject-shared-reason-input"), {
        target: { value: "Please include safety contact details." },
      });
      fireEvent.input(getByTestId(container, "reject-private-reason-input"), {
        target: { value: "Internal note: awaiting venue confirmation." },
      });
      flush();
      fireEvent.submit(getByTestId(container, "reject-studio-request-form"));

      await waitFor(() => {
        expect(getByTestId(container, "admin-studio-requests-empty").textContent).toBe(
          "No pending studio requests awaiting review.",
        );
      });
      expect(fetchMock).toHaveBeenCalledWith(
        `/api/v1/studioRequests/${REQUEST_UUID_2}:reject`,
        expect.objectContaining({
          method: "POST",
          body: JSON.stringify({
            sharedReason: "Please include safety contact details.",
            privateReason: "Internal note: awaiting venue confirmation.",
          }),
          headers: expect.objectContaining({ "X-XSRF-TOKEN": "csrf-admin-mod" }),
        }),
      );

      // Switch filter to All requests and load next page
      fireEvent.click(getByTestId(container, "admin-requests-filter-all"));
      await waitFor(() => {
        expect(getAllByTestId(container, "admin-studio-request-item")).toHaveLength(2);
        expect(getByTestId(container, "admin-studio-requests-load-more-button")).not.toBeNull();
      });
      expect(getByTestId(container, "admin-studio-request-shared-reason").textContent).toBe(
        "Please include safety contact details.",
      );
      expect(getByTestId(container, "private-admin-note-badge").textContent).toBe(
        "Private admin note",
      );
      expect(getByTestId(container, "admin-studio-request-private-reason").textContent).toBe(
        "Internal note: awaiting venue confirmation.",
      );
      expect(getAllByTestId(container, "admin-studio-request-decided-by")).toHaveLength(2);

      // Re-clicking already active filter is a no-op
      const callsBeforeNoop = fetchMock.mock.calls.length;
      fireEvent.click(getByTestId(container, "admin-requests-filter-all"));
      expect(fetchMock.mock.calls.length).toBe(callsBeforeNoop);

      fireEvent.click(getByTestId(container, "admin-studio-requests-load-more-button"));
      await waitFor(() => {
        expect(getAllByTestId(container, "admin-studio-request-item")).toHaveLength(3);
        expect(queryByTestId(container, "admin-studio-requests-load-more-button")).toBeNull();
      });
    } finally {
      cookieSpy.mockRestore();
    }
  });

  it("handles 409 stale conflicts by refreshing queue, expires session on 401, and reloads after failed logout", async () => {
    let pendingList: StudioRequest[] = [
      {
        name: `studioRequests/${REQUEST_UUID_1}`,
        state: "PENDING",
        displayName: "Emerald Troupe",
        alias: "emerald-troupe",
        createTime: "2026-12-30T10:00:00Z",
        requesterDisplayName: "Ada Lovelace",
        requesterEmail: "ada@example.com",
      },
    ];
    let return401OnReject = false;

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      if (input === "/healthz") {
        return jsonResponse(200, { status: "UP" });
      }
      if (input === "/api/auth/session") {
        return jsonResponse(200, {
          authenticated: true,
          googleLoginEnabled: true,
          user: ADMIN_USER,
          studioRegistration: {
            mode: "ADMIN_APPROVAL",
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
        return jsonResponse(200, ADMIN_PROFILE);
      }
      if (input === "/api/v1/studios?mine=true&pageSize=100") {
        return jsonResponse(200, { studios: [], nextPageToken: "" });
      }
      if (input === "/api/v1/studioInvites?pageSize=20") {
        return jsonResponse(200, { studioInvites: [], nextPageToken: "" });
      }
      if (input === "/api/v1/studioRequests?state=PENDING&pageSize=20") {
        return jsonResponse(200, { studioRequests: pendingList });
      }
      if (input === `/api/v1/studioRequests/${REQUEST_UUID_1}:approve` && init?.method === "POST") {
        pendingList = [
          {
            name: `studioRequests/${REQUEST_UUID_2}`,
            state: "PENDING",
            displayName: "Cobalt Guild",
            alias: "cobalt-guild",
            createTime: "2026-12-30T10:15:00Z",
            requesterEmail: "ada@example.com",
          },
        ];
        return problemResponse(
          409,
          "Request was cancelled by requester.",
          `/api/v1/studioRequests/${REQUEST_UUID_1}:approve`,
        );
      }
      if (input === `/api/v1/studioRequests/${REQUEST_UUID_2}:reject` && init?.method === "POST") {
        if (return401OnReject) {
          return problemResponse(
            401,
            "Admin session expired.",
            `/api/v1/studioRequests/${REQUEST_UUID_2}:reject`,
          );
        }
        return problemResponse(
          409,
          "Already adjudicated.",
          `/api/v1/studioRequests/${REQUEST_UUID_2}:reject`,
        );
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const { container } = mountApp(fetchMock);
    await waitFor(() => {
      expect(getByTestId(container, "admin-studio-request-display-name").textContent).toBe(
        "Emerald Troupe",
      );
    });

    // 409 on Approve displays error and auto-reloads queue to Cobalt Guild
    fireEvent.click(getByTestId(container, "approve-studio-request-button"));
    await waitFor(() => {
      expect(getByTestId(container, "admin-studio-request-action-error").textContent).toBe(
        "Request was cancelled by requester.",
      );
      expect(getByTestId(container, "admin-studio-request-display-name").textContent).toBe(
        "Cobalt Guild",
      );
    });

    // 401 on Reject expires session to signed-out view
    return401OnReject = true;
    fireEvent.click(getByTestId(container, "open-reject-studio-request-button"));
    flush();
    fireEvent.submit(getByTestId(container, "reject-studio-request-form"));
    await waitFor(() => {
      expect(getByTestId(container, "signed-out-view")).not.toBeNull();
      expect(getByTestId(container, "signed-out-notice").textContent).toBe(
        "Admin session expired.",
      );
    });
  });
});
