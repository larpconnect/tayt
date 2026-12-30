import { afterEach, describe, expect, it, vi } from "vitest";
import {
  createStudioInvite,
  extractStudioInviteId,
  inspectStudioInvite,
  listStudioInvites,
  parseCreateStudioInviteResponse,
  parseInspectStudioInviteResponse,
  parseListStudioInvitesResponse,
  parseStudioInvite,
  revokeStudioInvite,
  type StudioInvite,
} from "./studioInviteClient.ts";

const INVITE_UUID_1 = "01950000-0000-7000-8000-000000000001";
const INVITE_UUID_2 = "01950000-0000-7000-8000-000000000002";
const VALID_TOKEN = "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789-_AbCdE";

const ACTIVE_INVITE: StudioInvite = {
  name: `studioInvites/${INVITE_UUID_1}`,
  state: "ACTIVE",
  restrictedEmail: "founder@example.org",
  label: "Spring Convention",
  createTime: "2026-12-29T10:00:00Z",
  expireTime: "2027-01-05T10:00:00Z",
};

const REDEEMED_INVITE: StudioInvite = {
  name: `studioInvites/${INVITE_UUID_2}`,
  state: "REDEEMED",
  createTime: "2026-12-28T10:00:00Z",
  expireTime: "2027-01-04T10:00:00Z",
  redeemTime: "2026-12-28T11:00:00Z",
  redeemedStudio: "studios/550e8400-e29b-41d4-a716-446655440010",
  redeemedStudioAlias: "emerald-troupe",
};

function jsonResponse(status: number, body: unknown, contentType = "application/json"): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": contentType },
  });
}

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

