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
import { PENDING_STUDIO_INVITE_STORAGE_KEY } from "./api/studioInviteStorage.ts";
import type { StudioRequest } from "./api/studioRequestClient.ts";

const disposers: Array<() => void> = [];

const VALID_INVITE_TOKEN = "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789-_AbCdE";
const REQUEST_UUID_1 = "01950000-0000-7000-8000-000000000501";
const REQUEST_UUID_2 = "01950000-0000-7000-8000-000000000502";

const REGULAR_USER = {
  id: "550e8400-e29b-41d4-a716-446655440000",
  displayName: "Ada Lovelace",
  primaryEmail: "ada@example.com",
  onboardingCompleted: true,
  instanceAdmin: false,
};

const SAMPLE_PROFILE = {
  name: `users/${REGULAR_USER.id}/profile`,
  displayName: "Ada Lovelace",
  updateTime: "2026-12-30T10:00:00Z",
};

const INVITED_STUDIO = {
  name: "studios/550e8400-e29b-41d4-a716-446655440010",
  alias: "invited-troupe",
  displayName: "Invited Troupe",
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
  window.sessionStorage.clear();
  window.history.replaceState(null, "", "/");
  vi.restoreAllMocks();
});

describe("App requester ADMIN_APPROVAL Studio request journeys", () => {
  it("onboards in ADMIN_APPROVAL mode, submits a studio request with X-XSRF-TOKEN, shows open-request cap guidance, and recovers via :cancel", async () => {
    const cookieSpy = vi
      .spyOn(document, "cookie", "get")
      .mockReturnValue("XSRF-TOKEN=csrf-requester");
    let onboarded = false;
    let requestState: "NONE" | "PENDING" | "CANCELLED" = "NONE";

    const pendingItem: StudioRequest = {
      name: `studioRequests/${REQUEST_UUID_1}`,
      state: "PENDING",
      displayName: "Emerald Troupe",
      alias: "emerald-troupe",
      description: "Pacific Northwest parlour larps.",
      requestNote: "Seasonal conventions since 2022.",
      createTime: "2026-12-30T10:05:00Z",
    };

    const cancelledItem: StudioRequest = {
      ...pendingItem,
      state: "CANCELLED",
      cancelTime: "2026-12-30T10:10:00Z",
    };

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      if (input === "/healthz") {
        return jsonResponse(200, { status: "UP" });
      }
      if (input === "/api/auth/session") {
        const isPending = requestState === "PENDING";
        return jsonResponse(200, {
          authenticated: true,
          googleLoginEnabled: true,
          user: { ...REGULAR_USER, onboardingCompleted: onboarded },
          studioRegistration: {
            mode: "ADMIN_APPROVAL",
            maxOwnedStudiosPerUser: 3,
            ownedStudioCount: 0,
            canCreateStudio: false,
            maxOpenRequestsPerUser: 1,
            openRequestCount: isPending ? 1 : 0,
            canRequestStudio: onboarded && !isPending,
          },
        });
      }
      if (input === "/api/v1/pronounPresets?pageSize=100") {
        return jsonResponse(200, { pronounPresets: [], nextPageToken: "" });
      }
      if (input === "/api/v1/users/me:completeOnboarding" && init?.method === "POST") {
        onboarded = true;
        return jsonResponse(200, {
          profile: SAMPLE_PROFILE,
          completeTime: "2026-12-30T10:01:00Z",
        });
      }
      if (input === "/api/v1/studios?mine=true&pageSize=100") {
        return jsonResponse(200, { studios: [], nextPageToken: "" });
      }
      if (input === "/api/v1/studioRequests?mine=true&pageSize=20") {
        const list =
          requestState === "PENDING"
            ? [pendingItem]
            : requestState === "CANCELLED"
              ? [cancelledItem]
              : [];
        return jsonResponse(200, { studioRequests: list });
      }
      if (input === "/api/v1/studioRequests" && init?.method === "POST") {
        requestState = "PENDING";
        return jsonResponse(201, pendingItem);
      }
      if (input === `/api/v1/studioRequests/${REQUEST_UUID_1}:cancel` && init?.method === "POST") {
        requestState = "CANCELLED";
        return jsonResponse(200, cancelledItem);
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    try {
      const { container } = mountApp(fetchMock);

      await waitFor(() => {
        expect(getByTestId(container, "onboarding-view")).not.toBeNull();
      });

      fireEvent.submit(getByTestId(container, "onboarding-form"));

      await waitFor(() => {
        expect(getByTestId(container, "studio-request-section")).not.toBeNull();
        expect(getByTestId(container, "request-studio-toggle")).not.toBeNull();
        expect(getByTestId(container, "my-studio-requests-empty")).not.toBeNull();
      });
      expect(queryByTestId(container, "create-studio-toggle")).toBeNull();

      // Open Request a studio form and submit
      fireEvent.click(getByTestId(container, "request-studio-toggle"));
      flush();
      fireEvent.input(getByTestId(container, "request-studio-display-name-input"), {
        target: { value: "Emerald Troupe" },
      });
      fireEvent.input(getByTestId(container, "request-studio-description-input"), {
        target: { value: "Pacific Northwest parlour larps." },
      });
      fireEvent.input(getByTestId(container, "request-studio-note-input"), {
        target: { value: "Seasonal conventions since 2022." },
      });
      flush();
      fireEvent.submit(getByTestId(container, "request-studio-form"));

      await waitFor(() => {
        expect(queryByTestId(container, "request-studio-form")).toBeNull();
        expect(queryByTestId(container, "request-studio-toggle")).toBeNull();
        expect(getByTestId(container, "my-studio-request-state-badge").textContent).toBe("PENDING");
      });
      expect(getByTestId(container, "studio-request-policy-guidance").textContent).toContain(
        "1 of 1 open request",
      );
      expect(fetchMock).toHaveBeenCalledWith(
        "/api/v1/studioRequests",
        expect.objectContaining({
          method: "POST",
          headers: expect.objectContaining({ "X-XSRF-TOKEN": "csrf-requester" }),
        }),
      );

      // Cancel the pending request -> releases open-request slot and unlocks Request a studio again
      fireEvent.click(getByTestId(container, "cancel-studio-request-button"));

      await waitFor(() => {
        expect(getByTestId(container, "my-studio-request-state-badge").textContent).toBe(
          "CANCELLED",
        );
        expect(getByTestId(container, "request-studio-toggle")).not.toBeNull();
      });
      expect(queryByTestId(container, "cancel-studio-request-button")).toBeNull();
      expect(fetchMock).toHaveBeenCalledWith(
        `/api/v1/studioRequests/${REQUEST_UUID_1}:cancel`,
        expect.objectContaining({
          method: "POST",
          body: "{}",
          headers: expect.objectContaining({ "X-XSRF-TOKEN": "csrf-requester" }),
        }),
      );
    } finally {
      cookieSpy.mockRestore();
    }
  });

  it("renders REJECTED sharedRejectionReason without private-note leakage, paginates, retries errors, and keeps open requests accessible after mode switches", async () => {
    let listCalls = 0;

    const page1Request: StudioRequest = {
      name: `studioRequests/${REQUEST_UUID_1}`,
      state: "PENDING",
      displayName: "Pending Troupe",
      alias: "pending-troupe",
      createTime: "2026-12-30T10:00:00Z",
    };

    const page2RejectedWithAdminLeakCandidate: StudioRequest = {
      name: `studioRequests/${REQUEST_UUID_2}`,
      state: "REJECTED",
      displayName: "Crimson Hall",
      alias: "crimson-hall",
      createTime: "2026-12-29T10:00:00Z",
      rejectTime: "2026-12-29T11:00:00Z",
      sharedRejectionReason: "Please clarify your safety guidelines.",
      privateRejectionReason: "TOP_SECRET_ADMIN_ONLY_REASON",
      decidedByEmail: "hidden-moderator@example.org",
    };

    const fetchMock = vi.fn<typeof fetch>(async (input) => {
      if (input === "/healthz") {
        return jsonResponse(200, { status: "UP" });
      }
      if (input === "/api/auth/session") {
        // Notice mode is ADMIN_ONLY, yet openRequestCount === 1 triggers loading Your studio requests!
        return jsonResponse(200, {
          authenticated: true,
          googleLoginEnabled: true,
          user: REGULAR_USER,
          studioRegistration: {
            mode: "ADMIN_ONLY",
            maxOwnedStudiosPerUser: 3,
            ownedStudioCount: 0,
            canCreateStudio: false,
            maxOpenRequestsPerUser: 1,
            openRequestCount: 1,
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
      if (input === "/api/v1/studioRequests?mine=true&pageSize=20") {
        listCalls += 1;
        if (listCalls === 1) {
          return problemResponse(
            503,
            "Temporary studio request read error.",
            "/api/v1/studioRequests",
          );
        }
        return jsonResponse(200, {
          studioRequests: [page1Request],
          nextPageToken: "mine-page-2",
        });
      }
      if (input === "/api/v1/studioRequests?mine=true&pageSize=20&pageToken=mine-page-2") {
        return jsonResponse(200, {
          studioRequests: [page2RejectedWithAdminLeakCandidate],
        });
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const { container } = mountApp(fetchMock);

    await waitFor(() => {
      expect(getByTestId(container, "my-studio-requests-error").textContent).toBe(
        "Temporary studio request read error.",
      );
    });

    fireEvent.click(getByTestId(container, "retry-my-studio-requests-button"));
    await waitFor(() => {
      expect(getAllByTestId(container, "my-studio-request-item")).toHaveLength(1);
      expect(getByTestId(container, "my-studio-requests-next-page-button")).not.toBeNull();
    });

    fireEvent.click(getByTestId(container, "my-studio-requests-next-page-button"));
    await waitFor(() => {
      expect(getAllByTestId(container, "my-studio-request-item")).toHaveLength(2);
      expect(queryByTestId(container, "my-studio-requests-next-page-button")).toBeNull();
    });

    expect(getByTestId(container, "my-studio-request-shared-reason").textContent).toBe(
      "Please clarify your safety guidelines.",
    );
    expect(container.textContent).not.toContain("TOP_SECRET_ADMIN_ONLY_REASON");
    expect(container.textContent).not.toContain("hidden-moderator@example.org");
  });

  it("keeps usable #invite=<token> magic-link banner and instant Create studio redemption unlocked in ADMIN_APPROVAL mode", async () => {
    window.history.replaceState(null, "", `/#invite=${VALID_INVITE_TOKEN}`);
    const cookieSpy = vi
      .spyOn(document, "cookie", "get")
      .mockReturnValue("XSRF-TOKEN=csrf-invite-approval");
    let redeemed = false;

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      if (input === "/healthz") {
        return jsonResponse(200, { status: "UP" });
      }
      if (input === "/api/auth/session") {
        return jsonResponse(200, {
          authenticated: true,
          googleLoginEnabled: true,
          user: REGULAR_USER,
          studioRegistration: {
            mode: "ADMIN_APPROVAL",
            maxOwnedStudiosPerUser: 2,
            ownedStudioCount: redeemed ? 1 : 0,
            canCreateStudio: false,
            maxOpenRequestsPerUser: 1,
            openRequestCount: 0,
            canRequestStudio: true,
          },
        });
      }
      if (input === "/api/v1/users/me/profile") {
        return jsonResponse(200, SAMPLE_PROFILE);
      }
      if (input === "/api/v1/studios?mine=true&pageSize=100") {
        return jsonResponse(200, {
          studios: redeemed ? [INVITED_STUDIO] : [],
          nextPageToken: "",
        });
      }
      if (input === "/api/v1/studioRequests?mine=true&pageSize=20") {
        return jsonResponse(200, { studioRequests: [] });
      }
      if (input === "/api/v1/studioInvites:inspect" && init?.method === "POST") {
        return jsonResponse(200, {
          status: "USABLE",
          expireTime: "2027-01-05T10:00:00Z",
        });
      }
      if (input === "/api/v1/studios" && init?.method === "POST") {
        redeemed = true;
        return jsonResponse(201, INVITED_STUDIO);
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    try {
      const { container } = mountApp(fetchMock);

      await waitFor(() => {
        expect(
          getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status"),
        ).toBe("USABLE");
        expect(getByTestId(container, "create-studio-toggle")).not.toBeNull();
      });
      // Uninvited request toggle is hidden while USABLE magic-link invite is active
      expect(queryByTestId(container, "request-studio-toggle")).toBeNull();

      // Instant Create studio redemption works immediately in ADMIN_APPROVAL mode
      fireEvent.click(getByTestId(container, "create-studio-toggle"));
      flush();
      fireEvent.input(getByTestId(container, "studio-display-name-input"), {
        target: { value: "Invited Troupe" },
      });
      flush();
      fireEvent.submit(getByTestId(container, "create-studio-form"));

      await waitFor(() => {
        expect(getByTestId(container, "create-studio-success").textContent).toContain(
          'Created studio "Invited Troupe" (invited-troupe)',
        );
        expect(queryByTestId(container, "studio-invite-banner")).toBeNull();
        // Once invite is consumed and user still has capacity (1 of 2), Request a studio becomes available!
        expect(getByTestId(container, "request-studio-toggle")).not.toBeNull();
      });
      expect(window.sessionStorage.getItem(PENDING_STUDIO_INVITE_STORAGE_KEY)).toBeNull();
    } finally {
      cookieSpy.mockRestore();
    }
  });
});
