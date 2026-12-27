import { describe, expect, it, vi } from "vitest";
import { fetchAuthSession, logoutSession, parseAuthSessionPayload } from "./authClient.ts";

const VALID_USER = {
  id: "550e8400-e29b-41d4-a716-446655440000",
  displayName: "Ada Lovelace",
  primaryEmail: "ada@example.com",
  onboardingCompleted: true,
};

describe("parseAuthSessionPayload", () => {
  it("maps HTTP 200 unauthenticated payloads with Google login enabled or disabled", () => {
    expect(
      parseAuthSessionPayload(200, true, {
        authenticated: false,
        googleLoginEnabled: true,
      }),
    ).toEqual({
      authenticated: false,
      googleLoginEnabled: true,
      httpStatus: 200,
      errorDetail: null,
    });

    expect(
      parseAuthSessionPayload(200, true, {
        authenticated: false,
        googleLoginEnabled: false,
      }),
    ).toEqual({
      authenticated: false,
      googleLoginEnabled: false,
      httpStatus: 200,
      errorDetail: null,
    });
  });

  it("maps HTTP 200 authenticated payloads with valid user details for both onboarding states", () => {
    expect(
      parseAuthSessionPayload(200, true, {
        authenticated: true,
        googleLoginEnabled: true,
        user: VALID_USER,
      }),
    ).toEqual({
      authenticated: true,
      googleLoginEnabled: true,
      user: VALID_USER,
      httpStatus: 200,
      errorDetail: null,
    });

    const pendingOnboardingUser = { ...VALID_USER, onboardingCompleted: false };
    expect(
      parseAuthSessionPayload(200, true, {
        authenticated: true,
        googleLoginEnabled: true,
        user: pendingOnboardingUser,
      }),
    ).toEqual({
      authenticated: true,
      googleLoginEnabled: true,
      user: pendingOnboardingUser,
      httpStatus: 200,
      errorDetail: null,
    });
  });

  it("degrades safely on non-200 status or malformed session payloads", () => {
    const cases: Array<[number, boolean, unknown]> = [
      [500, false, { authenticated: false, googleLoginEnabled: true }],
      [200, true, null],
      [200, true, { authenticated: "yes", googleLoginEnabled: true }],
      [200, true, { authenticated: true, googleLoginEnabled: true }],
      [200, true, { authenticated: true, googleLoginEnabled: true, user: null }],
      [200, true, { authenticated: true, googleLoginEnabled: true, user: { id: "1" } }],
      [
        200,
        true,
        {
          authenticated: true,
          googleLoginEnabled: true,
          user: {
            id: " ",
            displayName: "Ada",
            primaryEmail: "ada@example.com",
            onboardingCompleted: true,
          },
        },
      ],
      [
        200,
        true,
        {
          authenticated: true,
          googleLoginEnabled: true,
          user: {
            id: VALID_USER.id,
            displayName: "",
            primaryEmail: "ada@example.com",
            onboardingCompleted: true,
          },
        },
      ],
      [
        200,
        true,
        {
          authenticated: true,
          googleLoginEnabled: true,
          user: {
            id: VALID_USER.id,
            displayName: "Ada",
            primaryEmail: 123,
            onboardingCompleted: true,
          },
        },
      ],
      [
        200,
        true,
        {
          authenticated: true,
          googleLoginEnabled: true,
          user: {
            id: VALID_USER.id,
            displayName: "Ada",
            primaryEmail: "ada@example.com",
          },
        },
      ],
      [
        200,
        true,
        {
          authenticated: true,
          googleLoginEnabled: true,
          user: {
            id: VALID_USER.id,
            displayName: "Ada",
            primaryEmail: "ada@example.com",
            onboardingCompleted: "true",
          },
        },
      ],
    ];

    for (const [status, ok, body] of cases) {
      expect(parseAuthSessionPayload(status, ok, body)).toEqual({
        authenticated: false,
        googleLoginEnabled: false,
        httpStatus: status,
        errorDetail: "Received an unexpected response from the authentication service.",
      });
    }
  });
});

