import type { paths } from "./openapi-schema.d.ts";

export type HealthUpResponse =
  paths["/healthz"]["get"]["responses"][200]["content"]["application/json"];
export type HealthDownResponse =
  paths["/healthz"]["get"]["responses"][500]["content"]["application/json"];
export type HealthStatus = HealthUpResponse["status"] | HealthDownResponse["status"];

export interface HealthSnapshot {
  readonly status: HealthStatus;
  readonly httpStatus: number | null;
  readonly detail: string;
}

export function parseHealthPayload(httpStatus: number, ok: boolean, body: unknown): HealthSnapshot {
  // Tolerates additional fields for forward compatibility while strictly checking status + HTTP code.
  if (typeof body === "object" && body !== null && "status" in body) {
    const rawStatus = body.status;
    if (ok && httpStatus === 200 && rawStatus === "UP") {
      return {
        status: "UP",
        httpStatus,
        detail: "All required services are responding normally.",
      };
    }
    if (!ok && httpStatus === 500 && rawStatus === "DOWN") {
      return {
        status: "DOWN",
        httpStatus,
        detail: "Service reported degraded availability.",
      };
    }
  }
  return {
    status: "DOWN",
    httpStatus,
    detail: "Received an unexpected response from the health endpoint.",
  };
}

export async function fetchHealthStatus(
  fetchImpl: typeof fetch = globalThis.fetch,
  signal?: AbortSignal,
): Promise<HealthSnapshot> {
  const init: RequestInit = {
    cache: "no-store",
    headers: {
      Accept: "application/json",
    },
    ...(signal !== undefined ? { signal } : {}),
  };

  let response: Response;
  try {
    response = await fetchImpl("/healthz", init);
  } catch {
    return {
      status: "DOWN",
      httpStatus: null,
      detail: "Unable to reach the service health endpoint.",
    };
  }

  try {
    const payload: unknown = await response.json();
    return parseHealthPayload(response.status, response.ok, payload);
  } catch {
    return {
      status: "DOWN",
      httpStatus: response.status,
      detail: "Received an unexpected response from the health endpoint.",
    };
  }
}
