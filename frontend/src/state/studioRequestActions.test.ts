import { flush } from "solid-js";
import { describe, expect, it, vi } from "vitest";
import { createRequestTracker } from "../api/requestTracker.ts";
import type { StudioRequest } from "../api/studioRequestClient.ts";
import { createAdminStudioRequestActions } from "./adminStudioRequestActions.ts";
import { createMyStudioRequestActions } from "./myStudioRequestActions.ts";
import type { AuthenticatedSessionState, SessionViewState } from "./sessionController.ts";
import { createStudioRequestSessionActions } from "./studioRequestSessionActions.ts";

const REQUEST_UUID_1 = "01950000-0000-7000-8000-000000000701";
const REQUEST_UUID_2 = "01950000-0000-7000-8000-000000000702";

const SAMPLE_REQUEST_1: StudioRequest = {
  name: `studioRequests/${REQUEST_UUID_1}`,
  state: "PENDING",
  displayName: "Emerald Troupe",
  alias: "emerald-troupe",
  createTime: "2026-12-30T10:00:00Z",
};

const SAMPLE_REQUEST_2: StudioRequest = {
  name: `studioRequests/${REQUEST_UUID_2}`,
  state: "APPROVED",
  displayName: "Cobalt Guild",
  alias: "cobalt-guild",
  createTime: "2026-12-29T10:00:00Z",
  approveTime: "2026-12-29T11:00:00Z",
  approvedStudio: "studios/550e8400-e29b-41d4-a716-446655440010",
  approvedStudioAlias: "cobalt-guild",
};

function makeAuthenticatedSession(
  overrides?: Partial<{
    readonly onboardingCompleted: boolean;
    readonly instanceAdmin: boolean;
    readonly loggingOut: boolean;
    readonly mode: "ADMIN_ONLY" | "ADMIN_APPROVAL";
    readonly openRequestCount: number;
  }>,
): AuthenticatedSessionState {
  return {
    kind: "authenticated",
    googleLoginEnabled: true,
    user: {
      id: "550e8400-e29b-41d4-a716-446655440000",
      displayName: "Ada Lovelace",
      primaryEmail: "ada@example.com",
      onboardingCompleted: overrides?.onboardingCompleted ?? true,
      instanceAdmin: overrides?.instanceAdmin ?? false,
    },
    studioRegistration: {
      mode: overrides?.mode ?? "ADMIN_APPROVAL",
      maxOwnedStudiosPerUser: 3,
      ownedStudioCount: 0,
      canCreateStudio: overrides?.instanceAdmin ?? false,
      maxOpenRequestsPerUser: 1,
      openRequestCount: overrides?.openRequestCount ?? 0,
      canRequestStudio: !(overrides?.instanceAdmin ?? false),
    },
    profile: null,
    profileLoading: false,
    profileError: null,
    pronounPresets: [],
    presetsLoading: false,
    presetsLoaded: false,
    studios: [],
    studiosLoading: false,
    studiosError: null,
    studiosLoaded: false,
    loggingOut: overrides?.loggingOut ?? false,
    logoutError: null,
  };
}

function jsonResponse(status: number, body: unknown, contentType = "application/json"): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": contentType },
  });
}

function problemResponse(status: number, detail: string): Response {
  return jsonResponse(
    status,
    { type: "about:blank", title: "Error", status, detail, instance: "/api/v1/studioRequests" },
    "application/problem+json",
  );
}

