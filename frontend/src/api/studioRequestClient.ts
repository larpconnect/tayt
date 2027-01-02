import { xsrfHeaders } from "./csrfToken.ts";
import type { components, paths } from "./openapi-schema.d.ts";
import { extractProblemMessage } from "./profileClient.ts";

export type StudioRequestState = components["schemas"]["StudioRequestState"];
export type StudioRequest = components["schemas"]["StudioRequest"];
export type CreateStudioRequestPayload = components["schemas"]["CreateStudioRequestPayload"];
export type RejectStudioRequestPayload = components["schemas"]["RejectStudioRequestPayload"];
export type CreateStudioRequestResponse =
  paths["/api/v1/studioRequests"]["post"]["responses"][201]["content"]["application/json"];
export type ListStudioRequestsResponse =
  paths["/api/v1/studioRequests"]["get"]["responses"][200]["content"]["application/json"];
export type CancelStudioRequestResponse =
  paths["/api/v1/studioRequests/{studioRequest}:cancel"]["post"]["responses"][200]["content"]["application/json"];
export type ApproveStudioRequestResponse =
  paths["/api/v1/studioRequests/{studioRequest}:approve"]["post"]["responses"][200]["content"]["application/json"];
export type RejectStudioRequestResponse =
  paths["/api/v1/studioRequests/{studioRequest}:reject"]["post"]["responses"][200]["content"]["application/json"];

export type RequesterStudioRequest = Omit<
  StudioRequest,
  | "requester"
  | "requesterDisplayName"
  | "requesterEmail"
  | "privateRejectionReason"
  | "decidedBy"
  | "decidedByEmail"
>;

export type StudioRequestApiResult<T> =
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

export interface ListStudioRequestsOptions {
  readonly mine?: boolean;
  readonly state?: StudioRequestState;
  readonly pageSize?: number;
  readonly pageToken?: string;
}

const STUDIO_REQUEST_RESOURCE_PREFIX = "studioRequests/";
const UUID_V7_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;

const UNREACHABLE_CREATE_REQUEST_ERROR =
  "Unable to reach Skein while submitting your studio request. Please try again.";
const UNEXPECTED_CREATE_REQUEST_ERROR =
  "Unable to submit your studio request right now. Please try again.";
const UNREACHABLE_LIST_REQUESTS_ERROR = "Unable to load studio requests right now.";
const UNEXPECTED_LIST_REQUESTS_ERROR =
  "Received an unexpected response while loading studio requests.";
const UNREACHABLE_CANCEL_REQUEST_ERROR =
  "Unable to reach Skein while cancelling your studio request. Please try again.";
const UNEXPECTED_CANCEL_REQUEST_ERROR =
  "Unable to cancel your studio request right now. Please try again.";
const UNREACHABLE_APPROVE_REQUEST_ERROR =
  "Unable to reach Skein while approving the studio request. Please try again.";
const UNEXPECTED_APPROVE_REQUEST_ERROR =
  "Unable to approve the studio request right now. Please try again.";
const UNREACHABLE_REJECT_REQUEST_ERROR =
  "Unable to reach Skein while rejecting the studio request. Please try again.";
const UNEXPECTED_REJECT_REQUEST_ERROR =
  "Unable to reject the studio request right now. Please try again.";

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function isNonBlankString(value: unknown): value is string {
  return typeof value === "string" && value.trim().length > 0;
}

function isOptionalNonBlankString(value: unknown): value is string | undefined {
  return value === undefined || isNonBlankString(value);
}

function isStudioRequestState(value: unknown): value is StudioRequestState {
  return (
    value === "PENDING" || value === "APPROVED" || value === "REJECTED" || value === "CANCELLED"
  );
}

export function extractStudioRequestId(name: string): string | null {
  if (!name.startsWith(STUDIO_REQUEST_RESOURCE_PREFIX)) {
    return null;
  }
  const candidate = name.slice(STUDIO_REQUEST_RESOURCE_PREFIX.length);
  return UUID_V7_PATTERN.test(candidate) ? candidate : null;
}

function resolveStudioRequestIdSegment(idOrName: string): string {
  return extractStudioRequestId(idOrName) ?? idOrName;
}

export function stripAdminStudioRequestFields(request: StudioRequest): RequesterStudioRequest {
  const {
    requester: _requester,
    requesterDisplayName: _requesterDisplayName,
    requesterEmail: _requesterEmail,
    privateRejectionReason: _privateRejectionReason,
    decidedBy: _decidedBy,
    decidedByEmail: _decidedByEmail,
    ...requesterSafe
  } = request;
  return requesterSafe;
}

