import { xsrfHeaders } from "./csrfToken.ts";
import type { components, paths } from "./openapi-schema.d.ts";

export type AuthSessionResponse =
  paths["/api/auth/session"]["get"]["responses"][200]["content"]["application/json"];
export type AuthenticatedSessionResponse = components["schemas"]["AuthenticatedSessionResponse"];
export type UnauthenticatedSessionResponse =
  components["schemas"]["UnauthenticatedSessionResponse"];
export type AuthenticatedUser = components["schemas"]["AuthenticatedUser"];
export type StudioRegistrationMode = components["schemas"]["StudioRegistrationMode"];
export type StudioRegistrationPolicy = components["schemas"]["StudioRegistrationPolicy"];
export type ProblemDetailResponse = components["schemas"]["ProblemDetail"];
export type LogoutResponseStatus = keyof paths["/api/auth/logout"]["post"]["responses"];

export type AuthSessionSnapshot =
  | {
      readonly authenticated: true;
      readonly googleLoginEnabled: boolean;
      readonly user: AuthenticatedUser;
      readonly studioRegistration: StudioRegistrationPolicy;
      readonly httpStatus: number;
      readonly errorDetail: null;
    }
  | {
      readonly authenticated: false;
      readonly googleLoginEnabled: boolean;
      readonly httpStatus: number | null;
      readonly errorDetail: string | null;
    };

export interface LogoutResult {
  readonly ok: boolean;
  readonly httpStatus: number | null;
  readonly errorDetail: string | null;
}

const UNEXPECTED_SESSION_ERROR = "Received an unexpected response from the authentication service.";
const UNREACHABLE_SESSION_ERROR = "Unable to reach the authentication service.";
const DEFAULT_LOGOUT_ERROR = "Unable to sign out right now. Please try again.";
const UNREACHABLE_LOGOUT_ERROR = "Unable to reach the sign-out endpoint. Please try again.";

function isNonBlankString(value: unknown): value is string {
  return typeof value === "string" && value.trim().length > 0;
}

function isStudioRegistrationMode(value: unknown): value is StudioRegistrationMode {
  return (
    value === "ADMIN_ONLY" ||
    value === "INVITE_ONLY" ||
    value === "ADMIN_APPROVAL" ||
    value === "SELF_SERVE"
  );
}

function parseAuthenticatedUser(value: unknown): AuthenticatedUser | null {
  if (typeof value !== "object" || value === null) {
    return null;
  }
  if (
    !("id" in value) ||
    !("displayName" in value) ||
    !("primaryEmail" in value) ||
    !("onboardingCompleted" in value) ||
    !("instanceAdmin" in value)
  ) {
    return null;
  }
  if (
    !isNonBlankString(value.id) ||
    !isNonBlankString(value.displayName) ||
    !isNonBlankString(value.primaryEmail) ||
    typeof value.onboardingCompleted !== "boolean" ||
    typeof value.instanceAdmin !== "boolean"
  ) {
    return null;
  }
  return {
    id: value.id,
    displayName: value.displayName,
    primaryEmail: value.primaryEmail,
    onboardingCompleted: value.onboardingCompleted,
    instanceAdmin: value.instanceAdmin,
  };
}

function isNonNegativeInteger(value: unknown): value is number {
  return typeof value === "number" && Number.isInteger(value) && value >= 0;
}

function isPositiveInteger(value: unknown): value is number {
  return typeof value === "number" && Number.isInteger(value) && value >= 1;
}

function parseStudioRegistrationPolicy(value: unknown): StudioRegistrationPolicy | null {
  if (typeof value !== "object" || value === null || Array.isArray(value)) {
    return null;
  }
  if (
    !("mode" in value) ||
    !("maxOwnedStudiosPerUser" in value) ||
    !("ownedStudioCount" in value) ||
    !("canCreateStudio" in value) ||
    !("maxOpenRequestsPerUser" in value) ||
    !("openRequestCount" in value) ||
    !("canRequestStudio" in value)
  ) {
    return null;
  }
  if (
    !isStudioRegistrationMode(value.mode) ||
    !isPositiveInteger(value.maxOwnedStudiosPerUser) ||
    !isNonNegativeInteger(value.ownedStudioCount) ||
    typeof value.canCreateStudio !== "boolean" ||
    !isPositiveInteger(value.maxOpenRequestsPerUser) ||
    !isNonNegativeInteger(value.openRequestCount) ||
    typeof value.canRequestStudio !== "boolean"
  ) {
    return null;
  }
  return {
    mode: value.mode,
    maxOwnedStudiosPerUser: value.maxOwnedStudiosPerUser,
    ownedStudioCount: value.ownedStudioCount,
    canCreateStudio: value.canCreateStudio,
    maxOpenRequestsPerUser: value.maxOpenRequestsPerUser,
    openRequestCount: value.openRequestCount,
    canRequestStudio: value.canRequestStudio,
  };
}

