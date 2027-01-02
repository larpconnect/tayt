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

const disposers: Array<() => void> = [];

const REGULAR_USER = {
  id: "550e8400-e29b-41d4-a716-446655440000",
  displayName: "Ada Lovelace",
  primaryEmail: "ada@example.com",
  onboardingCompleted: true,
  instanceAdmin: false,
};

const INSTANCE_ADMIN_USER = {
  ...REGULAR_USER,
  instanceAdmin: true,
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

describe("App workspace studios creation and refresh", () => {
  it("loads studios with pageSize=100, creates a studio in SELF_SERVE mode, and refreshes studios + session quota immediately", async () => {
    let created = false;
    const cookieSpy = vi
      .spyOn(document, "cookie", "get")
      .mockReturnValue("XSRF-TOKEN=csrf-app-studio");

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      if (input === "/healthz") {
        return jsonResponse(200, { status: "UP" });
      }
      if (input === "/api/auth/session") {
        return jsonResponse(200, {
          authenticated: true,
          googleLoginEnabled: true,
          user: REGULAR_USER,
          studioRegistration: created
            ? {
                mode: "SELF_SERVE",
                maxOwnedStudiosPerUser: 2,
                ownedStudioCount: 2,
                canCreateStudio: false,
                maxOpenRequestsPerUser: 1,
                openRequestCount: 0,
                canRequestStudio: false,
              }
            : {
                mode: "SELF_SERVE",
                maxOwnedStudiosPerUser: 2,
                ownedStudioCount: 1,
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
        return jsonResponse(200, {
          studios: created ? [EXISTING_STUDIO, NEW_STUDIO] : [EXISTING_STUDIO],
          nextPageToken: "",
        });
      }
      if (input === "/api/v1/studios" && init?.method === "POST") {
        created = true;
        return jsonResponse(201, NEW_STUDIO);
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    try {
      const container = mountApp(fetchMock);

      await waitFor(() => {
        expect(getAllByTestId(container, "studio-list-item")).toHaveLength(1);
      });
      expect(getByTestId(container, "studio-registration-status").textContent).toContain(
        "1 of 2 studios used",
      );

      fireEvent.click(getByTestId(container, "create-studio-toggle"));
      flush();
      fireEvent.input(getByTestId(container, "studio-display-name-input"), {
        target: { value: "Cobalt Guild" },
      });
      fireEvent.input(getByTestId(container, "studio-description-input"), {
        target: { value: "Nordic weekend games." },
      });
      flush();
      fireEvent.submit(getByTestId(container, "create-studio-form"));

      await waitFor(() => {
        expect(queryByTestId(container, "create-studio-form")).toBeNull();
        expect(getAllByTestId(container, "studio-list-item")).toHaveLength(2);
      });

      expect(getByTestId(container, "studio-registration-status").textContent).toContain(
        "2 of 2 studios",
      );
      expect(queryByTestId(container, "create-studio-toggle")).toBeNull();
      expect(queryByTestId(container, "studio-refresh-warning")).toBeNull();
      expect(fetchMock).toHaveBeenCalledWith(
        "/api/v1/studios",
        expect.objectContaining({
          method: "POST",
          headers: expect.objectContaining({
            "X-XSRF-TOKEN": "csrf-app-studio",
          }),
        }),
      );
    } finally {
      cookieSpy.mockRestore();
    }
  });

  it("retries failed studios load and supports Instance Admin badge + ownerEmail delegation and ProblemDetail errors", async () => {
    let studiosLoadAttempts = 0;
    let createAttempts = 0;
    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      if (input === "/healthz") {
        return jsonResponse(200, { status: "UP" });
      }
      if (input === "/api/auth/session") {
        return jsonResponse(200, {
          authenticated: true,
          googleLoginEnabled: true,
          user: INSTANCE_ADMIN_USER,
          studioRegistration: {
            mode: "ADMIN_ONLY",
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
        studiosLoadAttempts += 1;
        if (studiosLoadAttempts === 1) {
          return jsonResponse(
            503,
            {
              type: "about:blank",
              title: "Service Unavailable",
              status: 503,
              detail: "Studios pool temporarily saturated.",
              instance: "/api/v1/studios",
            },
            "application/problem+json",
          );
        }
        return jsonResponse(200, { studios: [], nextPageToken: "" });
      }
      if (input === "/api/v1/studioInvites?pageSize=20") {
        return jsonResponse(200, { studioInvites: [], nextPageToken: "" });
      }
      if (input === "/api/v1/studioRequests?state=PENDING&pageSize=20") {
        return jsonResponse(200, { studioRequests: [] });
      }
      if (input === "/api/v1/studios" && init?.method === "POST") {
        createAttempts += 1;
        if (createAttempts === 1) {
          return jsonResponse(
            404,
            {
              type: "about:blank",
              title: "Not Found",
              status: 404,
              detail: "No verified user found for missing@example.org.",
              instance: "/api/v1/studios",
            },
            "application/problem+json",
          );
        }
        return jsonResponse(201, {
          name: "studios/550e8400-e29b-41d4-a716-446655440015",
          alias: "raven-collective",
          displayName: "Raven Collective",
          viewerIsStudioAdmin: false,
          createTime: "2026-12-28T19:00:00Z",
          updateTime: "2026-12-28T19:00:00Z",
        });
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const container = mountApp(fetchMock);

    await waitFor(() => {
      expect(getByTestId(container, "instance-admin-badge").textContent).toBe("Instance Admin");
      expect(getByTestId(container, "studios-error").textContent).toBe(
        "Studios pool temporarily saturated.",
      );
    });

    fireEvent.click(getByTestId(container, "retry-studios-button"));
    await waitFor(() => {
      expect(queryByTestId(container, "studios-error")).toBeNull();
      expect(getByTestId(container, "studios-empty")).not.toBeNull();
    });

    fireEvent.click(getByTestId(container, "create-studio-toggle"));
    flush();
    fireEvent.input(getByTestId(container, "studio-display-name-input"), {
      target: { value: "Raven Collective" },
    });
    fireEvent.input(getByTestId(container, "studio-owner-email-input"), {
      target: { value: "missing@example.org" },
    });
    flush();
    fireEvent.submit(getByTestId(container, "create-studio-form"));

    await waitFor(() => {
      expect(getByTestId(container, "create-studio-error").textContent).toBe(
        "No verified user found for missing@example.org.",
      );
    });

    fireEvent.input(getByTestId(container, "studio-owner-email-input"), {
      target: { value: "director@example.org" },
    });
    flush();
    fireEvent.submit(getByTestId(container, "create-studio-form"));

    await waitFor(() => {
      expect(queryByTestId(container, "create-studio-form")).toBeNull();
      expect(getByTestId(container, "create-studio-success").textContent).toBe(
        'Created studio "Raven Collective" (raven-collective) for director@example.org.',
      );
    });
  });

  it("surfaces a soft non-blocking notice when session metadata refresh fails after studio creation without masking success", async () => {
    let sessionCalls = 0;
    let created = false;
    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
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
        return jsonResponse(503, { detail: "Session service temporarily unavailable." });
      }
      if (input === "/api/v1/users/me/profile") {
        return jsonResponse(200, SAMPLE_PROFILE);
      }
      if (input === "/api/v1/studios?mine=true&pageSize=100") {
        return jsonResponse(200, {
          studios: created ? [NEW_STUDIO] : [],
          nextPageToken: "",
        });
      }
      if (input === "/api/v1/studios" && init?.method === "POST") {
        created = true;
        return jsonResponse(201, NEW_STUDIO);
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const container = mountApp(fetchMock);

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
      expect(queryByTestId(container, "create-studio-form")).toBeNull();
      expect(getAllByTestId(container, "studio-list-item")).toHaveLength(1);
    });

    expect(getByTestId(container, "signed-in-view")).not.toBeNull();
    expect(getByTestId(container, "create-studio-success").textContent).toBe(
      'Created studio "Cobalt Guild" (cobalt-guild).',
    );
    const warning = getByTestId(container, "studio-refresh-warning");
    expect(warning.getAttribute("role")).toBe("status");
    expect(warning.textContent).toContain("session metadata could not be refreshed");
  });
});
