import { xsrfHeaders } from "./csrfToken.ts";
import type { components, paths } from "./openapi-schema.d.ts";
import { extractProblemMessage } from "./profileClient.ts";
import { isValidStudioInviteToken } from "./studioInviteStorage.ts";

export type StudioInviteState = components["schemas"]["StudioInviteState"];
export type StudioInvite = components["schemas"]["StudioInvite"];
export type CreateStudioInviteRequest = components["schemas"]["CreateStudioInviteRequest"];
export type CreateStudioInviteResponse =
  paths["/api/v1/studioInvites"]["post"]["responses"][201]["content"]["application/json"];
export type ListStudioInvitesResponse =
  paths["/api/v1/studioInvites"]["get"]["responses"][200]["content"]["application/json"];
export type InspectStudioInviteRequest = components["schemas"]["InspectStudioInviteRequest"];
export type StudioInviteInspectionStatus = components["schemas"]["StudioInviteInspectionStatus"];
export type InspectStudioInviteResponse =
  paths["/api/v1/studioInvites:inspect"]["post"]["responses"][200]["content"]["application/json"];
export type RevokeStudioInviteResponse =
  paths["/api/v1/studioInvites/{studioInvite}:revoke"]["post"]["responses"][200]["content"]["application/json"];

export type StudioInviteApiResult<T> =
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

export interface ListStudioInvitesOptions {
  readonly pageSize?: number;
  readonly pageToken?: string;
}

const STUDIO_INVITE_RESOURCE_PREFIX = "studioInvites/";
const UUID_V7_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;

const UNREACHABLE_CREATE_INVITE_ERROR =
  "Unable to reach Skein while creating a studio invite. Please try again.";
const UNEXPECTED_CREATE_INVITE_ERROR =
  "Unable to create a studio invite right now. Please try again.";
const UNREACHABLE_LIST_INVITES_ERROR = "Unable to load studio invites right now.";
const UNEXPECTED_LIST_INVITES_ERROR =
  "Received an unexpected response while loading studio invites.";
const UNREACHABLE_REVOKE_INVITE_ERROR =
  "Unable to reach Skein while revoking the studio invite. Please try again.";
const UNEXPECTED_REVOKE_INVITE_ERROR =
  "Unable to revoke the studio invite right now. Please try again.";
const UNREACHABLE_INSPECT_INVITE_ERROR =
  "Unable to verify your studio invitation right now. Please try again.";
const UNEXPECTED_INSPECT_INVITE_ERROR =
  "Received an unexpected response while verifying your studio invitation.";

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function isNonBlankString(value: unknown): value is string {
  return typeof value === "string" && value.trim().length > 0;
}

function isOptionalNonBlankString(value: unknown): value is string | undefined {
  return value === undefined || isNonBlankString(value);
}

function isStudioInviteState(value: unknown): value is StudioInviteState {
  return value === "ACTIVE" || value === "REDEEMED" || value === "REVOKED" || value === "EXPIRED";
}

function isNonUsableInspectionStatus(
  value: unknown,
): value is Exclude<StudioInviteInspectionStatus, "USABLE"> {
  return (
    value === "EMAIL_MISMATCH" ||
    value === "EXPIRED" ||
    value === "ALREADY_REDEEMED" ||
    value === "REVOKED" ||
    value === "INVALID_TOKEN"
  );
}

export function extractStudioInviteId(name: string): string | null {
  if (!name.startsWith(STUDIO_INVITE_RESOURCE_PREFIX)) {
    return null;
  }
  const candidate = name.slice(STUDIO_INVITE_RESOURCE_PREFIX.length);
  return UUID_V7_PATTERN.test(candidate) ? candidate : null;
}

export function parseStudioInvite(body: unknown): StudioInvite | null {
  if (!isRecord(body)) {
    return null;
  }
  if (
    typeof body.name !== "string" ||
    extractStudioInviteId(body.name) === null ||
    !isStudioInviteState(body.state) ||
    !isNonBlankString(body.createTime) ||
    !isNonBlankString(body.expireTime)
  ) {
    return null;
  }
  if (
    !isOptionalNonBlankString(body.restrictedEmail) ||
    !isOptionalNonBlankString(body.label) ||
    !isOptionalNonBlankString(body.redeemTime) ||
    !isOptionalNonBlankString(body.revokeTime) ||
    !isOptionalNonBlankString(body.redeemedStudio) ||
    !isOptionalNonBlankString(body.redeemedStudioAlias)
  ) {
    return null;
  }
  return {
    name: body.name,
    state: body.state,
    createTime: body.createTime,
    expireTime: body.expireTime,
    ...(body.restrictedEmail !== undefined ? { restrictedEmail: body.restrictedEmail } : {}),
    ...(body.label !== undefined ? { label: body.label } : {}),
    ...(body.redeemTime !== undefined ? { redeemTime: body.redeemTime } : {}),
    ...(body.revokeTime !== undefined ? { revokeTime: body.revokeTime } : {}),
    ...(body.redeemedStudio !== undefined ? { redeemedStudio: body.redeemedStudio } : {}),
    ...(body.redeemedStudioAlias !== undefined
      ? { redeemedStudioAlias: body.redeemedStudioAlias }
      : {}),
  };
}

