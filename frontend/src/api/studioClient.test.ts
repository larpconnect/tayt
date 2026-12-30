import { describe, expect, it, vi } from "vitest";
import {
  createStudio,
  getStudio,
  listMyStudios,
  parseListStudiosResponse,
  parseStudio,
} from "./studioClient.ts";

const SAMPLE_STUDIO = {
  name: "studios/550e8400-e29b-41d4-a716-446655440010",
  alias: "emerald-troupe",
  displayName: "Emerald Troupe",
  description: "Pacific Northwest parlour larps.\nMonthly one-shots.",
  viewerIsStudioAdmin: true,
  createTime: "2026-12-28T18:00:00Z",
  updateTime: "2026-12-28T18:00:00Z",
};

const SECOND_STUDIO = {
  name: "studios/550e8400-e29b-41d4-a716-446655440011",
  alias: "raven-collective",
  displayName: "Raven Collective",
  viewerIsStudioAdmin: true,
  createTime: "2026-12-28T19:00:00Z",
  updateTime: "2026-12-28T19:00:00Z",
};

function jsonResponse(status: number, body: unknown, contentType = "application/json"): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": contentType },
  });
}

describe("studioClient payload parsers", () => {
  it("parses complete and minimal Studio payloads and rejects malformed shapes", () => {
    expect(parseStudio(SAMPLE_STUDIO)).toEqual(SAMPLE_STUDIO);
    expect(parseStudio(SECOND_STUDIO)).toEqual(SECOND_STUDIO);

    const invalidCases: unknown[] = [
      null,
      [],
      { ...SAMPLE_STUDIO, name: "" },
      { ...SAMPLE_STUDIO, alias: "  " },
      { ...SAMPLE_STUDIO, displayName: "" },
      { ...SAMPLE_STUDIO, viewerIsStudioAdmin: "true" },
      { ...SAMPLE_STUDIO, createTime: "" },
      { ...SAMPLE_STUDIO, updateTime: "" },
      { ...SAMPLE_STUDIO, description: "   " },
    ];
    for (const invalid of invalidCases) {
      expect(parseStudio(invalid)).toBeNull();
    }
  });

  it("parses ListStudiosResponse payloads and rejects malformed entries", () => {
    expect(
      parseListStudiosResponse({
        studios: [SAMPLE_STUDIO, SECOND_STUDIO],
        nextPageToken: "cursor-1",
      }),
    ).toEqual({
      studios: [SAMPLE_STUDIO, SECOND_STUDIO],
      nextPageToken: "cursor-1",
    });

    const invalidCases: unknown[] = [
      null,
      { studios: "bad", nextPageToken: "" },
      { studios: [SAMPLE_STUDIO], nextPageToken: 123 },
      { studios: [{ bad: true }], nextPageToken: "" },
    ];
    for (const invalid of invalidCases) {
      expect(parseListStudiosResponse(invalid)).toBeNull();
    }
  });
});

