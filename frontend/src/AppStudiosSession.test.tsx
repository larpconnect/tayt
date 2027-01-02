import { render } from "@solidjs/web";
import { fireEvent, getAllByTestId, getByTestId, waitFor } from "@testing-library/dom";
import { flush } from "solid-js";
import { afterEach, describe, expect, it, vi } from "vitest";
import { App } from "./App.tsx";

const disposers: Array<() => void> = [];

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
  pronouns: "she/her",
  updateTime: "2026-12-28T18:00:00Z",
};

const EXISTING_STUDIO = {
  name: "studios/550e8400-e29b-41d4-a716-446655440010",
  alias: "emerald-troupe",
  displayName: "Emerald Troupe",
  description: "Parlour larps in Seattle.",
  viewerIsStudioAdmin: true,
  createTime: "2026-12-28T18:00:00Z",
  updateTime: "2026-12-28T18:00:00Z",
};

const NEW_STUDIO = {
  name: "studios/550e8400-e29b-41d4-a716-446655440011",
  alias: "cobalt-guild",
  displayName: "Cobalt Guild",
  description: "Nordic weekend games.",
  viewerIsStudioAdmin: true,
  createTime: "2026-12-28T18:30:00Z",
  updateTime: "2026-12-28T18:30:00Z",
};

function mountApp(fetchImpl: typeof fetch): HTMLDivElement {
  const container = document.createElement("div");
  document.body.appendChild(container);
  const dispose = render(() => <App fetchImpl={fetchImpl} />, container);
  disposers.push(() => {
    dispose();
    container.remove();
  });
  return container;
}

function jsonResponse(status: number, body: unknown, contentType = "application/json"): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": contentType },
  });
}

afterEach(() => {
  while (disposers.length > 0) {
    disposers.pop()?.();
  }
});