export function parseCreateStudioInviteResponse(body: unknown): CreateStudioInviteResponse | null {
  if (!isRecord(body) || !isValidStudioInviteToken(body.inviteToken)) {
    return null;
  }
  const studioInvite = parseStudioInvite(body.studioInvite);
  if (studioInvite === null) {
    return null;
  }
  return {
    studioInvite,
    inviteToken: body.inviteToken,
  };
}

export function parseListStudioInvitesResponse(body: unknown): ListStudioInvitesResponse | null {
  if (
    !isRecord(body) ||
    !Array.isArray(body.studioInvites) ||
    typeof body.nextPageToken !== "string"
  ) {
    return null;
  }
  const studioInvites: StudioInvite[] = [];
  for (const item of body.studioInvites) {
    const parsed = parseStudioInvite(item);
    if (parsed === null) {
      return null;
    }
    studioInvites.push(parsed);
  }
  return {
    studioInvites,
    nextPageToken: body.nextPageToken,
  };
}

export function parseInspectStudioInviteResponse(
  body: unknown,
): InspectStudioInviteResponse | null {
  if (!isRecord(body)) {
    return null;
  }
  if (body.status === "USABLE") {
    if (!isNonBlankString(body.expireTime)) {
      return null;
    }
    return {
      status: "USABLE",
      expireTime: body.expireTime,
    };
  }
  if (isNonUsableInspectionStatus(body.status)) {
    if (body.expireTime !== undefined) {
      return null;
    }
    return {
      status: body.status,
    };
  }
  return null;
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

async function executeStudioInviteJsonRequest<T>(
  url: string,
  init: RequestInit,
  expectedStatus: number,
  parseSuccess: (body: unknown) => T | null,
  unreachableError: string,
  unexpectedError: string,
  fetchImpl: typeof fetch,
): Promise<StudioInviteApiResult<T>> {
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

export function createStudioInvite(
  payload: CreateStudioInviteRequest,
  fetchImpl: typeof fetch = globalThis.fetch,
  signal?: AbortSignal,
): Promise<StudioInviteApiResult<CreateStudioInviteResponse>> {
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
  return executeStudioInviteJsonRequest(
    "/api/v1/studioInvites",
    init,
    201,
    parseCreateStudioInviteResponse,
    UNREACHABLE_CREATE_INVITE_ERROR,
    UNEXPECTED_CREATE_INVITE_ERROR,
    fetchImpl,
  );
}

export function listStudioInvites(
  options: ListStudioInvitesOptions = {},
  fetchImpl: typeof fetch = globalThis.fetch,
  signal?: AbortSignal,
): Promise<StudioInviteApiResult<ListStudioInvitesResponse>> {
  const params = new URLSearchParams();
  if (options.pageSize !== undefined) {
    params.set("pageSize", String(options.pageSize));
  }
  if (options.pageToken !== undefined && options.pageToken.length > 0) {
    params.set("pageToken", options.pageToken);
  }
  const query = params.toString();
  const url = query.length > 0 ? `/api/v1/studioInvites?${query}` : "/api/v1/studioInvites";
  const init = buildRequestInit(
    "GET",
    {
      Accept: "application/json, application/problem+json",
    },
    undefined,
    signal,
  );
  return executeStudioInviteJsonRequest(
    url,
    init,
    200,
    parseListStudioInvitesResponse,
    UNREACHABLE_LIST_INVITES_ERROR,
    UNEXPECTED_LIST_INVITES_ERROR,
    fetchImpl,
  );
}

export function revokeStudioInvite(
  studioInviteId: string,
  fetchImpl: typeof fetch = globalThis.fetch,
  signal?: AbortSignal,
): Promise<StudioInviteApiResult<RevokeStudioInviteResponse>> {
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
  return executeStudioInviteJsonRequest(
    `/api/v1/studioInvites/${encodeURIComponent(studioInviteId)}:revoke`,
    init,
    200,
    parseStudioInvite,
    UNREACHABLE_REVOKE_INVITE_ERROR,
    UNEXPECTED_REVOKE_INVITE_ERROR,
    fetchImpl,
  );
}

export function inspectStudioInvite(
  payload: InspectStudioInviteRequest,
  fetchImpl: typeof fetch = globalThis.fetch,
  signal?: AbortSignal,
): Promise<StudioInviteApiResult<InspectStudioInviteResponse>> {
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
  return executeStudioInviteJsonRequest(
    "/api/v1/studioInvites:inspect",
    init,
    200,
    parseInspectStudioInviteResponse,
    UNREACHABLE_INSPECT_INVITE_ERROR,
    UNEXPECTED_INSPECT_INVITE_ERROR,
    fetchImpl,
  );
}