describe("listMyStudios", () => {
  it("fetches GET /api/v1/studios?mine=true&pageSize=100 with same-origin credentials and AbortSignal", async () => {
    const controller = new AbortController();
    const fetchMock = vi.fn<typeof fetch>(async () =>
      jsonResponse(200, {
        studios: [SAMPLE_STUDIO],
        nextPageToken: "",
      }),
    );

    const result = await listMyStudios(fetchMock, controller.signal);

    expect(fetchMock).toHaveBeenCalledWith("/api/v1/studios?mine=true&pageSize=100", {
      cache: "no-store",
      credentials: "same-origin",
      headers: { Accept: "application/json, application/problem+json" },
      signal: controller.signal,
    });
    expect(result).toEqual({
      ok: true,
      data: [SAMPLE_STUDIO],
      httpStatus: 200,
      errorDetail: null,
    });
  });

  it("follows nextPageToken with URL encoding and fails closed on cycles, blank tokens, or page cap", async () => {
    const pagedFetch = vi.fn<typeof fetch>(async (input) => {
      if (input === "/api/v1/studios?mine=true&pageSize=100") {
        return jsonResponse(200, {
          studios: [SAMPLE_STUDIO],
          nextPageToken: "tok+1/a=b",
        });
      }
      if (input === "/api/v1/studios?mine=true&pageSize=100&pageToken=tok%2B1%2Fa%3Db") {
        return jsonResponse(200, {
          studios: [SECOND_STUDIO],
          nextPageToken: "",
        });
      }
      throw new Error(`Unexpected URL: ${String(input)}`);
    });

    expect(await listMyStudios(pagedFetch)).toEqual({
      ok: true,
      data: [SAMPLE_STUDIO, SECOND_STUDIO],
      httpStatus: 200,
      errorDetail: null,
    });

    const cycleFetch = vi
      .fn<typeof fetch>()
      .mockResolvedValueOnce(jsonResponse(200, { studios: [SAMPLE_STUDIO], nextPageToken: "dup" }))
      .mockResolvedValueOnce(jsonResponse(200, { studios: [SECOND_STUDIO], nextPageToken: "dup" }));
    expect(await listMyStudios(cycleFetch)).toEqual({
      ok: false,
      data: null,
      httpStatus: 200,
      errorDetail: "Received an unexpected response while loading your studios.",
    });

    const blankTokenFetch = vi.fn<typeof fetch>(async () =>
      jsonResponse(200, { studios: [SAMPLE_STUDIO], nextPageToken: "   " }),
    );
    expect(await listMyStudios(blankTokenFetch)).toEqual({
      ok: false,
      data: null,
      httpStatus: 200,
      errorDetail: "Received an unexpected response while loading your studios.",
    });

    let page = 0;
    const unboundedFetch = vi.fn<typeof fetch>(async () => {
      page += 1;
      return jsonResponse(200, { studios: [], nextPageToken: `cursor-${page}` });
    });
    expect(await listMyStudios(unboundedFetch)).toEqual({
      ok: false,
      data: null,
      httpStatus: 200,
      errorDetail: "Received an unexpected response while loading your studios.",
    });
    expect(unboundedFetch).toHaveBeenCalledTimes(20);
  });

  it("handles ProblemDetail, malformed 200, invalid JSON, and network errors", async () => {
    const problemFetch = vi.fn<typeof fetch>(async () =>
      jsonResponse(
        401,
        {
          type: "about:blank",
          title: "Unauthorized",
          status: 401,
          detail: "Authentication is required.",
          instance: "/api/v1/studios",
        },
        "application/problem+json",
      ),
    );
    expect(await listMyStudios(problemFetch)).toEqual({
      ok: false,
      data: null,
      httpStatus: 401,
      errorDetail: "Authentication is required.",
    });

    const malformedFetch = vi.fn<typeof fetch>(async () => jsonResponse(200, { wrong: true }));
    expect(await listMyStudios(malformedFetch)).toEqual({
      ok: false,
      data: null,
      httpStatus: 200,
      errorDetail: "Received an unexpected response while loading your studios.",
    });

    const htmlFetch = vi.fn<typeof fetch>(
      async () => new Response("<html>502</html>", { status: 502 }),
    );
    expect(await listMyStudios(htmlFetch)).toEqual({
      ok: false,
      data: null,
      httpStatus: 502,
      errorDetail: "Received an unexpected response while loading your studios.",
    });

    const networkFetch = vi.fn<typeof fetch>(async () => {
      throw new TypeError("offline");
    });
    expect(await listMyStudios(networkFetch)).toEqual({
      ok: false,
      data: null,
      httpStatus: null,
      errorDetail: "Unable to load your studios right now.",
    });
  });
});

