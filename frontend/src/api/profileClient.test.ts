import { describe, expect, it, vi } from "vitest";
import {
  completeOnboarding,
  extractProblemMessage,
  fetchMyProfile,
  fetchPronounPresets,
  parseCompleteOnboardingResponse,
  parseProfile,
  parsePronounPresets,
  updateMyProfile,
} from "./profileClient.ts";

const SAMPLE_PROFILE = {
  name: "users/550e8400-e29b-41d4-a716-446655440000/profile",
  displayName: "Rowan Vale",
  pronouns: "she/they",
  background: "Nordic and parlor larp player.\nHappy to NPC.",
  updateTime: "2026-12-26T20:00:00Z",
};

const SAMPLE_PRESETS = [
  { name: "pronounPresets/01950000-0000-7000-8000-000000000001", displayName: "he/him" },
  { name: "pronounPresets/01950000-0000-7000-8000-000000000002", displayName: "she/her" },
];

function jsonResponse(status: number, body: unknown, contentType = "application/json"): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": contentType },
  });
}

describe("extractProblemMessage", () => {
  it("extracts detail first, falling back to title, and returns null for invalid bodies", () => {
    expect(
      extractProblemMessage({
        type: "about:blank",
        title: "Bad Request",
        status: 400,
        detail: "  Display name must not be blank. ",
        instance: "/api/v1/users/me/profile",
      }),
    ).toBe("Display name must not be blank.");

    expect(
      extractProblemMessage({
        title: "  Forbidden  ",
        detail: "   ",
      }),
    ).toBe("Forbidden");

    expect(extractProblemMessage({ title: "", detail: "" })).toBeNull();
    expect(extractProblemMessage(null)).toBeNull();
    expect(extractProblemMessage(["not-an-object"])).toBeNull();
  });
});

describe("profileClient payload parsers", () => {
  it("parses complete and minimal Profile payloads and rejects malformed shapes", () => {
    expect(parseProfile(SAMPLE_PROFILE)).toEqual(SAMPLE_PROFILE);
    expect(
      parseProfile({
        name: SAMPLE_PROFILE.name,
        displayName: "Ada Lovelace",
        updateTime: "2026-12-26T20:00:00Z",
      }),
    ).toEqual({
      name: SAMPLE_PROFILE.name,
      displayName: "Ada Lovelace",
      updateTime: "2026-12-26T20:00:00Z",
    });

    const invalidCases: unknown[] = [
      null,
      [],
      { name: "", displayName: "Ada", updateTime: "2026-12-26T20:00:00Z" },
      { name: SAMPLE_PROFILE.name, displayName: "   ", updateTime: "2026-12-26T20:00:00Z" },
      { name: SAMPLE_PROFILE.name, displayName: "Ada", updateTime: "" },
      { ...SAMPLE_PROFILE, pronouns: "   " },
      { ...SAMPLE_PROFILE, background: "" },
    ];
    for (const invalid of invalidCases) {
      expect(parseProfile(invalid)).toBeNull();
    }
  });

  it("parses PronounPreset list payloads and rejects malformed entries", () => {
    expect(
      parsePronounPresets({
        pronounPresets: SAMPLE_PRESETS,
        nextPageToken: "cursor-1",
      }),
    ).toEqual({
      pronounPresets: SAMPLE_PRESETS,
      nextPageToken: "cursor-1",
    });

    const invalidCases: unknown[] = [
      null,
      { pronounPresets: "bad", nextPageToken: "" },
      { pronounPresets: SAMPLE_PRESETS, nextPageToken: 123 },
      { pronounPresets: [null], nextPageToken: "" },
      { pronounPresets: [{ name: "", displayName: "he/him" }], nextPageToken: "" },
      { pronounPresets: [{ name: SAMPLE_PRESETS[0]?.name, displayName: " " }], nextPageToken: "" },
    ];
    for (const invalid of invalidCases) {
      expect(parsePronounPresets(invalid)).toBeNull();
    }
  });

  it("parses CompleteOnboardingResponse payloads and rejects invalid profiles or timestamps", () => {
    expect(
      parseCompleteOnboardingResponse({
        profile: SAMPLE_PROFILE,
        completeTime: "2026-12-26T20:00:00Z",
      }),
    ).toEqual({
      profile: SAMPLE_PROFILE,
      completeTime: "2026-12-26T20:00:00Z",
    });

    expect(parseCompleteOnboardingResponse(null)).toBeNull();
    expect(
      parseCompleteOnboardingResponse({ profile: SAMPLE_PROFILE, completeTime: "" }),
    ).toBeNull();
    expect(
      parseCompleteOnboardingResponse({ profile: null, completeTime: "2026-12-26T20:00:00Z" }),
    ).toBeNull();
  });
});