describe("createMyStudioRequestActions guards, 401 expiry, pagination errors, and 409 cancel recovery", () => {
  it("guards actions when session is unauthenticated, un-onboarded, or logging out", async () => {
    const blockedSessions: readonly SessionViewState[] = [
      { kind: "checking" },
      { kind: "unauthenticated", googleLoginEnabled: true, notice: null },
      makeAuthenticatedSession({ onboardingCompleted: false }),
      makeAuthenticatedSession({ loggingOut: true }),
    ];

    for (const session of blockedSessions) {
      const fetchMock = vi.fn<typeof fetch>();
      const tracker = createRequestTracker(() => 10_000);
      const actions = createMyStudioRequestActions({
        tracker,
        getFetchImpl: () => fetchMock,
        getSessionState: () => session,
        expireAuthenticatedSession: vi.fn(),
        refreshSessionMetadata: async () => null,
        loadMyStudios: async () => {},
      });

      actions.handleRetryMyStudioRequests();
      await actions.handleLoadMoreMyStudioRequests();
      expect(
        await actions.handleCreateStudioRequest({ displayName: "Test", alias: "test" }),
      ).toEqual({
        ok: false,
        studioRequest: null,
        errorDetail: null,
      });
      expect(await actions.handleCancelStudioRequest(REQUEST_UUID_1)).toEqual({
        ok: false,
        errorDetail: null,
        aborted: true,
      });
      expect(fetchMock).not.toHaveBeenCalled();
    }
  });

  it("handles 401 expiry across load/next-page/create/cancel, pagination error, and 409 cancel refresh", async () => {
    const session = makeAuthenticatedSession();
    let mode:
      | "401-list"
      | "page1-ok"
      | "503-page2"
      | "401-page2"
      | "401-create"
      | "409-cancel"
      | "401-cancel" = "401-list";

    const expireSpy = vi.fn();
    const refreshSpy = vi.fn(async () => null);
    const loadStudiosSpy = vi.fn(async () => {});
    const tracker = createRequestTracker(() => 10_000);
    const gen = tracker.nextGeneration();

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      const url = String(input);
      if (url.includes("pageToken=")) {
        if (mode === "503-page2") {
          return problemResponse(503, "Page 2 unavailable.");
        }
        if (mode === "401-page2") {
          return problemResponse(401, "Expired on page 2.");
        }
        return jsonResponse(200, { studioRequests: [SAMPLE_REQUEST_2] });
      }
      if (url.startsWith("/api/v1/studioRequests?mine=true")) {
        if (mode === "401-list") {
          return problemResponse(401, "Expired on list.");
        }
        return jsonResponse(200, {
          studioRequests: [SAMPLE_REQUEST_1],
          nextPageToken: "next-tok",
        });
      }
      if (url === "/api/v1/studioRequests" && init?.method === "POST") {
        return problemResponse(401, "Expired on create.");
      }
      if (url.endsWith(":cancel")) {
        if (mode === "409-cancel") {
          return problemResponse(409, "Already approved.");
        }
        return problemResponse(401, "Expired on cancel.");
      }
      throw new Error(`Unexpected: ${url}`);
    });

    const actions = createMyStudioRequestActions({
      tracker,
      getFetchImpl: () => fetchMock,
      getSessionState: () => session,
      expireAuthenticatedSession: expireSpy,
      refreshSessionMetadata: refreshSpy,
      loadMyStudios: loadStudiosSpy,
    });

    await actions.loadMyStudioRequests(gen);
    expect(expireSpy).toHaveBeenCalledWith(gen, "Expired on list.");

    mode = "page1-ok";
    await actions.loadMyStudioRequests(gen);
    expect(actions.myStudioRequests().nextPageToken).toBe("next-tok");

    mode = "503-page2";
    await actions.handleLoadMoreMyStudioRequests();
    expect(actions.myStudioRequests().error).toBe("Page 2 unavailable.");

    mode = "401-page2";
    await actions.handleLoadMoreMyStudioRequests();
    expect(expireSpy).toHaveBeenCalledWith(gen, "Expired on page 2.");

    mode = "401-create";
    const createRes = await actions.handleCreateStudioRequest({
      displayName: "Emerald",
      alias: "emerald",
    });
    expect(createRes.ok).toBe(false);
    expect(expireSpy).toHaveBeenCalledWith(gen, "Expired on create.");

    mode = "409-cancel";
    const cancel409 = await actions.handleCancelStudioRequest(REQUEST_UUID_1);
    expect(cancel409).toEqual({ ok: false, errorDetail: "Already approved." });
    expect(refreshSpy).toHaveBeenCalled();
    expect(loadStudiosSpy).toHaveBeenCalled();

    mode = "401-cancel";
    const cancel401 = await actions.handleCancelStudioRequest(REQUEST_UUID_1);
    expect(cancel401).toEqual({ ok: false, errorDetail: "Expired on cancel." });
    expect(expireSpy).toHaveBeenCalledWith(gen, "Expired on cancel.");

    actions.clearInFlightMyStudioRequests();
    flush();
    expect(actions.myStudioRequests().loading).toBe(false);
    actions.resetMyStudioRequests();
    flush();
    expect(actions.myStudioRequests().requests).toEqual([]);
  });
});

