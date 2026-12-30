import { xsrfHeaders } from "./csrfToken.ts";
import type { components, paths } from "./openapi-schema.d.ts";
import { extractProblemMessage } from "./profileClient.ts";

export type Studio = components["schemas"]["Studio"];
export type CreateStudioRequest = components["schemas"]["CreateStudioRequest"];
export type ListStudiosResponse =
  paths["/api/v1/studios"]["get"]["responses"][200]["content"]["application/json"];
export type CreateStudioResponse =
  paths["/api/v1/studios"]["post"]["responses"][201]["content"]["application/json"];
export type GetStudioResponse =
  paths["/api/v1/studios/{studio}"]["get"]["responses"][200]["content"]["application/json"];

export type StudioApiResult<T> =
  | {
      readonly ok: true;
      readonly data: T;
      readonly httpStatus: number;
      readonly errorDetail: null;
    }
  | {
      readonly ok: false;
      readonly data: null;
      readonly httpStatus: number | null;
      readonly errorDetail: string;
    };

const UNREACHABLE_LIST_ERROR = "Unable to load your studios right now.";
const UNEXPECTED_LIST_ERROR = "Received an unexpected response while loading your studios.";
const UNREACHABLE_CREATE_ERROR =
  "Unable to reach Skein while creating your studio. Please try again.";
const UNEXPECTED_CREATE_ERROR = "Unable to create studio right now. Please try again.";
const MUTUALLY_EXCLUSIVE_STUDIO_FIELDS_ERROR =
  "Cannot combine ownerEmail and inviteToken in the same studio creation request.";
const UNREACHABLE_GET_ERROR = "Unable to reach the studio service right now.";
const UNEXPECTED_GET_ERROR = "Received an unexpected response from the studio service.";

const STUDIOS_PAGE_SIZE = 100;
const MAX_STUDIO_PAGES = 20;

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function isNonBlankString(value: unknown): value is string {
  return typeof value === "string" && value.trim().length > 0;
}

export function parseStudio(body: unknown): Studio | null {
  if (!isRecord(body)) {
    return null;
  }
  if (
    !isNonBlankString(body.name) ||
    !isNonBlankString(body.alias) ||
    !isNonBlankString(body.displayName) ||
    typeof body.viewerIsStudioAdmin !== "boolean" ||
    !isNonBlankString(body.createTime) ||
    !isNonBlankString(body.updateTime)
  ) {
    return null;
  }
  if (body.description !== undefined && !isNonBlankString(body.description)) {
    return null;
  }
  return {
    name: body.name,
    alias: body.alias,
    displayName: body.displayName,
    ...(body.description !== undefined ? { description: body.description } : {}),
    viewerIsStudioAdmin: body.viewerIsStudioAdmin,
    createTime: body.createTime,
    updateTime: body.updateTime,
  };
}

export function parseListStudiosResponse(body: unknown): ListStudiosResponse | null {
  if (!isRecord(body) || !Array.isArray(body.studios) || typeof body.nextPageToken !== "string") {
    return null;
  }
  const studios: Studio[] = [];
  for (const item of body.studios) {
    const parsed = parseStudio(item);
    if (parsed === null) {
      return null;
    }
    studios.push(parsed);
  }
  return {
    studios,
    nextPageToken: body.nextPageToken,
  };
}

async function executeStudioJsonRequest<T>(
  url: string,
  init: RequestInit,
  expectedStatus: number,
  parseSuccess: (body: unknown) => T | null,
  unreachableError: string,
  unexpectedError: string,
  fetchImpl: typeof fetch,
): Promise<StudioApiResult<T>> {
  let response: Response;
  try {
    response = await fetchImpl(url, init);
  } catch {
    return {
      ok: false,
      data: null,
      httpStatus: null,
      errorDetail: unreachableError,
    };
  }

  let body: unknown;
  try {
    body = await response.json();
  } catch {
    return {
      ok: false,
      data: null,
      httpStatus: response.status,
      errorDetail: unexpectedError,
    };
  }

  if (response.ok && response.status === expectedStatus) {
    const parsed = parseSuccess(body);
    if (parsed !== null) {
      return {
        ok: true,
        data: parsed,
        httpStatus: expectedStatus,
        errorDetail: null,
      };
    }
    return {
      ok: false,
      data: null,
      httpStatus: response.status,
      errorDetail: unexpectedError,
    };
  }

  return {
    ok: false,
    data: null,
    httpStatus: response.status,
    errorDetail: extractProblemMessage(body) ?? unexpectedError,
  };
}

