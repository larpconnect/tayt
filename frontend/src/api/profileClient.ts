import { xsrfHeaders } from "./csrfToken.ts";
import type { components, paths } from "./openapi-schema.d.ts";

export type Profile = components["schemas"]["Profile"];
export type ProfileUpdateRequest = components["schemas"]["ProfileUpdateRequest"];
export type CompleteOnboardingRequest = components["schemas"]["CompleteOnboardingRequest"];
export type CompleteOnboardingResponse =
  paths["/api/v1/users/{user}:completeOnboarding"]["post"]["responses"][200]["content"]["application/json"];
export type PronounPreset = components["schemas"]["PronounPreset"];
export type ListPronounPresetsResponse =
  paths["/api/v1/pronounPresets"]["get"]["responses"][200]["content"]["application/json"];
export type GetProfileResponse =
  paths["/api/v1/users/{user}/profile"]["get"]["responses"][200]["content"]["application/json"];
export type UpdateProfileResponse =
  paths["/api/v1/users/{user}/profile"]["patch"]["responses"][200]["content"]["application/json"];
export type ProblemDetail = components["schemas"]["ProblemDetail"];

export type ProfileApiResult<T> =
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

const UNREACHABLE_PRESETS_ERROR = "Unable to load pronoun suggestions right now.";
const UNEXPECTED_PRESETS_ERROR = "Received an unexpected response while loading pronoun options.";
const UNREACHABLE_ONBOARDING_ERROR =
  "Unable to reach Skein while completing onboarding. Please try again.";
const UNEXPECTED_ONBOARDING_ERROR = "Unable to complete onboarding right now. Please try again.";
const UNREACHABLE_PROFILE_ERROR = "Unable to reach the profile service right now.";
const UNEXPECTED_PROFILE_ERROR = "Received an unexpected response from the profile service.";
const UNREACHABLE_UPDATE_ERROR =
  "Unable to reach the profile service while saving changes. Please try again.";
const UNEXPECTED_UPDATE_ERROR = "Unable to save profile changes right now. Please try again.";

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function isNonBlankString(value: unknown): value is string {
  return typeof value === "string" && value.trim().length > 0;
}

export function extractProblemMessage(body: unknown): string | null {
  if (!isRecord(body)) {
    return null;
  }
  if (isNonBlankString(body.detail)) {
    return body.detail.trim();
  }
  if (isNonBlankString(body.title)) {
    return body.title.trim();
  }
  return null;
}

export function parseProfile(body: unknown): Profile | null {
  if (!isRecord(body)) {
    return null;
  }
  if (
    !isNonBlankString(body.name) ||
    !isNonBlankString(body.displayName) ||
    !isNonBlankString(body.updateTime)
  ) {
    return null;
  }
  if (body.pronouns !== undefined && !isNonBlankString(body.pronouns)) {
    return null;
  }
  if (body.background !== undefined && !isNonBlankString(body.background)) {
    return null;
  }
  return {
    name: body.name,
    displayName: body.displayName,
    ...(body.pronouns !== undefined ? { pronouns: body.pronouns } : {}),
    ...(body.background !== undefined ? { background: body.background } : {}),
    updateTime: body.updateTime,
  };
}

const PRONOUN_PRESETS_PAGE_SIZE = 100;
const MAX_PRONOUN_PRESET_PAGES = 10;

export function parsePronounPresets(body: unknown): ListPronounPresetsResponse | null {
  if (!isRecord(body) || !Array.isArray(body.pronounPresets)) {
    return null;
  }
  if (typeof body.nextPageToken !== "string") {
    return null;
  }
  const pronounPresets: PronounPreset[] = [];
  for (const item of body.pronounPresets) {
    if (!isRecord(item) || !isNonBlankString(item.name) || !isNonBlankString(item.displayName)) {
      return null;
    }
    pronounPresets.push({
      name: item.name,
      displayName: item.displayName,
    });
  }
  return {
    pronounPresets,
    nextPageToken: body.nextPageToken,
  };
}

export function parseCompleteOnboardingResponse(body: unknown): CompleteOnboardingResponse | null {
  if (!isRecord(body) || !isNonBlankString(body.completeTime)) {
    return null;
  }
  const profile = parseProfile(body.profile);
  if (profile === null) {
    return null;
  }
  return {
    profile,
    completeTime: body.completeTime,
  };
}

function encodeUpdateMask(updateMask: string): string {
  return updateMask
    .split(",")
    .map((segment) => encodeURIComponent(segment))
    .join(",");
}

