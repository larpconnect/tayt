import { afterEach, describe, expect, it, vi } from "vitest";
import {
  approveStudioRequest,
  cancelStudioRequest,
  createStudioRequest,
  extractStudioRequestId,
  listStudioRequests,
  parseListStudioRequestsResponse,
  parseRequesterStudioRequest,
  parseStudioRequest,
  rejectStudioRequest,
  type StudioRequest,
  stripAdminStudioRequestFields,
} from "./studioRequestClient.ts";

const REQUEST_UUID_1 = "01950000-0000-7000-8000-000000000101";
const REQUEST_UUID_2 = "01950000-0000-7000-8000-000000000102";

const PENDING_ADMIN_REQUEST: StudioRequest = {
  name: `studioRequests/${REQUEST_UUID_1}`,
  state: "PENDING",
  displayName: "Emerald Troupe",
  alias: "emerald-troupe",
  description: "Pacific Northwest parlour larps.",
  requestNote: "Running seasonal conventions since 2022.",
  createTime: "2026-12-30T10:00:00Z",
  requester: "users/550e8400-e29b-41d4-a716-446655440000",
  requesterDisplayName: "Ada Lovelace",
  requesterEmail: "ada@example.com",
};

const REJECTED_ADMIN_REQUEST: StudioRequest = {
  name: `studioRequests/${REQUEST_UUID_2}`,
  state: "REJECTED",
  displayName: "Cobalt Guild",
  alias: "cobalt-guild",
  createTime: "2026-12-29T10:00:00Z",
  rejectTime: "2026-12-29T12:00:00Z",
  sharedRejectionReason: "Please clarify your organizer code of conduct.",
  requester: "users/550e8400-e29b-41d4-a716-446655440000",
  requesterDisplayName: "Ada Lovelace",
  requesterEmail: "ada@example.com",
  privateRejectionReason: "Duplicate submission while verifying domain ownership.",
  decidedBy: "users/550e8400-e29b-41d4-a716-446655440099",
  decidedByEmail: "admin@example.org",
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

describe("extractStudioRequestId and StudioRequest parsers", () => {
  it("extracts canonical RFC 9562 UUIDv7 IDs and rejects malformed resource names", () => {
    expect(extractStudioRequestId(`studioRequests/${REQUEST_UUID_1}`)).toBe(REQUEST_UUID_1);
    expect(extractStudioRequestId("studios/01950000-0000-7000-8000-000000000101")).toBeNull();
    expect(
      extractStudioRequestId("studioRequests/550e8400-e29b-41d4-a716-446655440000"),
    ).toBeNull();
    expect(extractStudioRequestId("studioRequests/not-a-uuid")).toBeNull();
  });

  it("parses all 4 StudioRequest states, strips admin fields on requester projections, and rejects invalid shapes", () => {
    expect(parseStudioRequest(PENDING_ADMIN_REQUEST)).toEqual(PENDING_ADMIN_REQUEST);
    expect(parseStudioRequest(REJECTED_ADMIN_REQUEST)).toEqual(REJECTED_ADMIN_REQUEST);

    const approvedRequest: StudioRequest = {
      name: `studioRequests/${REQUEST_UUID_1}`,
      state: "APPROVED",
      displayName: "Emerald Troupe",
      alias: "emerald-troupe",
      createTime: "2026-12-30T10:00:00Z",
      approveTime: "2026-12-30T11:00:00Z",
      approvedStudio: "studios/550e8400-e29b-41d4-a716-446655440010",
      approvedStudioAlias: "emerald-troupe",
      decidedBy: "users/550e8400-e29b-41d4-a716-446655440099",
      decidedByEmail: "admin@example.org",
    };
    expect(parseStudioRequest(approvedRequest)).toEqual(approvedRequest);

    const cancelledRequest: StudioRequest = {
      name: `studioRequests/${REQUEST_UUID_1}`,
      state: "CANCELLED",
      displayName: "Emerald Troupe",
      alias: "emerald-troupe",
      createTime: "2026-12-30T10:00:00Z",
      cancelTime: "2026-12-30T10:15:00Z",
    };
    expect(parseStudioRequest(cancelledRequest)).toEqual(cancelledRequest);

    const stripped = parseRequesterStudioRequest(REJECTED_ADMIN_REQUEST);
    expect(stripped).toEqual({
      name: `studioRequests/${REQUEST_UUID_2}`,
      state: "REJECTED",
      displayName: "Cobalt Guild",
      alias: "cobalt-guild",
      createTime: "2026-12-29T10:00:00Z",
      rejectTime: "2026-12-29T12:00:00Z",
      sharedRejectionReason: "Please clarify your organizer code of conduct.",
    });
    expect(stripped).not.toHaveProperty("privateRejectionReason");
    expect(stripped).not.toHaveProperty("decidedBy");
    expect(stripped).not.toHaveProperty("decidedByEmail");
    expect(stripped).not.toHaveProperty("requesterEmail");
    expect(stripAdminStudioRequestFields(PENDING_ADMIN_REQUEST)).not.toHaveProperty("requester");
    expect(parseRequesterStudioRequest(null)).toBeNull();

    const invalidCases: unknown[] = [
      null,
      [],
      "invalid",
      { ...PENDING_ADMIN_REQUEST, name: 123 },
      { ...PENDING_ADMIN_REQUEST, name: "studioRequests/bad" },
      { ...PENDING_ADMIN_REQUEST, state: "UNKNOWN" },
      { ...PENDING_ADMIN_REQUEST, displayName: "   " },
      { ...PENDING_ADMIN_REQUEST, alias: "" },
      { ...PENDING_ADMIN_REQUEST, createTime: "" },
      { ...PENDING_ADMIN_REQUEST, description: "" },
      { ...PENDING_ADMIN_REQUEST, requestNote: " " },
      { ...REJECTED_ADMIN_REQUEST, sharedRejectionReason: "" },
      { ...REJECTED_ADMIN_REQUEST, privateRejectionReason: "" },
      { ...REJECTED_ADMIN_REQUEST, decidedByEmail: 42 },
    ];
    for (const candidate of invalidCases) {
      expect(parseStudioRequest(candidate)).toBeNull();
    }
  });

  it("parses ListStudioRequestsResponse with optional nextPageToken and optional requester sanitization", () => {
    expect(
      parseListStudioRequestsResponse({
        studioRequests: [PENDING_ADMIN_REQUEST, REJECTED_ADMIN_REQUEST],
        nextPageToken: "cursor-2",
      }),
    ).toEqual({
      studioRequests: [PENDING_ADMIN_REQUEST, REJECTED_ADMIN_REQUEST],
      nextPageToken: "cursor-2",
    });

    const requesterPage = parseListStudioRequestsResponse(
      { studioRequests: [REJECTED_ADMIN_REQUEST] },
      true,
    );
    expect(requesterPage).toEqual({
      studioRequests: [
        {
          name: `studioRequests/${REQUEST_UUID_2}`,
          state: "REJECTED",
          displayName: "Cobalt Guild",
          alias: "cobalt-guild",
          createTime: "2026-12-29T10:00:00Z",
          rejectTime: "2026-12-29T12:00:00Z",
          sharedRejectionReason: "Please clarify your organizer code of conduct.",
        },
      ],
    });

    expect(parseListStudioRequestsResponse(null)).toBeNull();
    expect(parseListStudioRequestsResponse({ studioRequests: "bad" })).toBeNull();
    expect(
      parseListStudioRequestsResponse({ studioRequests: [], nextPageToken: "   " }),
    ).toBeNull();
    expect(parseListStudioRequestsResponse({ studioRequests: [{ bad: true }] })).toBeNull();
  });
});

describe("studioRequestClient HTTP operations", () => {
  it("createStudioRequest posts JSON with X-XSRF-TOKEN and handles 201, ProblemDetail, fallback, malformed, invalid JSON, and offline errors", async () => {
    const cookieSpy = vi
      .spyOn(document, "cookie", "get")
      .mockReturnValue("XSRF-TOKEN=csrf-req-create");
    try {
      const controller = new AbortController();
      const fetchMock = vi.fn<typeof fetch>(async () => jsonResponse(201, PENDING_ADMIN_REQUEST));

      const created = await createStudioRequest(
        {
          displayName: "Emerald Troupe",
          alias: "emerald-troupe",
          description: "Pacific Northwest parlour larps.",
          requestNote: "Running seasonal conventions since 2022.",
        },
        fetchMock,
        controller.signal,
      );
      expect(created.ok).toBe(true);
      if (created.ok) {
        expect(created.data).not.toHaveProperty("requesterEmail");
      }
      expect(fetchMock).toHaveBeenCalledWith("/api/v1/studioRequests", {
        method: "POST",
        cache: "no-store",
        credentials: "same-origin",
        headers: {
          Accept: "application/json, application/problem+json",
          "Content-Type": "application/json",
          "X-XSRF-TOKEN": "csrf-req-create",
        },
        body: JSON.stringify({
          displayName: "Emerald Troupe",
          alias: "emerald-troupe",
          description: "Pacific Northwest parlour larps.",
          requestNote: "Running seasonal conventions since 2022.",
        }),
        signal: controller.signal,
      });

      vi.stubGlobal("fetch", fetchMock);
      expect((await createStudioRequest({ displayName: "Emerald", alias: "emerald" })).ok).toBe(
        true,
      );

      const conflictFetch = vi.fn<typeof fetch>(async () =>
        jsonResponse(
          409,
          {
            type: "about:blank",
            title: "Conflict",
            status: 409,
            detail: "Studio alias is already reserved by a pending request.",
            instance: "/api/v1/studioRequests",
          },
          "application/problem+json",
        ),
      );
      expect(
        await createStudioRequest({ displayName: "Emerald", alias: "emerald" }, conflictFetch),
      ).toEqual({
        ok: false,
        data: null,
        httpStatus: 409,
        errorDetail: "Studio alias is already reserved by a pending request.",
      });

      const fallbackFetch = vi.fn<typeof fetch>(async () => jsonResponse(503, {}));
      expect(
        await createStudioRequest({ displayName: "Emerald", alias: "emerald" }, fallbackFetch),
      ).toEqual({
        ok: false,
        data: null,
        httpStatus: 503,
        errorDetail: "Unable to submit your studio request right now. Please try again.",
      });

      const malformed201 = vi.fn<typeof fetch>(async () => jsonResponse(201, { invalid: true }));
      expect(
        await createStudioRequest({ displayName: "Emerald", alias: "emerald" }, malformed201),
      ).toEqual({
        ok: false,
        data: null,
        httpStatus: 201,
        errorDetail: "Unable to submit your studio request right now. Please try again.",
      });

      const invalidJson = vi.fn<typeof fetch>(
        async () => new Response("not-json", { status: 500 }),
      );
      expect(
        await createStudioRequest({ displayName: "Emerald", alias: "emerald" }, invalidJson),
      ).toEqual({
        ok: false,
        data: null,
        httpStatus: 500,
        errorDetail: "Unable to submit your studio request right now. Please try again.",
      });

      const offlineFetch = vi.fn<typeof fetch>(async () => {
        throw new TypeError("offline");
      });
      expect(
        await createStudioRequest({ displayName: "Emerald", alias: "emerald" }, offlineFetch),
      ).toEqual({
        ok: false,
        data: null,
        httpStatus: null,
        errorDetail:
          "Unable to reach Skein while submitting your studio request. Please try again.",
      });
    } finally {
      cookieSpy.mockRestore();
    }
  });

  it("listStudioRequests supports mine, state, pageSize, and pageToken query parameters", async () => {
    const fetchMock = vi.fn<typeof fetch>(async () =>
      jsonResponse(200, {
        studioRequests: [REJECTED_ADMIN_REQUEST],
        nextPageToken: "cursor-next",
      }),
    );
    vi.stubGlobal("fetch", fetchMock);

    const adminPage = await listStudioRequests();
    expect(adminPage.ok).toBe(true);
    if (adminPage.ok) {
      expect(adminPage.data.studioRequests[0]?.privateRejectionReason).toBe(
        "Duplicate submission while verifying domain ownership.",
      );
    }
    expect(fetchMock).toHaveBeenLastCalledWith("/api/v1/studioRequests", {
      cache: "no-store",
      credentials: "same-origin",
      headers: { Accept: "application/json, application/problem+json" },
    });

    const ownPage = await listStudioRequests(
      { mine: true, state: "REJECTED", pageSize: 20, pageToken: "tok+1" },
      fetchMock,
    );
    expect(ownPage.ok).toBe(true);
    if (ownPage.ok) {
      expect(ownPage.data.studioRequests[0]).not.toHaveProperty("privateRejectionReason");
    }
    expect(fetchMock).toHaveBeenLastCalledWith(
      "/api/v1/studioRequests?mine=true&state=REJECTED&pageSize=20&pageToken=tok%2B1",
      expect.any(Object),
    );

    await listStudioRequests({ pageToken: "" }, fetchMock);
    expect(fetchMock).toHaveBeenLastCalledWith("/api/v1/studioRequests", expect.any(Object));
  });

  it("cancelStudioRequest, approveStudioRequest, and rejectStudioRequest echo X-XSRF-TOKEN and normalize resource IDs", async () => {
    const cookieSpy = vi
      .spyOn(document, "cookie", "get")
      .mockReturnValue("XSRF-TOKEN=csrf-actions");
    try {
      const cancelledPayload: StudioRequest = {
        ...PENDING_ADMIN_REQUEST,
        state: "CANCELLED",
        cancelTime: "2026-12-30T10:20:00Z",
      };
      const approvedPayload: StudioRequest = {
        ...PENDING_ADMIN_REQUEST,
        state: "APPROVED",
        approveTime: "2026-12-30T10:25:00Z",
        approvedStudio: "studios/550e8400-e29b-41d4-a716-446655440010",
        approvedStudioAlias: "emerald-troupe",
        decidedByEmail: "admin@example.org",
      };

      const fetchMock = vi.fn<typeof fetch>(async (input) => {
        const url = String(input);
        if (url.endsWith(":cancel")) {
          return jsonResponse(200, cancelledPayload);
        }
        if (url.endsWith(":approve")) {
          return jsonResponse(200, approvedPayload);
        }
        return jsonResponse(200, REJECTED_ADMIN_REQUEST);
      });
      vi.stubGlobal("fetch", fetchMock);

      const cancelled = await cancelStudioRequest(`studioRequests/${REQUEST_UUID_1}`);
      expect(cancelled.ok).toBe(true);
      if (cancelled.ok) {
        expect(cancelled.data.state).toBe("CANCELLED");
        expect(cancelled.data).not.toHaveProperty("requesterEmail");
      }
      expect(fetchMock).toHaveBeenLastCalledWith(
        `/api/v1/studioRequests/${REQUEST_UUID_1}:cancel`,
        {
          method: "POST",
          cache: "no-store",
          credentials: "same-origin",
          headers: {
            Accept: "application/json, application/problem+json",
            "Content-Type": "application/json",
            "X-XSRF-TOKEN": "csrf-actions",
          },
          body: "{}",
        },
      );

      const approved = await approveStudioRequest(REQUEST_UUID_1);
      expect(approved.ok).toBe(true);
      if (approved.ok) {
        expect(approved.data.decidedByEmail).toBe("admin@example.org");
      }
      expect(fetchMock).toHaveBeenLastCalledWith(
        `/api/v1/studioRequests/${REQUEST_UUID_1}:approve`,
        expect.objectContaining({
          method: "POST",
          body: "{}",
          headers: expect.objectContaining({ "X-XSRF-TOKEN": "csrf-actions" }),
        }),
      );

      const rejectedDefault = await rejectStudioRequest(REQUEST_UUID_2);
      expect(rejectedDefault.ok).toBe(true);
      expect(fetchMock).toHaveBeenLastCalledWith(
        `/api/v1/studioRequests/${REQUEST_UUID_2}:reject`,
        expect.objectContaining({
          method: "POST",
          body: "{}",
          headers: expect.objectContaining({ "X-XSRF-TOKEN": "csrf-actions" }),
        }),
      );

      const rejectedWithReasons = await rejectStudioRequest(`studioRequests/${REQUEST_UUID_2}`, {
        sharedReason: "Please clarify your organizer code of conduct.",
        privateReason: "Duplicate submission while verifying domain ownership.",
      });
      expect(rejectedWithReasons.ok).toBe(true);
      expect(fetchMock).toHaveBeenLastCalledWith(
        `/api/v1/studioRequests/${REQUEST_UUID_2}:reject`,
        expect.objectContaining({
          body: JSON.stringify({
            sharedReason: "Please clarify your organizer code of conduct.",
            privateReason: "Duplicate submission while verifying domain ownership.",
          }),
        }),
      );
    } finally {
      cookieSpy.mockRestore();
    }
  });
});
