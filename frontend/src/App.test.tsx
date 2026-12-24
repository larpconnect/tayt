import { render } from "@solidjs/web";
import { fireEvent, getByRole, getByTestId, waitFor } from "@testing-library/dom";
import { afterEach, describe, expect, it, vi } from "vitest";
import { App } from "./App.tsx";

const disposers: Array<() => void> = [];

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

function jsonResponse(status: number, body: Record<string, string>): Response {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

afterEach(() => {
  while (disposers.length > 0) {
    const dispose = disposers.pop();
    dispose?.();
  }
});

describe("App", () => {
  it("renders accessible shell landmarks, initial checking state, and resolved UP status", async () => {
    let resolveFetch: ((response: Response) => void) | undefined;
    const fetchMock = vi.fn<typeof fetch>(
      () =>
        new Promise<Response>((resolve) => {
          resolveFetch = resolve;
        }),
    );

    const container = mountIntoContainer(fetchMock);

    expect(container.querySelector("header")?.textContent).toContain("Skein");
    expect(container.querySelector("main")).not.toBeNull();
    const section = container.querySelector("section");
    expect(section?.getAttribute("aria-busy")).toBe("true");
    const badge = getByTestId(container, "health-status");
    expect(badge.getAttribute("role")).toBe("status");
    expect(badge.getAttribute("aria-live")).toBe("polite");
    expect(badge.getAttribute("aria-label")).toBe("Service status: CHECKING");
    expect(badge.textContent).toBe("CHECKING");

    resolveFetch?.(jsonResponse(200, { status: "UP" }));

    await waitFor(() => {
      expect(getByTestId(container, "health-status").textContent).toBe("UP");
    });
    expect(section?.getAttribute("aria-busy")).toBe("false");
    expect(badge.getAttribute("aria-label")).toBe("Service status: UP");
    expect(container.textContent).toContain("HTTP 200");
  });

  it("renders DOWN on HTTP 500 and recovers to UP after refresh", async () => {
    const fetchMock = vi
      .fn<typeof fetch>()
      .mockResolvedValueOnce(jsonResponse(500, { status: "DOWN" }))
      .mockResolvedValueOnce(jsonResponse(200, { status: "UP" }));

    const container = mountIntoContainer(fetchMock);

    await waitFor(() => {
      expect(getByTestId(container, "health-status").textContent).toBe("DOWN");
    });
    expect(container.textContent).toContain("HTTP 500");

    fireEvent.click(getByRole(container, "button", { name: "Refresh status" }));

    await waitFor(() => {
      expect(getByTestId(container, "health-status").textContent).toBe("UP");
    });
    expect(fetchMock).toHaveBeenCalledTimes(2);
  });

  it("renders DOWN with HTTP status on non-JSON gateway responses", async () => {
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
    });
    expect(container.textContent).toContain("HTTP 502");
    expect(getByTestId(container, "health-detail").textContent).toContain("unexpected response");
  });

  it("renders DOWN when fetch rejects with a network error", async () => {
    const fetchMock = vi.fn<typeof fetch>(async () => {
      throw new TypeError("offline");
    });

    const container = mountIntoContainer(fetchMock);

    await waitFor(() => {
      expect(getByTestId(container, "health-status").textContent).toBe("DOWN");
    });
    expect(getByTestId(container, "health-detail").textContent).toContain("Unable to reach");
  });

  it("aborts hung requests on timeout and re-enables refresh", async () => {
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
});