export async function listMyStudios(
  fetchImpl: typeof fetch = globalThis.fetch,
  signal?: AbortSignal,
): Promise<StudioApiResult<readonly Studio[]>> {
  const init: RequestInit = {
    cache: "no-store",
    credentials: "same-origin",
    headers: {
      Accept: "application/json, application/problem+json",
    },
    ...(signal !== undefined ? { signal } : {}),
  };

  const allStudios: Studio[] = [];
  const seenPageTokens = new Set<string>();
  let pageToken = "";

  for (let pageCount = 0; pageCount < MAX_STUDIO_PAGES; pageCount += 1) {
    const url =
      pageToken === ""
        ? `/api/v1/studios?mine=true&pageSize=${STUDIOS_PAGE_SIZE}`
        : `/api/v1/studios?mine=true&pageSize=${STUDIOS_PAGE_SIZE}&pageToken=${encodeURIComponent(pageToken)}`;

    const pageResult = await executeStudioJsonRequest(
      url,
      init,
      200,
      parseListStudiosResponse,
      UNREACHABLE_LIST_ERROR,
      UNEXPECTED_LIST_ERROR,
      fetchImpl,
    );
    if (!pageResult.ok) {
      return pageResult;
    }

    allStudios.push(...pageResult.data.studios);
    const nextToken = pageResult.data.nextPageToken;
    if (nextToken === "") {
      return {
        ok: true,
        data: allStudios,
        httpStatus: 200,
        errorDetail: null,
      };
    }
    if (nextToken.trim().length === 0 || seenPageTokens.has(nextToken)) {
      return {
        ok: false,
        data: null,
        httpStatus: 200,
        errorDetail: UNEXPECTED_LIST_ERROR,
      };
    }
    seenPageTokens.add(nextToken);
    pageToken = nextToken;
  }

  return {
    ok: false,
    data: null,
    httpStatus: 200,
    errorDetail: UNEXPECTED_LIST_ERROR,
  };
}

export function createStudio(
  payload: CreateStudioRequest,
  fetchImpl: typeof fetch = globalThis.fetch,
  signal?: AbortSignal,
): Promise<StudioApiResult<CreateStudioResponse>> {
  if (payload.ownerEmail !== undefined && payload.inviteToken !== undefined) {
    return Promise.resolve({
      ok: false,
      data: null,
      httpStatus: null,
      errorDetail: MUTUALLY_EXCLUSIVE_STUDIO_FIELDS_ERROR,
    });
  }
  const init: RequestInit = {
    method: "POST",
    cache: "no-store",
    credentials: "same-origin",
    headers: {
      Accept: "application/json, application/problem+json",
      "Content-Type": "application/json",
      ...xsrfHeaders(),
    },
    body: JSON.stringify(payload),
    ...(signal !== undefined ? { signal } : {}),
  };
  return executeStudioJsonRequest(
    "/api/v1/studios",
    init,
    201,
    parseStudio,
    UNREACHABLE_CREATE_ERROR,
    UNEXPECTED_CREATE_ERROR,
    fetchImpl,
  );
}

export function getStudio(
  studio: string,
  fetchImpl: typeof fetch = globalThis.fetch,
  signal?: AbortSignal,
): Promise<StudioApiResult<GetStudioResponse>> {
  const init: RequestInit = {
    cache: "no-store",
    credentials: "same-origin",
    headers: {
      Accept: "application/json, application/problem+json",
    },
    ...(signal !== undefined ? { signal } : {}),
  };
  return executeStudioJsonRequest(
    `/api/v1/studios/${encodeURIComponent(studio)}`,
    init,
    200,
    parseStudio,
    UNREACHABLE_GET_ERROR,
    UNEXPECTED_GET_ERROR,
    fetchImpl,
  );
}
