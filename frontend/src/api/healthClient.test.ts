import { describe, expect, it, vi } from "vitest";
import { fetchHealthStatus, parseHealthPayload } from "./healthClient.ts";

describe("parseHealthPayload", () => {
  it("maps HTTP 200 UP payloads to UP", () => {
    expect(parseHealthPayload(200, true, { status: "UP" })).toEqual({
      status: "UP",
      httpStatus: 200,
      detail: "All required services are responding normally.",
    });
  });

  it("maps HTTP 500 DOWN payloads to DOWN", () => {
    expect(parseHealthPayload(500, false, { status: "DOWN" })).toEqual({
      status: "DOWN",
      httpStatus: 500,
      detail: "Service reported degraded availability.",
    });
  });

  it("treats unexpected shapes or statuses as DOWN", () => {
    expect(parseHealthPayload(200, true, { status: "UNKNOWN" }).status).toBe("DOWN");
    expect(parseHealthPayload(200, true, null).status).toBe("DOWN");
    expect(parseHealthPayload(500, false, { status: "UP" }).status).toBe("DOWN");
    expect(parseHealthPayload(200, true, { status: "DOWN" })).toEqual({
      status: "DOWN",
      httpStatus: 200,
      detail: "Received an unexpected response from the health endpoint.",
    });
    expect(parseHealthPayload(502, false, { status: "DOWN" })).toEqual({
      status: "DOWN",
      httpStatus: 502,
      detail: "Received an unexpected response from the health endpoint.",
    });
  });
});

describe("fetchHealthStatus", () => {
  it("returns UP on healthy JSON response with cache disabled", async () => {
    const fetchMock = vi.fn<typeof fetch>(
      async () =>
        new Response(JSON.stringify({ status: "UP" }), {
          status: 200,
          headers: { "Content-Type": "application/json" },
        }),
    );

    const snapshot = await fetchHealthStatus(fetchMock);

    expect(fetchMock).toHaveBeenCalledWith("/healthz", {
      cache: "no-store",
      headers: { Accept: "application/json" },
    });
    expect(snapshot.status).toBe("UP");
    expect(snapshot.httpStatus).toBe(200);
  });

  it("forwards an AbortSignal when provided", async () => {
    const controller = new AbortController();
    const fetchMock = vi.fn<typeof fetch>(
      async () =>
        new Response(JSON.stringify({ status: "UP" }), {
          status: 200,
          headers: { "Content-Type": "application/json" },
        }),
    );

    await fetchHealthStatus(fetchMock, controller.signal);

    expect(fetchMock).toHaveBeenCalledWith("/healthz", {
      cache: "no-store",
      headers: { Accept: "application/json" },
      signal: controller.signal,
    });
  });

  it("returns DOWN on HTTP 500 DOWN JSON response", async () => {
    const fetchMock = vi.fn<typeof fetch>(
      async () =>
        new Response(JSON.stringify({ status: "DOWN" }), {
          status: 500,
          headers: { "Content-Type": "application/json" },
        }),
    );

    const snapshot = await fetchHealthStatus(fetchMock);

    expect(snapshot.status).toBe("DOWN");
    expect(snapshot.httpStatus).toBe(500);
  });

  it("preserves HTTP status and degrades to DOWN on non-JSON responses", async () => {
    const fetchMock = vi.fn<typeof fetch>(
      async () =>
        new Response("<html>error</html>", {
          status: 502,
          headers: { "Content-Type": "text/html" },
        }),
    );

    const snapshot = await fetchHealthStatus(fetchMock);

    expect(snapshot).toEqual({
      status: "DOWN",
      httpStatus: 502,
      detail: "Received an unexpected response from the health endpoint.",
    });
  });

  it("degrades gracefully to DOWN on network rejections", async () => {
    const fetchMock = vi.fn<typeof fetch>(async () => {
      throw new TypeError("network down");
    });

    const snapshot = await fetchHealthStatus(fetchMock);

    expect(snapshot).toEqual({
      status: "DOWN",
      httpStatus: null,
      detail: "Unable to reach the service health endpoint.",
    });
  });
});
