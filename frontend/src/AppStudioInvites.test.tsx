import { render } from "@solidjs/web";
import { fireEvent, getByTestId, queryByTestId, waitFor } from "@testing-library/dom";
import { flush } from "solid-js";
import { afterEach, describe, expect, it, vi } from "vitest";
import { App } from "./App.tsx";
import { PENDING_STUDIO_INVITE_STORAGE_KEY } from "./api/studioInviteStorage.ts";

const disposers: Array<() => void> = [];
const VALID_TOKEN = "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789-_AbCdE";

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
  updateTime: "2026-12-29T10:00:00Z",
};

const SAMPLE_STUDIO = {
  name: "studios/550e8400-e29b-41d4-a716-446655440010",
  alias: "cobalt-guild",
  displayName: "Cobalt Guild",
  viewerIsStudioAdmin: true,
  createTime: "2026-12-29T11:00:00Z",
  updateTime: "2026-12-29T11:00:00Z",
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

afterEach(() => {
  while (disposers.length > 0) {
    disposers.pop()?.();
  }
  window.sessionStorage.clear();
  window.history.replaceState(null, "", "/");
  vi.restoreAllMocks();
});

describe("App studio magic-link invitee journeys", () => {
  it("captures and scrubs #invite=<token> before /healthz fetch, shows pending-auth banner, and dismiss clears storage", async () => {
    window.history.replaceState(null, "", `/?ref=1#invite=${VALID_TOKEN}`);
    let hashAtFirstFetch: string | null = null;
    let searchAtFirstFetch: string | null = null;
    let storedAtFirstFetch: string | null = null;

    const fetchMock = vi.fn<typeof fetch>(async (input) => {
      if (hashAtFirstFetch === null) {
        hashAtFirstFetch = window.location.hash;
        searchAtFirstFetch = window.location.search;
        storedAtFirstFetch = window.sessionStorage.getItem(PENDING_STUDIO_INVITE_STORAGE_KEY);
      }
      if (input === "/healthz") {
        return jsonResponse(200, { status: "UP" });
      }
      if (input === "/api/auth/session") {
        return jsonResponse(200, { authenticated: false, googleLoginEnabled: true });
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const { container } = mountApp(fetchMock);

    await waitFor(() => {
      expect(
        getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status"),
      ).toBe("pending-auth");
    });
    expect(hashAtFirstFetch).toBe("");
    expect(searchAtFirstFetch).toBe("?ref=1");
    expect(storedAtFirstFetch).toBe(VALID_TOKEN);

    fireEvent.click(getByTestId(container, "studio-invite-dismiss-button"));
    flush();
    expect(queryByTestId(container, "studio-invite-banner")).toBeNull();
    expect(window.sessionStorage.getItem(PENDING_STUDIO_INVITE_STORAGE_KEY)).toBeNull();
  });

  it("scrubs malformed #invite= fragment without storing it and shows INVALID_TOKEN banner", async () => {
    window.history.replaceState(null, "", "/#invite=bad!token");
    const fetchMock = vi.fn<typeof fetch>(async (input) => {
      if (input === "/healthz") {
        return jsonResponse(500, { status: "DOWN" });
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const { container } = mountApp(fetchMock);

    await waitFor(() => {
      expect(
        getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status"),
      ).toBe("INVALID_TOKEN");
    });
    expect(window.location.hash).toBe("");
    expect(window.sessionStorage.getItem(PENDING_STUDIO_INVITE_STORAGE_KEY)).toBeNull();
  });

  it("carries invite through onboarding -> workspace :inspect -> USABLE -> 409 alias retry -> 201 redemption", async () => {
    window.sessionStorage.setItem(PENDING_STUDIO_INVITE_STORAGE_KEY, VALID_TOKEN);
    let onboarded = false;
    let createAttempts = 0;

    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      if (input === "/healthz") {
        return jsonResponse(200, { status: "UP" });
      }
      if (input === "/api/auth/session") {
        return jsonResponse(200, {
          authenticated: true,
          googleLoginEnabled: true,
          user: { ...REGULAR_USER, onboardingCompleted: onboarded },
          studioRegistration: {
            mode: "INVITE_ONLY",
            maxOwnedStudiosPerUser: 3,
            ownedStudioCount: createAttempts >= 2 ? 1 : 0,
            canCreateStudio: false,
            maxOpenRequestsPerUser: 1,
            openRequestCount: 0,
            canRequestStudio: false,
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
          completeTime: "2026-12-29T10:05:00Z",
        });
      }
      if (input === "/api/v1/studios?mine=true&pageSize=100") {
        return jsonResponse(200, {
          studios: createAttempts >= 2 ? [SAMPLE_STUDIO] : [],
          nextPageToken: "",
        });
      }
      if (input === "/api/v1/studioInvites:inspect" && init?.method === "POST") {
        return jsonResponse(200, {
          status: "USABLE",
          expireTime: "2027-01-05T10:00:00Z",
        });
      }
      if (input === "/api/v1/studios" && init?.method === "POST") {
        createAttempts += 1;
        if (createAttempts === 1) {
          return jsonResponse(
            409,
            {
              type: "about:blank",
              title: "Conflict",
              status: 409,
              detail: "Studio alias is already in use.",
              instance: "/api/v1/studios",
            },
            "application/problem+json",
          );
        }
        return jsonResponse(201, SAMPLE_STUDIO);
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const { container } = mountApp(fetchMock);

    await waitFor(() => {
      expect(
        getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status"),
      ).toBe("pending-onboarding");
    });
    expect(fetchMock).not.toHaveBeenCalledWith("/api/v1/studioInvites:inspect", expect.anything());

    fireEvent.submit(getByTestId(container, "onboarding-form"));
    await waitFor(() => {
      expect(
        getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status"),
      ).toBe("USABLE");
    });
    expect(getByTestId(container, "studio-invite-banner-expire-time").textContent).toContain(
      "2027-01-05T10:00:00Z",
    );

    fireEvent.click(getByTestId(container, "create-studio-toggle"));
    flush();
    expect(queryByTestId(container, "studio-owner-email-input")).toBeNull();
    fireEvent.input(getByTestId(container, "studio-display-name-input"), {
      target: { value: "Cobalt Guild" },
    });
    flush();
    fireEvent.submit(getByTestId(container, "create-studio-form"));

    await waitFor(() => {
      expect(getByTestId(container, "create-studio-error").textContent).toBe(
        "Studio alias is already in use.",
      );
    });
    expect(getByTestId(container, "create-studio-form")).not.toBeNull();
    expect(window.sessionStorage.getItem(PENDING_STUDIO_INVITE_STORAGE_KEY)).toBe(VALID_TOKEN);

    fireEvent.input(getByTestId(container, "studio-alias-input"), {
      target: { value: "cobalt-guild-2" },
    });
    flush();
    fireEvent.submit(getByTestId(container, "create-studio-form"));

    await waitFor(() => {
      expect(queryByTestId(container, "create-studio-form")).toBeNull();
      expect(queryByTestId(container, "studio-invite-banner")).toBeNull();
      expect(getByTestId(container, "create-studio-success")).not.toBeNull();
    });
    expect(window.sessionStorage.getItem(PENDING_STUDIO_INVITE_STORAGE_KEY)).toBeNull();
  });

  it("preserves token on EMAIL_MISMATCH switch-account logout and clears token on ordinary logout", async () => {
    window.sessionStorage.setItem(PENDING_STUDIO_INVITE_STORAGE_KEY, VALID_TOKEN);

    const makeFetchMock = () =>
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
              mode: "INVITE_ONLY",
              maxOwnedStudiosPerUser: 3,
              ownedStudioCount: 0,
              canCreateStudio: false,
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
        if (input === "/api/v1/studioInvites:inspect" && init?.method === "POST") {
          return jsonResponse(200, { status: "EMAIL_MISMATCH" });
        }
        if (input === "/api/auth/logout" && init?.method === "POST") {
          return new Response(null, { status: 204 });
        }
        throw new Error(`Unexpected fetch: ${String(input)}`);
      });

    const first = mountApp(makeFetchMock());
    await waitFor(() => {
      expect(
        getByTestId(first.container, "studio-invite-banner").getAttribute("data-invite-status"),
      ).toBe("EMAIL_MISMATCH");
    });
    expect(queryByTestId(first.container, "create-studio-toggle")).toBeNull();
    fireEvent.click(getByTestId(first.container, "studio-invite-switch-account-button"));
    await waitFor(() => {
      expect(getByTestId(first.container, "signed-out-view")).not.toBeNull();
      expect(
        getByTestId(first.container, "studio-invite-banner").getAttribute("data-invite-status"),
      ).toBe("pending-auth");
    });
    expect(window.sessionStorage.getItem(PENDING_STUDIO_INVITE_STORAGE_KEY)).toBe(VALID_TOKEN);
    first.unmount();

    const second = mountApp(makeFetchMock());
    await waitFor(() => {
      expect(
        getByTestId(second.container, "studio-invite-banner").getAttribute("data-invite-status"),
      ).toBe("EMAIL_MISMATCH");
    });
    fireEvent.click(getByTestId(second.container, "logout-button"));
    await waitFor(() => {
      expect(getByTestId(second.container, "signed-out-view")).not.toBeNull();
      expect(queryByTestId(second.container, "studio-invite-banner")).toBeNull();
    });
    expect(window.sessionStorage.getItem(PENDING_STUDIO_INVITE_STORAGE_KEY)).toBeNull();
  });

  it("handles :inspect ERROR + retry and 401 session expiry", async () => {
    window.sessionStorage.setItem(PENDING_STUDIO_INVITE_STORAGE_KEY, VALID_TOKEN);
    let inspectCalls = 0;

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
            mode: "INVITE_ONLY",
            maxOwnedStudiosPerUser: 3,
            ownedStudioCount: 0,
            canCreateStudio: false,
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
      if (input === "/api/v1/studioInvites:inspect" && init?.method === "POST") {
        inspectCalls += 1;
        if (inspectCalls === 1) {
          return jsonResponse(
            503,
            {
              type: "about:blank",
              title: "Service Unavailable",
              status: 503,
              detail: "Invite check busy.",
              instance: "/api/v1/studioInvites:inspect",
            },
            "application/problem+json",
          );
        }
        return jsonResponse(
          401,
          {
            type: "about:blank",
            title: "Unauthorized",
            status: 401,
            detail: "Session expired.",
            instance: "/api/v1/studioInvites:inspect",
          },
          "application/problem+json",
        );
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const { container } = mountApp(fetchMock);

    await waitFor(() => {
      expect(
        getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status"),
      ).toBe("ERROR");
    });
    expect(getByTestId(container, "studio-invite-banner-message").textContent).toBe(
      "Invite check busy.",
    );

    fireEvent.click(getByTestId(container, "studio-invite-retry-inspect-button"));
    await waitFor(() => {
      expect(getByTestId(container, "signed-out-view")).not.toBeNull();
      expect(getByTestId(container, "signed-out-notice").textContent).toBe("Session expired.");
      expect(
        getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status"),
      ).toBe("pending-auth");
    });
  });

  it("clears terminal dead tokens from sessionStorage immediately while keeping banner visible until Dismiss", async () => {
    const terminalStatuses = ["EXPIRED", "ALREADY_REDEEMED", "REVOKED", "INVALID_TOKEN"] as const;
    for (const status of terminalStatuses) {
      window.sessionStorage.setItem(PENDING_STUDIO_INVITE_STORAGE_KEY, VALID_TOKEN);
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
              mode: "INVITE_ONLY",
              maxOwnedStudiosPerUser: 3,
              ownedStudioCount: 0,
              canCreateStudio: false,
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
        if (input === "/api/v1/studioInvites:inspect" && init?.method === "POST") {
          return jsonResponse(200, { status });
        }
        throw new Error(`Unexpected fetch: ${String(input)}`);
      });

      const { container, unmount } = mountApp(fetchMock);
      await waitFor(() => {
        expect(
          getByTestId(container, "studio-invite-banner").getAttribute("data-invite-status"),
        ).toBe(status);
      });
      expect(window.sessionStorage.getItem(PENDING_STUDIO_INVITE_STORAGE_KEY)).toBeNull();
      expect(queryByTestId(container, "create-studio-toggle")).toBeNull();

      fireEvent.click(getByTestId(container, "studio-invite-dismiss-button"));
      flush();
      expect(queryByTestId(container, "studio-invite-banner")).toBeNull();
      unmount();
    }
  });
});