export function parseStudioRequest(body: unknown): StudioRequest | null {
  if (!isRecord(body)) {
    return null;
  }
  if (
    typeof body.name !== "string" ||
    extractStudioRequestId(body.name) === null ||
    !isStudioRequestState(body.state) ||
    !isNonBlankString(body.displayName) ||
    !isNonBlankString(body.alias) ||
    !isNonBlankString(body.createTime)
  ) {
    return null;
  }

  const optionalStringKeys = [
    "description",
    "requestNote",
    "approveTime",
    "rejectTime",
    "cancelTime",
    "sharedRejectionReason",
    "approvedStudio",
    "approvedStudioAlias",
    "requester",
    "requesterDisplayName",
    "requesterEmail",
    "privateRejectionReason",
    "decidedBy",
    "decidedByEmail",
  ] as const;

  for (const key of optionalStringKeys) {
    if (!isOptionalNonBlankString(body[key])) {
      return null;
    }
  }

  return {
    name: body.name,
    state: body.state,
    displayName: body.displayName,
    alias: body.alias,
    createTime: body.createTime,
    ...(typeof body.description === "string" ? { description: body.description } : {}),
    ...(typeof body.requestNote === "string" ? { requestNote: body.requestNote } : {}),
    ...(typeof body.approveTime === "string" ? { approveTime: body.approveTime } : {}),
    ...(typeof body.rejectTime === "string" ? { rejectTime: body.rejectTime } : {}),
    ...(typeof body.cancelTime === "string" ? { cancelTime: body.cancelTime } : {}),
    ...(typeof body.sharedRejectionReason === "string"
      ? { sharedRejectionReason: body.sharedRejectionReason }
      : {}),
    ...(typeof body.approvedStudio === "string" ? { approvedStudio: body.approvedStudio } : {}),
    ...(typeof body.approvedStudioAlias === "string"
      ? { approvedStudioAlias: body.approvedStudioAlias }
      : {}),
    ...(typeof body.requester === "string" ? { requester: body.requester } : {}),
    ...(typeof body.requesterDisplayName === "string"
      ? { requesterDisplayName: body.requesterDisplayName }
      : {}),
    ...(typeof body.requesterEmail === "string" ? { requesterEmail: body.requesterEmail } : {}),
    ...(typeof body.privateRejectionReason === "string"
      ? { privateRejectionReason: body.privateRejectionReason }
      : {}),
    ...(typeof body.decidedBy === "string" ? { decidedBy: body.decidedBy } : {}),
    ...(typeof body.decidedByEmail === "string" ? { decidedByEmail: body.decidedByEmail } : {}),
  };
}

export function parseRequesterStudioRequest(body: unknown): RequesterStudioRequest | null {
  const parsed = parseStudioRequest(body);
  return parsed !== null ? stripAdminStudioRequestFields(parsed) : null;
}

export function parseListStudioRequestsResponse(
  body: unknown,
  requesterOnly = false,
): ListStudioRequestsResponse | null {
  if (!isRecord(body) || !Array.isArray(body.studioRequests)) {
    return null;
  }
  if (!isOptionalNonBlankString(body.nextPageToken)) {
    return null;
  }
  const studioRequests: StudioRequest[] = [];
  for (const item of body.studioRequests) {
    const parsed = parseStudioRequest(item);
    if (parsed === null) {
      return null;
    }
    studioRequests.push(requesterOnly ? stripAdminStudioRequestFields(parsed) : parsed);
  }
  return {
    studioRequests,
    ...(typeof body.nextPageToken === "string" ? { nextPageToken: body.nextPageToken } : {}),
  };
}

function buildRequestInit(
  method: "GET" | "POST",
  headers: Record<string, string>,
  body?: string,
  signal?: AbortSignal,
): RequestInit {
  return {
    ...(method === "POST" ? { method } : {}),
    cache: "no-store",
    credentials: "same-origin",
    headers,
    ...(body !== undefined ? { body } : {}),
    ...(signal !== undefined ? { signal } : {}),
  };
}