describe("fetchPronounPresets", () => {
  it("fetches GET /api/v1/pronounPresets?pageSize=100 with same-origin credentials and AbortSignal", async () => {
    const controller = new AbortController();
    const fetchMock = vi.fn<typeof fetch>(async () =>
      jsonResponse(200, {
        pronounPresets: SAMPLE_PRESETS,
        nextPageToken: "",
      }),
    );

    const result = await fetchPronounPresets(fetchMock, controller.signal);

    expect(fetchMock).toHaveBeenCalledWith("/api/v1/pronounPresets?pageSize=100", {
      cache: "no-store",
      credentials: "same-origin",
      headers: { Accept: "application/json, application/problem+json" },
      signal: controller.signal,
    });
    expect(result).toEqual({
      ok: true,
      data: SAMPLE_PRESETS,
      httpStatus: 200,
      errorDetail: null,
    });
  });

  it("follows nextPageToken with URL encoding until empty string and concatenates pages in order", async () => {
    const page3Preset = {
      name: "pronounPresets/01950000-0000-7000-8000-000000000003",
      displayName: "they/them",
    };
    const fetchMock = vi.fn<typeof fetch>(async (input) => {
      if (input === "/api/v1/pronounPresets?pageSize=100") {
        return jsonResponse(200, {
          pronounPresets: [SAMPLE_PRESETS[0]],
          nextPageToken: "tok+1/a=b",
        });
      }
      if (input === "/api/v1/pronounPresets?pageSize=100&pageToken=tok%2B1%2Fa%3Db") {
        return jsonResponse(200, {
          pronounPresets: [SAMPLE_PRESETS[1]],
          nextPageToken: "tok-2",
        });
      }
      if (input === "/api/v1/pronounPresets?pageSize=100&pageToken=tok-2") {
        return jsonResponse(200, {
          pronounPresets: [page3Preset],
          nextPageToken: "",
        });
      }
      throw new Error(`Unexpected URL: ${String(input)}`);
    });

    const result = await fetchPronounPresets(fetchMock);

    expect(fetchMock).toHaveBeenCalledTimes(3);
    expect(result).toEqual({
      ok: true,
      data: [...SAMPLE_PRESETS, page3Preset],
      httpStatus: 200,
      errorDetail: null,
    });
  });

  it("fails closed on nextPageToken cycles, blank tokens, or exceeding max page cap", async () => {
    const cycleFetch = vi
      .fn<typeof fetch>()
      .mockResolvedValueOnce(
        jsonResponse(200, {
          pronounPresets: [SAMPLE_PRESETS[0]],
          nextPageToken: "repeat-token",
        }),
      )
      .mockResolvedValueOnce(
        jsonResponse(200, {
          pronounPresets: [SAMPLE_PRESETS[1]],
          nextPageToken: "repeat-token",
        }),
      );
    expect(await fetchPronounPresets(cycleFetch)).toEqual({
      ok: false,
      data: null,
      httpStatus: 200,
      errorDetail: "Received an unexpected response while loading pronoun options.",
    });
    expect(cycleFetch).toHaveBeenCalledTimes(2);

    const blankTokenFetch = vi.fn<typeof fetch>(async () =>
      jsonResponse(200, {
        pronounPresets: SAMPLE_PRESETS,
        nextPageToken: "   ",
      }),
    );
    expect(await fetchPronounPresets(blankTokenFetch)).toEqual({
      ok: false,
      data: null,
      httpStatus: 200,
      errorDetail: "Received an unexpected response while loading pronoun options.",
    });

    let callIndex = 0;
    const unboundedFetch = vi.fn<typeof fetch>(async () => {
      callIndex += 1;
      return jsonResponse(200, {
        pronounPresets: SAMPLE_PRESETS,
        nextPageToken: `cursor-${callIndex}`,
      });
    });
    expect(await fetchPronounPresets(unboundedFetch)).toEqual({
      ok: false,
      data: null,
      httpStatus: 200,
      errorDetail: "Received an unexpected response while loading pronoun options.",
    });
    expect(unboundedFetch).toHaveBeenCalledTimes(10);
  });

  it("handles ProblemDetail, malformed 200 payloads, invalid JSON, and network errors", async () => {
    const unauthorizedOnSecondPageFetch = vi
      .fn<typeof fetch>()
      .mockResolvedValueOnce(
        jsonResponse(200, {
          pronounPresets: [SAMPLE_PRESETS[0]],
          nextPageToken: "page-2",
        }),
      )
      .mockResolvedValueOnce(
        jsonResponse(
          401,
          {
            type: "about:blank",
            title: "Unauthorized",
            status: 401,
            detail: "Authentication is required.",
            instance: "/api/v1/pronounPresets",
          },
          "application/problem+json",
        ),
      );
    expect(await fetchPronounPresets(unauthorizedOnSecondPageFetch)).toEqual({
      ok: false,
      data: null,
      httpStatus: 401,
      errorDetail: "Authentication is required.",
    });

    const malformed200Fetch = vi.fn<typeof fetch>(async () => jsonResponse(200, { wrong: true }));
    expect(await fetchPronounPresets(malformed200Fetch)).toEqual({
      ok: false,
      data: null,
      httpStatus: 200,
      errorDetail: "Received an unexpected response while loading pronoun options.",
    });

    const invalidJsonFetch = vi.fn<typeof fetch>(
      async () => new Response("<html>502</html>", { status: 502 }),
    );
    expect(await fetchPronounPresets(invalidJsonFetch)).toEqual({
      ok: false,
      data: null,
      httpStatus: 502,
      errorDetail: "Received an unexpected response while loading pronoun options.",
    });

    const networkErrorFetch = vi.fn<typeof fetch>(async () => {
      throw new TypeError("offline");
    });
    expect(await fetchPronounPresets(networkErrorFetch)).toEqual({
      ok: false,
      data: null,
      httpStatus: null,
      errorDetail: "Unable to load pronoun suggestions right now.",
    });
  });
});

