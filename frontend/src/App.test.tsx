import { render } from "@solidjs/web";
import { fireEvent, getByRole, getByTestId, queryByTestId, waitFor } from "@testing-library/dom";
import { afterEach, describe, expect, it, vi } from "vitest";
import { App } from "./App.tsx";

const disposers: Array<() => void> = [];

const SAMPLE_USER = {
  id: "550e8400-e29b-41d4-a716-446655440000",
  displayName: "Ada Lovelace",
  primaryEmail: "ada@example.com",
};

function mountIntoContainer(fetchImpl: typeof fetch, timeoutMs?: number): HTMLDivElement {
  const container = document.createElement("div");
  document.body.appendChild(container);
  const dispose = render(
    () =>
      timeoutMs === undefined ? (
        <App fetchImpl={fetchImpl} />
      ) : (
        <App fetchImpl={fetchImpl} timeoutMs={timeoutMs} />
      ),
    container,
  );
  disposers.push(() => {
    dispose();
    container.remove();
  });
  return container;
}

function jsonResponse(status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

afterEach(() => {
  while (disposers.length > 0) {
    disposers.pop()?.();
  }
});

describe("App", () => {
  it("renders shell landmarks, checking state, UP health, and signed-out welcome view with Google login link", async () => {
    let resolveHealth: ((response: Response) => void) | undefined;
    const fetchMock = vi.fn<typeof fetch>((input) => {
      if (input === "/healthz") {
        return new Promise<Response>((resolve) => {
          resolveHealth = resolve;
        });
      }
      if (input === "/api/auth/session") {
        return Promise.resolve(
          jsonResponse(200, {
            authenticated: false,
            googleLoginEnabled: true,
          }),
        );
      }
      throw new Error(`Unexpected fetch URL: ${String(input)}`);
    });

    const container = mountIntoContainer(fetchMock);

    expect(container.querySelector("header")?.textContent).toContain("Skein");
    expect(container.querySelector("main")).not.toBeNull();
    const healthSection = getByTestId(container, "health-status-card");
    expect(healthSection.getAttribute("aria-busy")).toBe("true");
    const badge = getByTestId(container, "health-status");
    expect(badge.getAttribute("role")).toBe("status");
    expect(badge.getAttribute("aria-live")).toBe("polite");
    expect(badge.getAttribute("aria-label")).toBe("Service status: CHECKING");
    expect(badge.textContent).toBe("CHECKING");
    expect(getByTestId(container, "session-loading").getAttribute("aria-busy")).toBe("true");

    resolveHealth?.(jsonResponse(200, { status: "UP" }));

    await waitFor(() => {
      expect(getByTestId(container, "health-status").textContent).toBe("UP");
      expect(getByTestId(container, "signed-out-view")).not.toBeNull();
    });
    expect(healthSection.getAttribute("aria-busy")).toBe("false");
    expect(badge.getAttribute("aria-label")).toBe("Service status: UP");
    expect(container.textContent).toContain("HTTP 200");

    const loginLink = getByTestId(container, "google-login-link") as HTMLAnchorElement;
    expect(loginLink.getAttribute("href")).toBe("/api/auth/login/google");
    expect(loginLink.textContent).toContain("Sign in with Google");
    expect(queryByTestId(container, "signed-in-view")).toBeNull();
    expect(queryByTestId(container, "logout-button")).toBeNull();
  });

  it("renders signed-out notice without login link when googleLoginEnabled is false", async () => {
    const fetchMock = vi.fn<typeof fetch>(async (input) => {
      if (input === "/healthz") {
        return jsonResponse(200, { status: "UP" });
      }
      if (input === "/api/auth/session") {
        return jsonResponse(200, {
          authenticated: false,
          googleLoginEnabled: false,
        });
      }
      throw new Error(`Unexpected fetch URL: ${String(input)}`);
    });

    const container = mountIntoContainer(fetchMock);

    await waitFor(() => {
      expect(getByTestId(container, "signed-out-view")).not.toBeNull();
    });
    expect(queryByTestId(container, "google-login-link")).toBeNull();
    expect(getByTestId(container, "google-login-disabled-notice").textContent).toContain(
      "not currently configured",
    );
  });

  it("renders signed-in workspace view and transitions to signed-out view on Sign out", async () => {
    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      if (input === "/healthz") {
        return jsonResponse(200, { status: "UP" });
      }
      if (input === "/api/auth/session") {
        return jsonResponse(200, {
          authenticated: true,
          googleLoginEnabled: true,
          user: SAMPLE_USER,
        });
      }
      if (input === "/api/auth/logout" && init?.method === "POST") {
        return new Response(null, { status: 204 });
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const container = mountIntoContainer(fetchMock);

    await waitFor(() => {
      expect(getByTestId(container, "signed-in-view")).not.toBeNull();
    });

    expect(getByTestId(container, "user-display-name").textContent).toBe("Ada Lovelace");
    expect(getByTestId(container, "user-primary-email").textContent).toBe("ada@example.com");
    expect(queryByTestId(container, "google-login-link")).toBeNull();
    expect(container.querySelector("header")?.textContent).toContain("Workspace");

    fireEvent.click(getByTestId(container, "logout-button"));

    await waitFor(() => {
      expect(getByTestId(container, "signed-out-view")).not.toBeNull();
    });
    expect(queryByTestId(container, "signed-in-view")).toBeNull();
    expect(getByTestId(container, "google-login-link").getAttribute("href")).toBe(
      "/api/auth/login/google",
    );
    expect(fetchMock).toHaveBeenCalledWith(
      "/api/auth/logout",
      expect.objectContaining({
        method: "POST",
        credentials: "same-origin",
      }),
    );
  });

  it("keeps signed-in view and shows error when logout fails, allowing retry", async () => {
    let logoutAttempts = 0;
    const fetchMock = vi.fn<typeof fetch>(async (input, init) => {
      if (input === "/healthz") {
        return jsonResponse(200, { status: "UP" });
      }
      if (input === "/api/auth/session") {
        return jsonResponse(200, {
          authenticated: true,
          googleLoginEnabled: true,
          user: SAMPLE_USER,
        });
      }
      if (input === "/api/auth/logout" && init?.method === "POST") {
        logoutAttempts += 1;
        if (logoutAttempts === 1) {
          return jsonResponse(403, {
            type: "about:blank",
            title: "Forbidden",
            status: 403,
            detail: "Origin check failed.",
            instance: "/api/auth/logout",
          });
        }
        return new Response(null, { status: 204 });
      }
      throw new Error(`Unexpected fetch: ${String(input)}`);
    });

    const container = mountIntoContainer(fetchMock);

    await waitFor(() => {
      expect(getByTestId(container, "signed-in-view")).not.toBeNull();
    });

    fireEvent.click(getByTestId(container, "logout-button"));

    await waitFor(() => {
      expect(getByTestId(container, "logout-error").textContent).toBe("Origin check failed.");
    });
    expect(getByTestId(container, "signed-in-view")).not.toBeNull();

    fireEvent.click(getByTestId(container, "logout-button"));

    await waitFor(() => {
      expect(getByTestId(container, "signed-out-view")).not.toBeNull();
    });
  });

  it("does not call /api/auth/session when /healthz is DOWN and recovers cleanly after refresh", async () => {
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValueOnce(jsonResponse(500, { status: "DOWN" }))
      .mockResolvedValueOnce(jsonResponse(200, { status: "UP" }))
      .mockResolvedValueOnce(jsonResponse(200, { authenticated: false, googleLoginEnabled: true }));

    const container = mountIntoContainer(fetchMock);

    await waitFor(() => {
      expect(getByTestId(container, "health-status").textContent).toBe("DOWN");
      expect(getByTestId(container, "signed-out-view")).not.toBeNull();
    });
    expect(container.textContent).toContain("HTTP 500");
    expect(queryByTestId(container, "google-login-link")).toBeNull();
    expect(getByTestId(container, "signed-out-notice").textContent).toContain(
      "currently unavailable",
    );
    expect(fetchMock).toHaveBeenCalledTimes(1);
    expect(fetchMock).toHaveBeenCalledWith("/healthz", expect.any(Object));

    fireEvent.click(getByRole(container, "button", { name: "Refresh status" }));

    await waitFor(() => {
      expect(getByTestId(container, "health-status").textContent).toBe("UP");
      expect(getByTestId(container, "google-login-link")).not.toBeNull();
    });
    expect(fetchMock).toHaveBeenCalledTimes(3);
  });

  it("renders DOWN with HTTP status on non-JSON gateway responses without calling /api/auth/session", async () => {
    const fetchMock = vi.fn<typeof fetch>(
      async () =>
        new Response("<html>502 Bad Gateway</html>", {
          status: 502,
          headers: { "Content-Type": "text/html" },
        }),
    );

    const container = mountIntoContainer(fetchMock);

    await waitFor(() => {
      expect(getByTestId(container, "health-status").textContent).toBe("DOWN");
      expect(getByTestId(container, "signed-out-view")).not.toBeNull();
    });
    expect(container.textContent).toContain("HTTP 502");
    expect(getByTestId(container, "health-detail").textContent).toContain("unexpected response");
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it("renders DOWN when fetch rejects with a network error without calling /api/auth/session", async () => {
    const fetchMock = vi.fn<typeof fetch>(async () => {
      throw new TypeError("offline");
    });

    const container = mountIntoContainer(fetchMock);

    await waitFor(() => {
      expect(getByTestId(container, "health-status").textContent).toBe("DOWN");
      expect(getByTestId(container, "signed-out-view")).not.toBeNull();
    });
    expect(getByTestId(container, "health-detail").textContent).toContain("Unable to reach");
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it("degrades cleanly to signed-out view when /api/auth/session rejects with a network error", async () => {
    const fetchMock = vi.fn<typeof fetch>(async (input) => {
      if (input === "/healthz") {
        return jsonResponse(200, { status: "UP" });
      }
      throw new TypeError("session endpoint unreachable");
    });

    const container = mountIntoContainer(fetchMock);

    await waitFor(() => {
      expect(getByTestId(container, "health-status").textContent).toBe("UP");
      expect(getByTestId(container, "signed-out-view")).not.toBeNull();
    });
    expect(queryByTestId(container, "google-login-link")).toBeNull();
    expect(getByTestId(container, "signed-out-notice").textContent).toContain(
      "Unable to reach the authentication service.",
    );
  });

  it("aborts hung health requests on timeout and re-enables refresh", async () => {
    const fetchMock = vi.fn<typeof fetch>(
      (_input, init) =>
        new Promise<Response>((_resolve, reject) => {
          init?.signal?.addEventListener("abort", () => {
            reject(new DOMException("Timed out", "AbortError"));
          });
        }),
    );

    const container = mountIntoContainer(fetchMock, 15);

    await waitFor(() => {
      expect(getByTestId(container, "health-status").textContent).toBe("DOWN");
    });
    const refreshButton = getByRole(container, "button", {
      name: "Refresh status",
    }) as HTMLButtonElement;
    expect(refreshButton.disabled).toBe(false);
    expect(fetchMock).toHaveBeenCalledTimes(1);
  });

  it("aborts in-flight requests and ignores late responses after unmount", async () => {
    let capturedSignal: AbortSignal | null | undefined;
    let resolveFetch: ((response: Response) => void) | undefined;
    const fetchMock = vi.fn<typeof fetch>(
      (_input, init) =>
        new Promise<Response>((resolve) => {
          capturedSignal = init?.signal;
          resolveFetch = resolve;
        }),
    );

    const container = mountIntoContainer(fetchMock);
    expect(capturedSignal?.aborted).toBe(false);
    const dispose = disposers.pop();
    dispose?.();

    expect(capturedSignal?.aborted).toBe(true);
    resolveFetch?.(jsonResponse(200, { status: "UP" }));
    await Promise.resolve();

    expect(container.textContent).toBe("");
  });

  it("aborts in-flight session and logout requests cleanly on unmount", async () => {
    let resolveSession: ((response: Response) => void) | undefined;
    let sessionSignal: AbortSignal | null | undefined;
    const sessionFetchMock = vi.fn<typeof fetch>((input, init) => {
      if (input === "/healthz") {
        return Promise.resolve(jsonResponse(200, { status: "UP" }));
      }
      sessionSignal = init?.signal;
      return new Promise<Response>((resolve) => {
        resolveSession = resolve;
      });
    });

    const container1 = mountIntoContainer(sessionFetchMock);
    await waitFor(() => {
      expect(sessionSignal).toBeDefined();
    });
    disposers.pop()?.();
    expect(sessionSignal?.aborted).toBe(true);
    resolveSession?.(jsonResponse(200, { authenticated: false, googleLoginEnabled: true }));
    await Promise.resolve();
    expect(container1.textContent).toBe("");

    let resolveLogout: ((response: Response) => void) | undefined;
    let logoutSignal: AbortSignal | null | undefined;
    const logoutFetchMock = vi.fn<typeof fetch>((input, init) => {
      if (input === "/healthz") {
        return Promise.resolve(jsonResponse(200, { status: "UP" }));
      }
      if (input === "/api/auth/session") {
        return Promise.resolve(
          jsonResponse(200, {
            authenticated: true,
            googleLoginEnabled: true,
            user: SAMPLE_USER,
          }),
        );
      }
      logoutSignal = init?.signal;
      return new Promise<Response>((resolve) => {
        resolveLogout = resolve;
      });
    });

    const container2 = mountIntoContainer(logoutFetchMock);
    await waitFor(() => {
      expect(getByTestId(container2, "signed-in-view")).not.toBeNull();
    });

    const logoutButton = getByTestId(container2, "logout-button") as HTMLButtonElement;
    fireEvent.click(logoutButton);
    await waitFor(() => {
      expect(logoutSignal).toBeDefined();
      expect(logoutButton.disabled).toBe(true);
    });
    disposers.pop()?.();
    expect(logoutSignal?.aborted).toBe(true);
    resolveLogout?.(new Response(null, { status: 204 }));
    await Promise.resolve();
    expect(container2.textContent).toBe("");
  });
});