describe("App workspace studios session expiry, logout recovery, and unmount abort", () => {
  it("expires session cleanly on 401 from GET/POST /api/v1/studios or unauthenticated session refresh", async () => {
    // 1. 401 on GET /api/v1/studios?mine=true&pageSize=100
    const list401Container = mountApp(
      vi.fn<typeof fetch>(async (input) => {
        if (input === "/healthz") {
          return jsonResponse(200, { status: "UP" });
        }
        if (input === "/api/auth/session") {
          return jsonResponse(200, {
            authenticated: true,
            googleLoginEnabled: true,
            user: REGULAR_USER,
            studioRegistration: {
              mode: "SELF_SERVE",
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
          return jsonResponse(
            401,
            {
              type: "about:blank",
              title: "Unauthorized",
              status: 401,
              detail: "Session expired while listing studios.",
              instance: "/api/v1/studios",
            },
            "application/problem+json",
          );
        }
        throw new Error(`Unexpected fetch: ${String(input)}`);
      }),
    );

    await waitFor(() => {
      expect(getByTestId(list401Container, "signed-out-view")).not.toBeNull();
    });
    expect(getByTestId(list401Container, "signed-out-notice").textContent).toBe(
      "Session expired while listing studios.",
    );

    // 2. 401 on POST /api/v1/studios
    const create401Container = mountApp(
      vi.fn<typeof fetch>(async (input, init) => {
        if (input === "/healthz") {
          return jsonResponse(200, { status: "UP" });
        }
        if (input === "/api/auth/session") {
          return jsonResponse(200, {
            authenticated: true,
            googleLoginEnabled: true,
            user: REGULAR_USER,
            studioRegistration: {
              mode: "SELF_SERVE",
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
        if (input === "/api/v1/studios" && init?.method === "POST") {
          return jsonResponse(
            401,
            {
              type: "about:blank",
              title: "Unauthorized",
              status: 401,
              detail: "Session expired before creating studio.",
              instance: "/api/v1/studios",
            },
            "application/problem+json",
          );
        }
        throw new Error(`Unexpected fetch: ${String(input)}`);
      }),
    );

    await waitFor(() => {
      expect(getByTestId(create401Container, "create-studio-toggle")).not.toBeNull();
    });
    fireEvent.click(getByTestId(create401Container, "create-studio-toggle"));
    flush();
    fireEvent.input(getByTestId(create401Container, "studio-display-name-input"), {
      target: { value: "Cobalt Guild" },
    });
    flush();
    fireEvent.submit(getByTestId(create401Container, "create-studio-form"));

    await waitFor(() => {
      expect(getByTestId(create401Container, "signed-out-view")).not.toBeNull();
    });
    expect(getByTestId(create401Container, "signed-out-notice").textContent).toBe(
      "Session expired before creating studio.",
    );

    // 3. Session refresh returning authenticated: false after 201 expires cleanly
    let sessionCalls = 0;
    const refreshExpiredContainer = mountApp(
      vi.fn<typeof fetch>(async (input, init) => {
        if (input === "/healthz") {
          return jsonResponse(200, { status: "UP" });
        }
        if (input === "/api/auth/session") {
          sessionCalls += 1;
          if (sessionCalls === 1) {
            return jsonResponse(200, {
              authenticated: true,
              googleLoginEnabled: true,
              user: REGULAR_USER,
              studioRegistration: {
                mode: "SELF_SERVE",
                maxOwnedStudiosPerUser: 3,
                ownedStudioCount: 0,
                canCreateStudio: true,
                maxOpenRequestsPerUser: 1,
                openRequestCount: 0,
                canRequestStudio: false,
              },
            });
          }
          return jsonResponse(200, {
            authenticated: false,
            googleLoginEnabled: true,
          });
        }
        if (input === "/api/v1/users/me/profile") {
          return jsonResponse(200, SAMPLE_PROFILE);
        }
        if (input === "/api/v1/studios?mine=true&pageSize=100") {
          return jsonResponse(200, { studios: [], nextPageToken: "" });
        }
        if (input === "/api/v1/studios" && init?.method === "POST") {
          return jsonResponse(201, NEW_STUDIO);
        }
        throw new Error(`Unexpected fetch: ${String(input)}`);
      }),
    );

    await waitFor(() => {
      expect(getByTestId(refreshExpiredContainer, "create-studio-toggle")).not.toBeNull();
    });
    fireEvent.click(getByTestId(refreshExpiredContainer, "create-studio-toggle"));
    flush();
    fireEvent.input(getByTestId(refreshExpiredContainer, "studio-display-name-input"), {
      target: { value: "Cobalt Guild" },
    });
    flush();
    fireEvent.submit(getByTestId(refreshExpiredContainer, "create-studio-form"));

    await waitFor(() => {
      expect(getByTestId(refreshExpiredContainer, "signed-out-view")).not.toBeNull();
    });
    expect(getByTestId(refreshExpiredContainer, "signed-out-notice").textContent).toBe(
      "Your session has expired.",
    );
  });

  it("reloads studios cleanly after failed logout while GET /api/v1/studios is in flight", async () => {
    let studiosCalls = 0;
    let firstStudiosSignal: AbortSignal | null | undefined;
    const logoutRecoveryContainer = mountApp(
      vi.fn<typeof fetch>((input, init) => {
        if (input === "/healthz") {
          return Promise.resolve(jsonResponse(200, { status: "UP" }));
        }
        if (input === "/api/auth/session") {
          return Promise.resolve(
            jsonResponse(200, {
              authenticated: true,
              googleLoginEnabled: true,
              user: REGULAR_USER,
              studioRegistration: {
                mode: "SELF_SERVE",
                maxOwnedStudiosPerUser: 3,
                ownedStudioCount: 1,
                canCreateStudio: true,
                maxOpenRequestsPerUser: 1,
                openRequestCount: 0,
                canRequestStudio: false,
              },
            }),
          );
        }
        if (input === "/api/v1/users/me/profile") {
          return Promise.resolve(jsonResponse(200, SAMPLE_PROFILE));
        }
        if (input === "/api/v1/studios?mine=true&pageSize=100") {
          studiosCalls += 1;
          if (studiosCalls === 1) {
            firstStudiosSignal = init?.signal;
            return new Promise<Response>((_resolve, reject) => {
              init?.signal?.addEventListener("abort", () => {
                reject(new DOMException("Aborted", "AbortError"));
              });
            });
          }
          return Promise.resolve(
            jsonResponse(200, { studios: [EXISTING_STUDIO], nextPageToken: "" }),
          );
        }
        if (input === "/api/auth/logout" && init?.method === "POST") {
          return Promise.resolve(
            jsonResponse(500, {
              type: "about:blank",
              title: "Internal Server Error",
              status: 500,
              detail: "Logout unavailable.",
              instance: "/api/auth/logout",
            }),
          );
        }
        throw new Error(`Unexpected fetch: ${String(input)}`);
      }),
    );

    await waitFor(() => {
      expect(getByTestId(logoutRecoveryContainer, "studios-loading")).not.toBeNull();
    });
    fireEvent.click(getByTestId(logoutRecoveryContainer, "logout-button"));
    expect(firstStudiosSignal?.aborted).toBe(true);

    await waitFor(() => {
      expect(getByTestId(logoutRecoveryContainer, "logout-error").textContent).toBe(
        "Logout unavailable.",
      );
      expect(getAllByTestId(logoutRecoveryContainer, "studio-list-item")).toHaveLength(1);
    });
    expect(studiosCalls).toBe(2);
  });

  it("aborts in-flight studio creation cleanly on unmount", async () => {
    let createSignal: AbortSignal | null | undefined;
    let resolveCreate: ((response: Response) => void) | undefined;

    const container = mountApp(
      vi.fn<typeof fetch>((input, init) => {
        if (input === "/healthz") {
          return Promise.resolve(jsonResponse(200, { status: "UP" }));
        }
        if (input === "/api/auth/session") {
          return Promise.resolve(
            jsonResponse(200, {
              authenticated: true,
              googleLoginEnabled: true,
              user: REGULAR_USER,
              studioRegistration: {
                mode: "SELF_SERVE",
                maxOwnedStudiosPerUser: 3,
                ownedStudioCount: 0,
                canCreateStudio: true,
                maxOpenRequestsPerUser: 1,
                openRequestCount: 0,
                canRequestStudio: false,
              },
            }),
          );
        }
        if (input === "/api/v1/users/me/profile") {
          return Promise.resolve(jsonResponse(200, SAMPLE_PROFILE));
        }
        if (input === "/api/v1/studios?mine=true&pageSize=100") {
          return Promise.resolve(jsonResponse(200, { studios: [], nextPageToken: "" }));
        }
        if (input === "/api/v1/studios" && init?.method === "POST") {
          createSignal = init?.signal;
          return new Promise<Response>((resolve) => {
            resolveCreate = resolve;
          });
        }
        throw new Error(`Unexpected fetch: ${String(input)}`);
      }),
    );

    await waitFor(() => {
      expect(getByTestId(container, "create-studio-toggle")).not.toBeNull();
    });
    fireEvent.click(getByTestId(container, "create-studio-toggle"));
    flush();
    fireEvent.input(getByTestId(container, "studio-display-name-input"), {
      target: { value: "Cobalt Guild" },
    });
    flush();
    fireEvent.submit(getByTestId(container, "create-studio-form"));

    await waitFor(() => {
      expect(createSignal).toBeDefined();
    });
    disposers.pop()?.();
    expect(createSignal?.aborted).toBe(true);
    resolveCreate?.(jsonResponse(201, NEW_STUDIO));
    await Promise.resolve();
    expect(container.textContent).toBe("");
  });
});