describe("fetchAuthSession", () => {
  it("fetches GET /api/auth/session with same-origin credentials and returns authenticated state", async () => {
    const fetchMock = vi.fn<typeof fetch>(
      async () =>
        new Response(
          JSON.stringify({
            authenticated: true,
            googleLoginEnabled: true,
            user: VALID_USER,
          }),
          {
            status: 200,
            headers: { "Content-Type": "application/json" },
          },
        ),
    );

    const snapshot = await fetchAuthSession(fetchMock);

    expect(fetchMock).toHaveBeenCalledWith("/api/auth/session", {
      cache: "no-store",
      credentials: "same-origin",
      headers: { Accept: "application/json" },
    });
    expect(snapshot).toEqual({
      authenticated: true,
      googleLoginEnabled: true,
      user: VALID_USER,
      httpStatus: 200,
      errorDetail: null,
    });
  });

  it("forwards an AbortSignal when provided", async () => {
    const controller = new AbortController();
    const fetchMock = vi.fn<typeof fetch>(
      async () =>
        new Response(
          JSON.stringify({
            authenticated: false,
            googleLoginEnabled: false,
          }),
          {
            status: 200,
            headers: { "Content-Type": "application/json" },
          },
        ),
    );

    const snapshot = await fetchAuthSession(fetchMock, controller.signal);

    expect(fetchMock).toHaveBeenCalledWith("/api/auth/session", {
      cache: "no-store",
      credentials: "same-origin",
      headers: { Accept: "application/json" },
      signal: controller.signal,
    });
    expect(snapshot.authenticated).toBe(false);
    expect(snapshot.googleLoginEnabled).toBe(false);
  });

  it("degrades gracefully on invalid JSON bodies", async () => {
    const fetchMock = vi.fn<typeof fetch>(
      async () =>
        new Response("<html>error</html>", {
          status: 502,
          headers: { "Content-Type": "text/html" },
        }),
    );

    const snapshot = await fetchAuthSession(fetchMock);

    expect(snapshot).toEqual({
      authenticated: false,
      googleLoginEnabled: false,
      httpStatus: 502,
      errorDetail: "Received an unexpected response from the authentication service.",
    });
  });

  it("degrades gracefully on network rejections without throwing", async () => {
    const fetchMock = vi.fn<typeof fetch>(async () => {
      throw new TypeError("network unreachable");
    });

    const snapshot = await fetchAuthSession(fetchMock);

    expect(snapshot).toEqual({
      authenticated: false,
      googleLoginEnabled: false,
      httpStatus: null,
      errorDetail: "Unable to reach the authentication service.",
    });
  });
});

describe("logoutSession", () => {
  it("posts to /api/auth/logout with same-origin credentials and echoes XSRF-TOKEN in X-XSRF-TOKEN", async () => {
    const controller = new AbortController();
    const fetchMock = vi.fn<typeof fetch>(async () => new Response(null, { status: 204 }));
    const cookieSpy = vi
      .spyOn(document, "cookie", "get")
      .mockReturnValue("XSRF-TOKEN=csrf-logout-token%2B1");

    try {
      const result = await logoutSession(fetchMock, controller.signal);

      expect(fetchMock).toHaveBeenCalledWith("/api/auth/logout", {
        method: "POST",
        cache: "no-store",
        credentials: "same-origin",
        headers: {
          Accept: "application/json, application/problem+json",
          "X-XSRF-TOKEN": "csrf-logout-token+1",
        },
        signal: controller.signal,
      });
      expect(result).toEqual({
        ok: true,
        httpStatus: 204,
        errorDetail: null,
      });
    } finally {
      cookieSpy.mockRestore();
    }
  });

  it("returns ProblemDetail error text on HTTP 403 rejection", async () => {
    const fetchMock = vi.fn<typeof fetch>(
      async () =>
        new Response(
          JSON.stringify({
            type: "about:blank",
            title: "Forbidden",
            status: 403,
            detail: "Cross-site logout requests are not permitted.",
            instance: "/api/auth/logout",
          }),
          {
            status: 403,
            headers: { "Content-Type": "application/problem+json" },
          },
        ),
    );

    const result = await logoutSession(fetchMock);

    expect(result).toEqual({
      ok: false,
      httpStatus: 403,
      errorDetail: "Cross-site logout requests are not permitted.",
    });
  });

  it("falls back to default error text when non-204 response lacks a valid ProblemDetail body", async () => {
    const htmlFetch = vi.fn<typeof fetch>(
      async () =>
        new Response("<html>500</html>", {
          status: 500,
          headers: { "Content-Type": "text/html" },
        }),
    );
    const blankDetailFetch = vi.fn<typeof fetch>(
      async () =>
        new Response(JSON.stringify({ detail: "   " }), {
          status: 500,
          headers: { "Content-Type": "application/problem+json" },
        }),
    );
    const nonObjectFetch = vi.fn<typeof fetch>(
      async () =>
        new Response(JSON.stringify("plain"), {
          status: 403,
          headers: { "Content-Type": "application/json" },
        }),
    );

    expect(await logoutSession(htmlFetch)).toEqual({
      ok: false,
      httpStatus: 500,
      errorDetail: "Unable to sign out right now. Please try again.",
    });
    expect(await logoutSession(blankDetailFetch)).toEqual({
      ok: false,
      httpStatus: 500,
      errorDetail: "Unable to sign out right now. Please try again.",
    });
    expect(await logoutSession(nonObjectFetch)).toEqual({
      ok: false,
      httpStatus: 403,
      errorDetail: "Unable to sign out right now. Please try again.",
    });
  });

  it("degrades cleanly when logout fetch rejects", async () => {
    const fetchMock = vi.fn<typeof fetch>(async () => {
      throw new TypeError("offline");
    });

    const result = await logoutSession(fetchMock);

    expect(result).toEqual({
      ok: false,
      httpStatus: null,
      errorDetail: "Unable to reach the sign-out endpoint. Please try again.",
    });
  });
});