describe("completeOnboarding", () => {
  it("posts JSON to /api/v1/users/me:completeOnboarding and returns parsed profile + completeTime", async () => {
    const controller = new AbortController();
    const fetchMock = vi.fn<typeof fetch>(async () =>
      jsonResponse(200, {
        profile: SAMPLE_PROFILE,
        completeTime: "2026-12-26T20:00:00Z",
      }),
    );

    const payload = {
      profile: {
        displayName: "Rowan Vale",
        pronouns: "she/they",
        background: "Nordic and parlor larp player.\nHappy to NPC.",
      },
    };
    const result = await completeOnboarding(payload, fetchMock, controller.signal);

    expect(fetchMock).toHaveBeenCalledWith("/api/v1/users/me:completeOnboarding", {
      method: "POST",
      cache: "no-store",
      credentials: "same-origin",
      headers: {
        Accept: "application/json, application/problem+json",
        "Content-Type": "application/json",
      },
      body: JSON.stringify(payload),
      signal: controller.signal,
    });
    expect(result).toEqual({
      ok: true,
      data: {
        profile: SAMPLE_PROFILE,
        completeTime: "2026-12-26T20:00:00Z",
      },
      httpStatus: 200,
      errorDetail: null,
    });
  });

  it("extracts ProblemDetail detail/title and degrades gracefully on unexpected/network errors", async () => {
    const problemFetch = vi.fn<typeof fetch>(async () =>
      jsonResponse(
        400,
        {
          type: "about:blank",
          title: "Bad Request",
          status: 400,
          detail: "Display name must not contain control characters.",
          instance: "/api/v1/users/me:completeOnboarding",
        },
        "application/problem+json",
      ),
    );
    expect(await completeOnboarding({ profile: { displayName: "Rowan" } }, problemFetch)).toEqual({
      ok: false,
      data: null,
      httpStatus: 400,
      errorDetail: "Display name must not contain control characters.",
    });

    const fallbackFetch = vi.fn<typeof fetch>(async () => jsonResponse(500, {}));
    expect(await completeOnboarding({ profile: { displayName: "Rowan" } }, fallbackFetch)).toEqual({
      ok: false,
      data: null,
      httpStatus: 500,
      errorDetail: "Unable to complete onboarding right now. Please try again.",
    });

    const networkFetch = vi.fn<typeof fetch>(async () => {
      throw new TypeError("offline");
    });
    expect(await completeOnboarding({ profile: { displayName: "Rowan" } }, networkFetch)).toEqual({
      ok: false,
      data: null,
      httpStatus: null,
      errorDetail: "Unable to reach Skein while completing onboarding. Please try again.",
    });
  });
});

