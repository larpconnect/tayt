import { describe, expect, it, vi } from "vitest";
import { createRequestTracker } from "../api/requestTracker.ts";
import type { StudioInvite } from "../api/studioInviteClient.ts";
import { createAdminStudioInviteActions } from "./adminStudioInviteActions.ts";
import type { AuthenticatedSessionState, SessionViewState } from "./sessionController.ts";

const INVITE_UUID_1 = "01950000-0000-7000-8000-000000000201";
const INVITE_UUID_2 = "01950000-0000-7000-8000-000000000202";
const VALID_TOKEN = "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789-_AbCdE";

const INVITE_1: StudioInvite = {
  name: `studioInvites/${INVITE_UUID_1}`,
  state: "ACTIVE",
  label: "Invite 1",
  createTime: "2026-12-29T10:00:00Z",
  expireTime: "2027-01-05T10:00:00Z",
};

const INVITE_2: StudioInvite = {
  name: `studioInvites/${INVITE_UUID_2}`,
  state: "ACTIVE",
  label: "Invite 2",
  createTime: "2026-12-29T11:00:00Z",
  expireTime: "2027-01-05T11:00:00Z",
};

function makeAuthenticatedSession(
  overrides?: Partial<{
    readonly onboardingCompleted: boolean;
    readonly instanceAdmin: boolean;
    readonly loggingOut: boolean;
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
      instanceAdmin: overrides?.instanceAdmin ?? true,
    },
    studioRegistration: {
      mode: "INVITE_ONLY",
      maxOwnedStudiosPerUser: 3,
      ownedStudioCount: 0,
      canCreateStudio: true,
      maxOpenRequestsPerUser: 1,
      openRequestCount: 0,
      canRequestStudio: false,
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

function jsonResponse(status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

describe("createAdminStudioInviteActions guards and clean reload cleanup", () => {
  it("guards handleCreateStudioInvite when session is not an active onboarded instance admin", async () => {
    const blockedSessions: readonly SessionViewState[] = [
      { kind: "checking" },
      { kind: "unauthenticated", googleLoginEnabled: true, notice: null },
      makeAuthenticatedSession({ onboardingCompleted: false, instanceAdmin: true }),
      makeAuthenticatedSession({ onboardingCompleted: true, instanceAdmin: false }),
      makeAuthenticatedSession({
        onboardingCompleted: true,
        instanceAdmin: true,
        loggingOut: true,
      }),
    ];

    for (const session of blockedSessions) {
      const fetchMock = vi.fn<typeof fetch>();
      const tracker = createRequestTracker(() => 10_000);
      const actions = createAdminStudioInviteActions({
        tracker,
        getFetchImpl: () => fetchMock,
        getSessionState: () => session,
        expireAuthenticatedSession: vi.fn(),
      });

      const outcome = await actions.handleCreateStudioInvite({ label: "Blocked" });
      expect(outcome).toEqual({ ok: false, data: null, errorDetail: null });
      expect(fetchMock).not.toHaveBeenCalled();
      tracker.dispose();
    }
  });

  it("clears mintedVersions and mutatedVersions on a clean reload so authoritative server state replaces prior local entries", async () => {
    let listCalls = 0;
    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      if (input === "/api/v1/studioInvites" && init?.method === "POST") {
        return jsonResponse(201, { studioInvite: INVITE_2, inviteToken: VALID_TOKEN });
      }
      if (input === "/api/v1/studioInvites?pageSize=20") {
        listCalls += 1;
        return jsonResponse(200, {
          studioInvites: listCalls === 1 ? [INVITE_2, INVITE_1] : [INVITE_1],
          nextPageToken: "",
        });
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const tracker = createRequestTracker(() => 10_000);
    const actions = createAdminStudioInviteActions({
      tracker,
      getFetchImpl: () => fetchMock,
      getSessionState: () => makeAuthenticatedSession(),
      expireAuthenticatedSession: vi.fn(),
    });

    const createOutcome = await actions.handleCreateStudioInvite({ label: "Invite 2" });
    expect(createOutcome.ok).toBe(true);
    expect(actions.adminStudioInvites().invites.map((i) => i.name)).toEqual([INVITE_2.name]);

    await actions.loadStudioInvites(tracker.currentGeneration());
    expect(actions.adminStudioInvites().invites.map((i) => i.name)).toEqual([
      INVITE_2.name,
      INVITE_1.name,
    ]);

    await actions.loadStudioInvites(tracker.currentGeneration());
    expect(actions.adminStudioInvites().invites.map((i) => i.name)).toEqual([INVITE_1.name]);
    tracker.dispose();
  });
});