describe("extractStudioInviteId and invite payload parsers", () => {
  it("extracts valid RFC 9562 UUIDv7 IDs from canonical resource names and rejects invalid names", () => {
    expect(extractStudioInviteId(`studioInvites/${INVITE_UUID_1}`)).toBe(INVITE_UUID_1);
    expect(extractStudioInviteId("studios/01950000-0000-7000-8000-000000000001")).toBeNull();
    expect(extractStudioInviteId("studioInvites/550e8400-e29b-41d4-a716-446655440000")).toBeNull();
    expect(extractStudioInviteId("studioInvites/not-a-uuid")).toBeNull();
  });

  it("parses all 4 StudioInvite states and rejects malformed shapes", () => {
    expect(parseStudioInvite(ACTIVE_INVITE)).toEqual(ACTIVE_INVITE);
    expect(parseStudioInvite(REDEEMED_INVITE)).toEqual(REDEEMED_INVITE);

    const revokedInvite: StudioInvite = {
      name: `studioInvites/${INVITE_UUID_1}`,
      state: "REVOKED",
      createTime: "2026-12-29T10:00:00Z",
      expireTime: "2027-01-05T10:00:00Z",
      revokeTime: "2026-12-29T12:00:00Z",
    };
    expect(parseStudioInvite(revokedInvite)).toEqual(revokedInvite);

    const expiredInvite: StudioInvite = {
      name: `studioInvites/${INVITE_UUID_1}`,
      state: "EXPIRED",
      createTime: "2026-12-20T10:00:00Z",
      expireTime: "2026-12-27T10:00:00Z",
    };
    expect(parseStudioInvite(expiredInvite)).toEqual(expiredInvite);

    const invalidCases: unknown[] = [
      null,
      [],
      "invalid",
      { ...ACTIVE_INVITE, name: 123 },
      { ...ACTIVE_INVITE, name: "studioInvites/bad" },
      { ...ACTIVE_INVITE, state: "UNKNOWN" },
      { ...ACTIVE_INVITE, createTime: " " },
      { ...ACTIVE_INVITE, expireTime: "" },
      { ...ACTIVE_INVITE, restrictedEmail: "" },
      { ...ACTIVE_INVITE, label: "  " },
      { ...REDEEMED_INVITE, redeemTime: "" },
      { ...revokedInvite, revokeTime: 42 },
      { ...REDEEMED_INVITE, redeemedStudio: " " },
      { ...REDEEMED_INVITE, redeemedStudioAlias: "" },
    ];
    for (const candidate of invalidCases) {
      expect(parseStudioInvite(candidate)).toBeNull();
    }
  });

  it("parses create, list, and discriminated non-PII inspect payloads strictly", () => {
    expect(
      parseCreateStudioInviteResponse({
        studioInvite: ACTIVE_INVITE,
        inviteToken: VALID_TOKEN,
      }),
    ).toEqual({
      studioInvite: ACTIVE_INVITE,
      inviteToken: VALID_TOKEN,
    });
    expect(parseCreateStudioInviteResponse(null)).toBeNull();
    expect(
      parseCreateStudioInviteResponse({ studioInvite: ACTIVE_INVITE, inviteToken: "bad" }),
    ).toBeNull();
    expect(
      parseCreateStudioInviteResponse({ studioInvite: null, inviteToken: VALID_TOKEN }),
    ).toBeNull();

    expect(
      parseListStudioInvitesResponse({
        studioInvites: [ACTIVE_INVITE, REDEEMED_INVITE],
        nextPageToken: "opaque-token",
      }),
    ).toEqual({
      studioInvites: [ACTIVE_INVITE, REDEEMED_INVITE],
      nextPageToken: "opaque-token",
    });
    expect(parseListStudioInvitesResponse(null)).toBeNull();
    expect(parseListStudioInvitesResponse({ studioInvites: "bad", nextPageToken: "" })).toBeNull();
    expect(parseListStudioInvitesResponse({ studioInvites: [], nextPageToken: 123 })).toBeNull();
    expect(
      parseListStudioInvitesResponse({ studioInvites: [{ bad: true }], nextPageToken: "" }),
    ).toBeNull();

    expect(
      parseInspectStudioInviteResponse({ status: "USABLE", expireTime: "2027-01-05T10:00:00Z" }),
    ).toEqual({
      status: "USABLE",
      expireTime: "2027-01-05T10:00:00Z",
    });
    expect(parseInspectStudioInviteResponse({ status: "USABLE" })).toBeNull();
    expect(parseInspectStudioInviteResponse({ status: "USABLE", expireTime: " " })).toBeNull();

    for (const status of [
      "EMAIL_MISMATCH",
      "EXPIRED",
      "ALREADY_REDEEMED",
      "REVOKED",
      "INVALID_TOKEN",
    ] as const) {
      expect(parseInspectStudioInviteResponse({ status })).toEqual({ status });
      expect(
        parseInspectStudioInviteResponse({ status, expireTime: "2027-01-05T10:00:00Z" }),
      ).toBeNull();
    }
    expect(parseInspectStudioInviteResponse(null)).toBeNull();
    expect(parseInspectStudioInviteResponse({ status: "UNKNOWN" })).toBeNull();
  });
});