function extractProblemDetail(body: unknown): string | null {
  if (
    typeof body === "object" &&
    body !== null &&
    "detail" in body &&
    typeof body.detail === "string" &&
    isNonBlankString(body.detail)
  ) {
    return body.detail.trim();
  }
  return null;
}

export function parseAuthSessionPayload(
  httpStatus: number,
  ok: boolean,
  body: unknown,
): AuthSessionSnapshot {
  if (
    ok &&
    httpStatus === 200 &&
    typeof body === "object" &&
    body !== null &&
    "authenticated" in body &&
    "googleLoginEnabled" in body &&
    typeof body.authenticated === "boolean" &&
    typeof body.googleLoginEnabled === "boolean"
  ) {
    if (!body.authenticated) {
      const unauthenticated: UnauthenticatedSessionResponse = {
        authenticated: false,
        googleLoginEnabled: body.googleLoginEnabled,
      };
      return {
        ...unauthenticated,
        httpStatus,
        errorDetail: null,
      };
    }
    if ("user" in body && "studioRegistration" in body) {
      const user = parseAuthenticatedUser(body.user);
      const studioRegistration = parseStudioRegistrationPolicy(body.studioRegistration);
      if (user !== null && studioRegistration !== null) {
        const authenticated: AuthenticatedSessionResponse = {
          authenticated: true,
          googleLoginEnabled: body.googleLoginEnabled,
          user,
          studioRegistration,
        };
        return {
          ...authenticated,
          httpStatus,
          errorDetail: null,
        };
      }
    }
  }

  return {
    authenticated: false,
    googleLoginEnabled: false,
    httpStatus,
    errorDetail: UNEXPECTED_SESSION_ERROR,
  };
}

export async function fetchAuthSession(
  fetchImpl: typeof fetch = globalThis.fetch,
  signal?: AbortSignal,
): Promise<AuthSessionSnapshot> {
  const init: RequestInit = {
    cache: "no-store",
    credentials: "same-origin",
    headers: {
      Accept: "application/json",
    },
    ...(signal !== undefined ? { signal } : {}),
  };

  let response: Response;
  try {
    response = await fetchImpl("/api/auth/session", init);
  } catch {
    return {
      authenticated: false,
      googleLoginEnabled: false,
      httpStatus: null,
      errorDetail: UNREACHABLE_SESSION_ERROR,
    };
  }

  try {
    const payload: unknown = await response.json();
    return parseAuthSessionPayload(response.status, response.ok, payload);
  } catch {
    return {
      authenticated: false,
      googleLoginEnabled: false,
      httpStatus: response.status,
      errorDetail: UNEXPECTED_SESSION_ERROR,
    };
  }
}

export async function logoutSession(
  fetchImpl: typeof fetch = globalThis.fetch,
  signal?: AbortSignal,
): Promise<LogoutResult> {
  const init: RequestInit = {
    method: "POST",
    cache: "no-store",
    credentials: "same-origin",
    headers: {
      Accept: "application/json, application/problem+json",
      ...xsrfHeaders(),
    },
    ...(signal !== undefined ? { signal } : {}),
  };

  let response: Response;
  try {
    response = await fetchImpl("/api/auth/logout", init);
  } catch {
    return {
      ok: false,
      httpStatus: null,
      errorDetail: UNREACHABLE_LOGOUT_ERROR,
    };
  }

  if (response.status === 204) {
    return {
      ok: true,
      httpStatus: 204 satisfies LogoutResponseStatus,
      errorDetail: null,
    };
  }

  let detail: string | null = null;
  try {
    detail = extractProblemDetail(await response.json());
  } catch {
    detail = null;
  }

  return {
    ok: false,
    httpStatus: response.status,
    errorDetail: detail ?? DEFAULT_LOGOUT_ERROR,
  };
}