async function executeJsonRequest<T>(
  url: string,
  init: RequestInit,
  parseSuccess: (body: unknown) => T | null,
  unreachableError: string,
  unexpectedError: string,
  fetchImpl: typeof fetch,
): Promise<ProfileApiResult<T>> {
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

  if (response.ok && response.status === 200) {
    const parsed = parseSuccess(body);
    if (parsed !== null) {
      return {
        ok: true,
        data: parsed,
        httpStatus: 200,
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

export async function fetchPronounPresets(
  fetchImpl: typeof fetch = globalThis.fetch,
  signal?: AbortSignal,
): Promise<ProfileApiResult<readonly PronounPreset[]>> {
  const init: RequestInit = {
    cache: "no-store",
    credentials: "same-origin",
    headers: {
      Accept: "application/json, application/problem+json",
    },
    ...(signal !== undefined ? { signal } : {}),
  };

  const allPresets: PronounPreset[] = [];
  const seenPageTokens = new Set<string>();
  let pageToken = "";

  for (let pageCount = 0; pageCount < MAX_PRONOUN_PRESET_PAGES; pageCount += 1) {
    const url =
      pageToken === ""
        ? `/api/v1/pronounPresets?pageSize=${PRONOUN_PRESETS_PAGE_SIZE}`
        : `/api/v1/pronounPresets?pageSize=${PRONOUN_PRESETS_PAGE_SIZE}&pageToken=${encodeURIComponent(pageToken)}`;

    const pageResult = await executeJsonRequest(
      url,
      init,
      parsePronounPresets,
      UNREACHABLE_PRESETS_ERROR,
      UNEXPECTED_PRESETS_ERROR,
      fetchImpl,
    );
    if (!pageResult.ok) {
      return pageResult;
    }

    allPresets.push(...pageResult.data.pronounPresets);
    const nextToken = pageResult.data.nextPageToken;
    if (nextToken === "") {
      return {
        ok: true,
        data: allPresets,
        httpStatus: 200,
        errorDetail: null,
      };
    }
    if (nextToken.trim().length === 0 || seenPageTokens.has(nextToken)) {
      return {
        ok: false,
        data: null,
        httpStatus: 200,
        errorDetail: UNEXPECTED_PRESETS_ERROR,
      };
    }
    seenPageTokens.add(nextToken);
    pageToken = nextToken;
  }

  return {
    ok: false,
    data: null,
    httpStatus: 200,
    errorDetail: UNEXPECTED_PRESETS_ERROR,
  };
}

export function completeOnboarding(
  payload: CompleteOnboardingRequest,
  fetchImpl: typeof fetch = globalThis.fetch,
  signal?: AbortSignal,
): Promise<ProfileApiResult<CompleteOnboardingResponse>> {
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
  return executeJsonRequest(
    "/api/v1/users/me:completeOnboarding",
    init,
    parseCompleteOnboardingResponse,
    UNREACHABLE_ONBOARDING_ERROR,
    UNEXPECTED_ONBOARDING_ERROR,
    fetchImpl,
  );
}

export function fetchMyProfile(
  fetchImpl: typeof fetch = globalThis.fetch,
  signal?: AbortSignal,
): Promise<ProfileApiResult<GetProfileResponse>> {
  const init: RequestInit = {
    cache: "no-store",
    credentials: "same-origin",
    headers: {
      Accept: "application/json, application/problem+json",
    },
    ...(signal !== undefined ? { signal } : {}),
  };
  return executeJsonRequest(
    "/api/v1/users/me/profile",
    init,
    parseProfile,
    UNREACHABLE_PROFILE_ERROR,
    UNEXPECTED_PROFILE_ERROR,
    fetchImpl,
  );
}

export function updateMyProfile(
  payload: ProfileUpdateRequest,
  updateMask?: string,
  fetchImpl: typeof fetch = globalThis.fetch,
  signal?: AbortSignal,
): Promise<ProfileApiResult<UpdateProfileResponse>> {
  const query = updateMask !== undefined ? `?updateMask=${encodeUpdateMask(updateMask)}` : "";
  const init: RequestInit = {
    method: "PATCH",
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
  return executeJsonRequest(
    `/api/v1/users/me/profile${query}`,
    init,
    parseProfile,
    UNREACHABLE_UPDATE_ERROR,
    UNEXPECTED_UPDATE_ERROR,
    fetchImpl,
  );
}