describe("fetchMyProfile and updateMyProfile", () => {
  it("fetches GET /api/v1/users/me/profile cleanly", async () => {
    const controller = new AbortController();
    const fetchMock = vi.fn<typeof fetch>(async () => jsonResponse(200, SAMPLE_PROFILE));

    const result = await fetchMyProfile(fetchMock, controller.signal);

    expect(fetchMock).toHaveBeenCalledWith("/api/v1/users/me/profile", {
      cache: "no-store",
      credentials: "same-origin",
      headers: { Accept: "application/json, application/problem+json" },
      signal: controller.signal,
    });
    expect(result).toEqual({
      ok: true,
      data: SAMPLE_PROFILE,
      httpStatus: 200,
      errorDetail: null,
    });

    const noSignalFetch = vi.fn<typeof fetch>(async () => jsonResponse(200, SAMPLE_PROFILE));
    await fetchMyProfile(noSignalFetch);
    expect(noSignalFetch).toHaveBeenCalledWith("/api/v1/users/me/profile", {
      cache: "no-store",
      credentials: "same-origin",
      headers: { Accept: "application/json, application/problem+json" },
    });
  });

  it("sends PATCH /api/v1/users/me/profile with and without updateMask", async () => {
    const controller = new AbortController();
    const updatedProfile = {
      name: SAMPLE_PROFILE.name,
      displayName: "Rowan V.",
      updateTime: "2026-12-26T20:05:00Z",
    };
    const fetchMock = vi.fn<typeof fetch>(async () => jsonResponse(200, updatedProfile));

    const result = await updateMyProfile(
      { displayName: "Rowan V." },
      "displayName,pronouns,background",
      fetchMock,
      controller.signal,
    );

    expect(fetchMock).toHaveBeenCalledWith(
      "/api/v1/users/me/profile?updateMask=displayName,pronouns,background",
      {
        method: "PATCH",
        cache: "no-store",
        credentials: "same-origin",
        headers: {
          Accept: "application/json, application/problem+json",
          "Content-Type": "application/json",
        },
        body: JSON.stringify({ displayName: "Rowan V." }),
        signal: controller.signal,
      },
    );
    expect(result).toEqual({
      ok: true,
      data: updatedProfile,
      httpStatus: 200,
      errorDetail: null,
    });

    const noMaskFetch = vi.fn<typeof fetch>(async () => jsonResponse(200, updatedProfile));
    const cookieSpy = vi
      .spyOn(document, "cookie", "get")
      .mockReturnValue("XSRF-TOKEN=csrf-patch-token%3D1");
    try {
      await updateMyProfile({ displayName: "Rowan V." }, undefined, noMaskFetch);
      expect(noMaskFetch).toHaveBeenCalledWith("/api/v1/users/me/profile", {
        method: "PATCH",
        cache: "no-store",
        credentials: "same-origin",
        headers: {
          Accept: "application/json, application/problem+json",
          "Content-Type": "application/json",
          "X-XSRF-TOKEN": "csrf-patch-token=1",
        },
        body: JSON.stringify({ displayName: "Rowan V." }),
      });

      const onboardingFetch = vi.fn<typeof fetch>(async () =>
        jsonResponse(200, {
          profile: SAMPLE_PROFILE,
          completeTime: "2026-12-26T20:00:00Z",
        }),
      );
      await completeOnboarding({ profile: { displayName: "Rowan V." } }, onboardingFetch);
      expect(onboardingFetch).toHaveBeenCalledWith("/api/v1/users/me:completeOnboarding", {
        method: "POST",
        cache: "no-store",
        credentials: "same-origin",
        headers: {
          Accept: "application/json, application/problem+json",
          "Content-Type": "application/json",
          "X-XSRF-TOKEN": "csrf-patch-token=1",
        },
        body: JSON.stringify({ profile: { displayName: "Rowan V." } }),
      });
    } finally {
      cookieSpy.mockRestore();
    }
  });

  it("handles ProblemDetail title fallback and network errors on PATCH", async () => {
    const titleOnlyFetch = vi.fn<typeof fetch>(async () =>
      jsonResponse(403, { title: "Forbidden" }, "application/problem+json"),
    );
    expect(
      await updateMyProfile(
        { displayName: "Rowan" },
        "displayName,pronouns,background",
        titleOnlyFetch,
      ),
    ).toEqual({
      ok: false,
      data: null,
      httpStatus: 403,
      errorDetail: "Forbidden",
    });

    const networkFetch = vi.fn<typeof fetch>(async () => {
      throw new TypeError("offline");
    });
    expect(await updateMyProfile({ displayName: "Rowan" }, "displayName", networkFetch)).toEqual({
      ok: false,
      data: null,
      httpStatus: null,
      errorDetail: "Unable to reach the profile service while saving changes. Please try again.",
    });
  });
});