async function executeStudioRequestJsonRequest<T>(
  url: string,
  init: RequestInit,
  expectedStatus: number,
  parseSuccess: (body: unknown) => T | null,
  unreachableError: string,
  unexpectedError: string,
  fetchImpl: typeof fetch,
): Promise<StudioRequestApiResult<T>> {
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

export function createStudioRequest(
  payload: CreateStudioRequestPayload,
  fetchImpl: typeof fetch = globalThis.fetch,
  signal?: AbortSignal,
): Promise<StudioRequestApiResult<RequesterStudioRequest>> {
  const init = buildRequestInit(
    "POST",
    {
      Accept: "application/json, application/problem+json",
      "Content-Type": "application/json",
      ...xsrfHeaders(),
    },
    JSON.stringify(payload),
    signal,
  );
  return executeStudioRequestJsonRequest(
    "/api/v1/studioRequests",
    init,
    201,
    parseRequesterStudioRequest,
    UNREACHABLE_CREATE_REQUEST_ERROR,
    UNEXPECTED_CREATE_REQUEST_ERROR,
    fetchImpl,
  );
}

export function listStudioRequests(
  options: ListStudioRequestsOptions = {},
  fetchImpl: typeof fetch = globalThis.fetch,
  signal?: AbortSignal,
): Promise<StudioRequestApiResult<ListStudioRequestsResponse>> {
  const params = new URLSearchParams();
  if (options.mine !== undefined) {
    params.set("mine", String(options.mine));
  }
  if (options.state !== undefined) {
    params.set("state", options.state);
  }
  if (options.pageSize !== undefined) {
    params.set("pageSize", String(options.pageSize));
  }
  if (options.pageToken !== undefined && options.pageToken.length > 0) {
    params.set("pageToken", options.pageToken);
  }
  const query = params.toString();
  const url = query.length > 0 ? `/api/v1/studioRequests?${query}` : "/api/v1/studioRequests";
  const requesterOnly = options.mine === true;
  const init = buildRequestInit(
    "GET",
    {
      Accept: "application/json, application/problem+json",
    },
    undefined,
    signal,
  );
  return executeStudioRequestJsonRequest(
    url,
    init,
    200,
    (body) => parseListStudioRequestsResponse(body, requesterOnly),
    UNREACHABLE_LIST_REQUESTS_ERROR,
    UNEXPECTED_LIST_REQUESTS_ERROR,
    fetchImpl,
  );
}

export function cancelStudioRequest(
  studioRequestId: string,
  fetchImpl: typeof fetch = globalThis.fetch,
  signal?: AbortSignal,
): Promise<StudioRequestApiResult<RequesterStudioRequest>> {
  const targetId = resolveStudioRequestIdSegment(studioRequestId);
  const init = buildRequestInit(
    "POST",
    {
      Accept: "application/json, application/problem+json",
      "Content-Type": "application/json",
      ...xsrfHeaders(),
    },
    "{}",
    signal,
  );
  return executeStudioRequestJsonRequest(
    `/api/v1/studioRequests/${encodeURIComponent(targetId)}:cancel`,
    init,
    200,
    parseRequesterStudioRequest,
    UNREACHABLE_CANCEL_REQUEST_ERROR,
    UNEXPECTED_CANCEL_REQUEST_ERROR,
    fetchImpl,
  );
}

export function approveStudioRequest(
  studioRequestId: string,
  fetchImpl: typeof fetch = globalThis.fetch,
  signal?: AbortSignal,
): Promise<StudioRequestApiResult<ApproveStudioRequestResponse>> {
  const targetId = resolveStudioRequestIdSegment(studioRequestId);
  const init = buildRequestInit(
    "POST",
    {
      Accept: "application/json, application/problem+json",
      "Content-Type": "application/json",
      ...xsrfHeaders(),
    },
    "{}",
    signal,
  );
  return executeStudioRequestJsonRequest(
    `/api/v1/studioRequests/${encodeURIComponent(targetId)}:approve`,
    init,
    200,
    parseStudioRequest,
    UNREACHABLE_APPROVE_REQUEST_ERROR,
    UNEXPECTED_APPROVE_REQUEST_ERROR,
    fetchImpl,
  );
}

export function rejectStudioRequest(
  studioRequestId: string,
  payload: RejectStudioRequestPayload = {},
  fetchImpl: typeof fetch = globalThis.fetch,
  signal?: AbortSignal,
): Promise<StudioRequestApiResult<RejectStudioRequestResponse>> {
  const targetId = resolveStudioRequestIdSegment(studioRequestId);
  const init = buildRequestInit(
    "POST",
    {
      Accept: "application/json, application/problem+json",
      "Content-Type": "application/json",
      ...xsrfHeaders(),
    },
    JSON.stringify(payload),
    signal,
  );
  return executeStudioRequestJsonRequest(
    `/api/v1/studioRequests/${encodeURIComponent(targetId)}:reject`,
    init,
    200,
    parseStudioRequest,
    UNREACHABLE_REJECT_REQUEST_ERROR,
    UNEXPECTED_REJECT_REQUEST_ERROR,
    fetchImpl,
  );
}