describe("createAdminStudioRequestActions and createStudioRequestSessionActions edge branches", () => {
  it("guards non-admin callers, handles 401/503 pagination, in-place ALL filter updates, and logout failure recovery", async () => {
    const nonAdmin = makeAuthenticatedSession({ instanceAdmin: false });
    const admin = makeAuthenticatedSession({ instanceAdmin: true });
    let currentSession: SessionViewState = nonAdmin;

    const expireSpy = vi.fn();
    const tracker = createRequestTracker(() => 10_000);
    const gen = tracker.nextGeneration();
    let mode: "ok" | "401-list" | "503-page2" | "401-page2" | "401-approve" = "ok";

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      const url = String(input);
      if (url.includes("pageToken=")) {
        if (mode === "503-page2") {
          return problemResponse(503, "Admin page 2 busy.");
        }
        if (mode === "401-page2") {
          return problemResponse(401, "Admin expired on page 2.");
        }
        return jsonResponse(200, { studioRequests: [SAMPLE_REQUEST_2] });
      }
      if (url.startsWith("/api/v1/studioRequests")) {
        if (url.endsWith(":approve") && init?.method === "POST") {
          if (mode === "401-approve") {
            return problemResponse(401, "Admin expired on approve.");
          }
          return jsonResponse(200, { ...SAMPLE_REQUEST_1, state: "APPROVED" });
        }
        if (mode === "401-list") {
          return problemResponse(401, "Admin expired on list.");
        }
        return jsonResponse(200, {
          studioRequests: [SAMPLE_REQUEST_1],
          nextPageToken: "admin-tok-2",
        });
      }
      throw new Error(`Unexpected: ${url}`);
    });

    const adminActions = createAdminStudioRequestActions({
      tracker,
      getFetchImpl: () => fetchMock,
      getSessionState: () => currentSession,
      expireAuthenticatedSession: expireSpy,
      refreshSessionMetadata: async () => null,
      loadMyStudios: async () => {},
    });

    // Guarded when not instanceAdmin
    adminActions.handleSelectAdminStudioRequestsFilter("ALL");
    adminActions.handleRetryAdminStudioRequests();
    await adminActions.handleLoadMoreAdminStudioRequests();
    expect((await adminActions.handleApproveStudioRequest(REQUEST_UUID_1)).aborted).toBe(true);
    expect((await adminActions.handleRejectStudioRequest(REQUEST_UUID_1, {})).aborted).toBe(true);
    expect(fetchMock).not.toHaveBeenCalled();

    // Switch to admin session and test ALL filter in-place approval + pagination errors + 401s
    currentSession = admin;
    adminActions.handleSelectAdminStudioRequestsFilter("ALL");
    await vi.waitFor(() => {
      expect(adminActions.adminStudioRequests().loaded).toBe(true);
    });
    expect(adminActions.adminStudioRequests().filter).toBe("ALL");

    const approvedOutcome = await adminActions.handleApproveStudioRequest(REQUEST_UUID_1);
    expect(approvedOutcome.ok).toBe(true);

    mode = "503-page2";
    await adminActions.handleLoadMoreAdminStudioRequests();
    expect(adminActions.adminStudioRequests().error).toBe("Admin page 2 busy.");

    mode = "401-page2";
    await adminActions.handleLoadMoreAdminStudioRequests();
    expect(expireSpy).toHaveBeenCalledWith(gen, "Admin expired on page 2.");

    mode = "401-approve";
    await adminActions.handleApproveStudioRequest(REQUEST_UUID_1);
    expect(expireSpy).toHaveBeenCalledWith(gen, "Admin expired on approve.");

    mode = "401-list";
    await adminActions.loadAdminStudioRequests(gen);
    expect(expireSpy).toHaveBeenCalledWith(gen, "Admin expired on list.");

    // Coordinator onLogoutFailed reloads both queues when requested
    mode = "ok";
    const coordinated = createStudioRequestSessionActions({
      tracker,
      getFetchImpl: () => fetchMock,
      getSessionState: () => admin,
      expireAuthenticatedSession: expireSpy,
      refreshSessionMetadata: async () => null,
      loadMyStudios: async () => {},
    });
    coordinated.onLogoutFailed(gen, true, true);
    await vi.waitFor(() => {
      expect(coordinated.myStudioRequests().loaded).toBe(true);
      expect(coordinated.adminStudioRequests().loaded).toBe(true);
    });
  });
});