describe("createStudio", () => {
  it("posts JSON to /api/v1/studios echoing XSRF-TOKEN in X-XSRF-TOKEN and returns 201 Studio", async () => {
    const controller = new AbortController();
    const fetchMock = vi.fn<typeof fetch>(async () => jsonResponse(201, SAMPLE_STUDIO));
    const cookieSpy = vi
      .spyOn(document, "cookie", "get")
      .mockReturnValue("XSRF-TOKEN=csrf-studio-token%2B1");

    const payload = {
      displayName: "Emerald Troupe",
      alias: "emerald-troupe",
      description: "Pacific Northwest parlour larps.\nMonthly one-shots.",
    };

    try {
      const result = await createStudio(payload, fetchMock, controller.signal);

      expect(fetchMock).toHaveBeenCalledWith("/api/v1/studios", {
        method: "POST",
        cache: "no-store",
        credentials: "same-origin",
        headers: {
          Accept: "application/json, application/problem+json",
          "Content-Type": "application/json",
          "X-XSRF-TOKEN": "csrf-studio-token+1",
        },
        body: JSON.stringify(payload),
        signal: controller.signal,
      });
      expect(result).toEqual({
        ok: true,
        data: SAMPLE_STUDIO,
        httpStatus: 201,
        errorDetail: null,
      });
    } finally {
      cookieSpy.mockRestore();
    }
  });

  it("surfaces ProblemDetail errors for 400/403/404/409/503 and handles fallback/network errors", async () => {
    const statusCases: Array<[number, string]> = [
      [400, "Studio alias must not match a UUID shape."],
      [403, "Studio creation is restricted to Instance Admins."],
      [404, "No verified user found for ownerEmail."],
      [409, "Studio alias is already in use."],
      [503, "Service is temporarily busy; retry shortly."],
    ];

    for (const [status, detail] of statusCases) {
      const fetchMock = vi.fn<typeof fetch>(async () =>
        jsonResponse(
          status,
          {
            type: "about:blank",
            title: "Error",
            status,
            detail,
            instance: "/api/v1/studios",
          },
          "application/problem+json",
        ),
      );
      expect(await createStudio({ displayName: "Test", alias: "test-studio" }, fetchMock)).toEqual({
        ok: false,
        data: null,
        httpStatus: status,
        errorDetail: detail,
      });
    }

    const fallbackFetch = vi.fn<typeof fetch>(async () => jsonResponse(500, {}));
    expect(
      await createStudio({ displayName: "Test", alias: "test-studio" }, fallbackFetch),
    ).toEqual({
      ok: false,
      data: null,
      httpStatus: 500,
      errorDetail: "Unable to create studio right now. Please try again.",
    });

    const networkFetch = vi.fn<typeof fetch>(async () => {
      throw new TypeError("offline");
    });
    expect(await createStudio({ displayName: "Test", alias: "test-studio" }, networkFetch)).toEqual(
      {
        ok: false,
        data: null,
        httpStatus: null,
        errorDetail: "Unable to reach Skein while creating your studio. Please try again.",
      },
    );
  });

  it("submits inviteToken without ownerEmail and rejects combining ownerEmail with inviteToken client-side", async () => {
    const validToken = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijk012345";
    const cookieSpy = vi
      .spyOn(document, "cookie", "get")
      .mockReturnValue("XSRF-TOKEN=csrf-invite-studio");
    try {
      const fetchMock = vi.fn<typeof fetch>(async () => jsonResponse(201, SAMPLE_STUDIO));
      const created = await createStudio(
        {
          displayName: "Emerald Troupe",
          alias: "emerald-troupe",
          inviteToken: validToken,
        },
        fetchMock,
      );

      expect(created).toEqual({
        ok: true,
        data: SAMPLE_STUDIO,
        httpStatus: 201,
        errorDetail: null,
      });
      expect(fetchMock).toHaveBeenCalledWith(
        "/api/v1/studios",
        expect.objectContaining({
          method: "POST",
          headers: {
            Accept: "application/json, application/problem+json",
            "Content-Type": "application/json",
            "X-XSRF-TOKEN": "csrf-invite-studio",
          },
          body: JSON.stringify({
            displayName: "Emerald Troupe",
            alias: "emerald-troupe",
            inviteToken: validToken,
          }),
        }),
      );

      const neverCalledFetch = vi.fn<typeof fetch>();
      expect(
        await createStudio(
          {
            displayName: "Emerald Troupe",
            alias: "emerald-troupe",
            ownerEmail: "director@example.org",
            inviteToken: validToken,
          },
          neverCalledFetch,
        ),
      ).toEqual({
        ok: false,
        data: null,
        httpStatus: null,
        errorDetail:
          "Cannot combine ownerEmail and inviteToken in the same studio creation request.",
      });
      expect(neverCalledFetch).not.toHaveBeenCalled();
    } finally {
      cookieSpy.mockRestore();
    }
  });
});

describe("getStudio", () => {
  it("fetches GET /api/v1/studios/{studio} by alias or UUIDv4 and handles 404/network errors", async () => {
    const controller = new AbortController();
    const fetchMock = vi.fn<typeof fetch>(async () => jsonResponse(200, SAMPLE_STUDIO));

    const result = await getStudio("emerald-troupe", fetchMock, controller.signal);

    expect(fetchMock).toHaveBeenCalledWith("/api/v1/studios/emerald-troupe", {
      cache: "no-store",
      credentials: "same-origin",
      headers: { Accept: "application/json, application/problem+json" },
      signal: controller.signal,
    });
    expect(result).toEqual({
      ok: true,
      data: SAMPLE_STUDIO,
      httpStatus: 200,
      errorDetail: null,
    });

    const notFoundFetch = vi.fn<typeof fetch>(async () =>
      jsonResponse(
        404,
        {
          type: "about:blank",
          title: "Not Found",
          status: 404,
          detail: "Studio not found.",
          instance: "/api/v1/studios/missing-troupe",
        },
        "application/problem+json",
      ),
    );
    expect(await getStudio("missing-troupe", notFoundFetch)).toEqual({
      ok: false,
      data: null,
      httpStatus: 404,
      errorDetail: "Studio not found.",
    });

    const networkFetch = vi.fn<typeof fetch>(async () => {
      throw new TypeError("offline");
    });
    expect(await getStudio("emerald-troupe", networkFetch)).toEqual({
      ok: false,
      data: null,
      httpStatus: null,
      errorDetail: "Unable to reach the studio service right now.",
    });
  });
});