describe("studioInviteClient HTTP operations", () => {
  it("createStudioInvite posts JSON with X-XSRF-TOKEN and handles 201, ProblemDetail, fallback, malformed, invalid JSON, and network errors", async () => {
    const cookieSpy = vi.spyOn(document, "cookie", "get").mockReturnValue("XSRF-TOKEN=csrf-mint");
    try {
      const controller = new AbortController();
      const createdPayload = { studioInvite: ACTIVE_INVITE, inviteToken: VALID_TOKEN };
      const successFetch = vi.fn<typeof fetch>(async () => jsonResponse(201, createdPayload));

      const created = await createStudioInvite(
        { restrictedEmail: "founder@example.org", label: "Spring Convention" },
        successFetch,
        controller.signal,
      );
      expect(created).toEqual({
        ok: true,
        data: createdPayload,
        httpStatus: 201,
        errorDetail: null,
      });
      expect(successFetch).toHaveBeenCalledWith("/api/v1/studioInvites", {
        method: "POST",
        cache: "no-store",
        credentials: "same-origin",
        headers: {
          Accept: "application/json, application/problem+json",
          "Content-Type": "application/json",
          "X-XSRF-TOKEN": "csrf-mint",
        },
        body: JSON.stringify({
          restrictedEmail: "founder@example.org",
          label: "Spring Convention",
        }),
        signal: controller.signal,
      });

      // Default globalThis.fetch path
      vi.stubGlobal("fetch", successFetch);
      expect((await createStudioInvite({})).ok).toBe(true);

      const problemFetch = vi.fn<typeof fetch>(async () =>
        jsonResponse(
          403,
          {
            type: "about:blank",
            title: "Forbidden",
            status: 403,
            detail: "Instance Admin access required.",
            instance: "/api/v1/studioInvites",
          },
          "application/problem+json",
        ),
      );
      expect(await createStudioInvite({}, problemFetch)).toEqual({
        ok: false,
        data: null,
        httpStatus: 403,
        errorDetail: "Instance Admin access required.",
      });

      const fallbackFetch = vi.fn<typeof fetch>(async () => jsonResponse(503, {}));
      expect(await createStudioInvite({}, fallbackFetch)).toEqual({
        ok: false,
        data: null,
        httpStatus: 503,
        errorDetail: "Unable to create a studio invite right now. Please try again.",
      });

      const malformed201 = vi.fn<typeof fetch>(async () => jsonResponse(201, { invalid: true }));
      expect(await createStudioInvite({}, malformed201)).toEqual({
        ok: false,
        data: null,
        httpStatus: 201,
        errorDetail: "Unable to create a studio invite right now. Please try again.",
      });

      const invalidJson = vi.fn<typeof fetch>(
        async () => new Response("not-json", { status: 500 }),
      );
      expect(await createStudioInvite({}, invalidJson)).toEqual({
        ok: false,
        data: null,
        httpStatus: 500,
        errorDetail: "Unable to create a studio invite right now. Please try again.",
      });

      const offlineFetch = vi.fn<typeof fetch>(async () => {
        throw new TypeError("offline");
      });
      expect(await createStudioInvite({}, offlineFetch)).toEqual({
        ok: false,
        data: null,
        httpStatus: null,
        errorDetail: "Unable to reach Skein while creating a studio invite. Please try again.",
      });
    } finally {
      cookieSpy.mockRestore();
    }
  });

  it("listStudioInvites fetches single pages with optional pageSize/pageToken query parameters", async () => {
    const fetchMock = vi.fn<typeof fetch>(async () =>
      jsonResponse(200, { studioInvites: [ACTIVE_INVITE], nextPageToken: "next-cursor" }),
    );
    vi.stubGlobal("fetch", fetchMock);

    const defaultResult = await listStudioInvites();
    expect(defaultResult).toEqual({
      ok: true,
      data: { studioInvites: [ACTIVE_INVITE], nextPageToken: "next-cursor" },
      httpStatus: 200,
      errorDetail: null,
    });
    expect(fetchMock).toHaveBeenLastCalledWith("/api/v1/studioInvites", {
      cache: "no-store",
      credentials: "same-origin",
      headers: { Accept: "application/json, application/problem+json" },
    });

    await listStudioInvites({ pageSize: 20 }, fetchMock);
    expect(fetchMock).toHaveBeenLastCalledWith(
      "/api/v1/studioInvites?pageSize=20",
      expect.any(Object),
    );

    await listStudioInvites({ pageSize: 20, pageToken: "tok+1" }, fetchMock);
    expect(fetchMock).toHaveBeenLastCalledWith(
      "/api/v1/studioInvites?pageSize=20&pageToken=tok%2B1",
      expect.any(Object),
    );

    await listStudioInvites({ pageToken: "" }, fetchMock);
    expect(fetchMock).toHaveBeenLastCalledWith("/api/v1/studioInvites", expect.any(Object));
  });

  it("revokeStudioInvite sends Content-Type application/json, body '{}', and X-XSRF-TOKEN", async () => {
    const cookieSpy = vi.spyOn(document, "cookie", "get").mockReturnValue("XSRF-TOKEN=csrf-revoke");
    try {
      const revoked: StudioInvite = {
        ...ACTIVE_INVITE,
        state: "REVOKED",
        revokeTime: "2026-12-29T12:00:00Z",
      };
      const fetchMock = vi.fn<typeof fetch>(async () => jsonResponse(200, revoked));
      vi.stubGlobal("fetch", fetchMock);

      const result = await revokeStudioInvite(INVITE_UUID_1);
      expect(result).toEqual({
        ok: true,
        data: revoked,
        httpStatus: 200,
        errorDetail: null,
      });
      expect(fetchMock).toHaveBeenCalledWith(`/api/v1/studioInvites/${INVITE_UUID_1}:revoke`, {
        method: "POST",
        cache: "no-store",
        credentials: "same-origin",
        headers: {
          Accept: "application/json, application/problem+json",
          "Content-Type": "application/json",
          "X-XSRF-TOKEN": "csrf-revoke",
        },
        body: "{}",
      });

      const conflictFetch = vi.fn<typeof fetch>(async () =>
        jsonResponse(
          409,
          {
            type: "about:blank",
            title: "Conflict",
            status: 409,
            detail: "Redeemed studio invites cannot be revoked.",
            instance: `/api/v1/studioInvites/${INVITE_UUID_1}:revoke`,
          },
          "application/problem+json",
        ),
      );
      expect(await revokeStudioInvite(INVITE_UUID_1, conflictFetch)).toEqual({
        ok: false,
        data: null,
        httpStatus: 409,
        errorDetail: "Redeemed studio invites cannot be revoked.",
      });
    } finally {
      cookieSpy.mockRestore();
    }
  });

  it("inspectStudioInvite posts inviteToken with X-XSRF-TOKEN and parses non-PII statuses", async () => {
    const cookieSpy = vi
      .spyOn(document, "cookie", "get")
      .mockReturnValue("XSRF-TOKEN=csrf-inspect");
    try {
      const fetchMock = vi.fn<typeof fetch>(async () =>
        jsonResponse(200, { status: "USABLE", expireTime: "2027-01-05T10:00:00Z" }),
      );
      vi.stubGlobal("fetch", fetchMock);

      const result = await inspectStudioInvite({ inviteToken: VALID_TOKEN });
      expect(result).toEqual({
        ok: true,
        data: { status: "USABLE", expireTime: "2027-01-05T10:00:00Z" },
        httpStatus: 200,
        errorDetail: null,
      });
      expect(fetchMock).toHaveBeenCalledWith("/api/v1/studioInvites:inspect", {
        method: "POST",
        cache: "no-store",
        credentials: "same-origin",
        headers: {
          Accept: "application/json, application/problem+json",
          "Content-Type": "application/json",
          "X-XSRF-TOKEN": "csrf-inspect",
        },
        body: JSON.stringify({ inviteToken: VALID_TOKEN }),
      });

      const unauthFetch = vi.fn<typeof fetch>(async () =>
        jsonResponse(
          401,
          {
            type: "about:blank",
            title: "Unauthorized",
            status: 401,
            detail: "Session expired.",
            instance: "/api/v1/studioInvites:inspect",
          },
          "application/problem+json",
        ),
      );
      expect(await inspectStudioInvite({ inviteToken: VALID_TOKEN }, unauthFetch)).toEqual({
        ok: false,
        data: null,
        httpStatus: 401,
        errorDetail: "Session expired.",
      });
    } finally {
      cookieSpy.mockRestore();
    }
  });
});
