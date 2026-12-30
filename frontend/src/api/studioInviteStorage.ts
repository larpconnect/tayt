export const PENDING_STUDIO_INVITE_STORAGE_KEY = "tayt.pendingStudioInviteToken";
export const STUDIO_INVITE_TOKEN_PATTERN = /^[A-Za-z0-9_-]{43}$/;

const INVITE_PARAM_KEY = "invite";
const INVITE_PARAM_PREFIX = "invite=";

export interface InviteStorageLike {
  getItem(key: string): string | null;
  setItem(key: string, value: string): void;
  removeItem(key: string): void;
}

export interface InviteLocationLike {
  readonly pathname: string;
  readonly search: string;
  readonly hash: string;
}

export interface InviteHistoryLike {
  replaceState(data: unknown, unused: string, url?: string | URL | null): void;
}

export interface InviteWindowLike {
  readonly location: InviteLocationLike;
  readonly history: InviteHistoryLike;
  readonly sessionStorage?: InviteStorageLike | null;
}

export type ParsedStudioInviteFragment =
  | { readonly kind: "none" }
  | { readonly kind: "valid"; readonly token: string; readonly persisted?: boolean }
  | { readonly kind: "malformed" };

export type CapturedStudioInviteFragment =
  | { readonly kind: "none" }
  | { readonly kind: "valid"; readonly token: string; readonly persisted: boolean }
  | { readonly kind: "malformed" };

export type PendingStudioInviteBootResult =
  | { readonly kind: "none" }
  | {
      readonly kind: "token";
      readonly token: string;
      readonly source: "fragment" | "storage";
      readonly persisted: boolean;
    }
  | { readonly kind: "malformed" };

export function isValidStudioInviteToken(value: unknown): value is string {
  return typeof value === "string" && STUDIO_INVITE_TOKEN_PATTERN.test(value);
}

export function buildStudioInviteMagicLink(
  inviteToken: string,
  origin: string = window.location.origin,
): string {
  let parsed: URL;
  try {
    parsed = new URL(origin);
  } catch {
    throw new Error("Invalid studio invite link origin: expected an http or https URL origin.");
  }
  if (
    (parsed.protocol !== "http:" && parsed.protocol !== "https:") ||
    parsed.username !== "" ||
    parsed.password !== "" ||
    parsed.pathname !== "/" ||
    parsed.search !== "" ||
    parsed.hash !== ""
  ) {
    throw new Error("Invalid studio invite link origin: expected an http or https URL origin.");
  }
  return `${parsed.origin}/#invite=${inviteToken}`;
}

export function parseStudioInviteHash(hash: string): ParsedStudioInviteFragment {
  const raw = hash.startsWith("#") ? hash.slice(1) : hash;
  if (raw.length === 0) {
    return { kind: "none" };
  }

  let matchedSegment: string | null = null;
  for (const segment of raw.split("&")) {
    if (segment === INVITE_PARAM_KEY || segment.startsWith(INVITE_PARAM_PREFIX)) {
      if (matchedSegment !== null) {
        return { kind: "malformed" };
      }
      matchedSegment = segment;
    }
  }

  if (matchedSegment === null) {
    return { kind: "none" };
  }
  if (!matchedSegment.startsWith(INVITE_PARAM_PREFIX)) {
    return { kind: "malformed" };
  }

  const rawValue = matchedSegment.slice(INVITE_PARAM_PREFIX.length);
  return isValidStudioInviteToken(rawValue)
    ? { kind: "valid", token: rawValue }
    : { kind: "malformed" };
}

function resolveStorage(storage?: InviteStorageLike | null): InviteStorageLike | null {
  if (storage !== undefined) {
    return storage;
  }
  try {
    return window.sessionStorage;
  } catch {
    return null;
  }
}

export function readPendingStudioInviteToken(storage?: InviteStorageLike | null): string | null {
  const target = resolveStorage(storage);
  if (target === null) {
    return null;
  }
  try {
    const stored = target.getItem(PENDING_STUDIO_INVITE_STORAGE_KEY);
    if (isValidStudioInviteToken(stored)) {
      return stored;
    }
    if (stored !== null) {
      target.removeItem(PENDING_STUDIO_INVITE_STORAGE_KEY);
    }
    return null;
  } catch {
    return null;
  }
}

export function writePendingStudioInviteToken(
  token: string,
  storage?: InviteStorageLike | null,
): boolean {
  if (!isValidStudioInviteToken(token)) {
    return false;
  }
  const target = resolveStorage(storage);
  if (target === null) {
    return false;
  }
  try {
    target.setItem(PENDING_STUDIO_INVITE_STORAGE_KEY, token);
    return true;
  } catch {
    clearPendingStudioInviteToken(target);
    return false;
  }
}

export function clearPendingStudioInviteToken(storage?: InviteStorageLike | null): void {
  const target = resolveStorage(storage);
  if (target === null) {
    return;
  }
  try {
    target.removeItem(PENDING_STUDIO_INVITE_STORAGE_KEY);
  } catch {
    // Ignore storage removal failures in restricted environments.
  }
}

function scrubLocationHash(location: InviteLocationLike, history: InviteHistoryLike): void {
  const cleanUrl = `${location.pathname}${location.search}`;
  try {
    history.replaceState(null, "", cleanUrl);
  } catch {
    // Ignore history replacement failures in restricted environments.
  }
}

function readWindowStorage(env: InviteWindowLike): InviteStorageLike | null {
  try {
    return env.sessionStorage ?? null;
  } catch {
    return null;
  }
}

export function capturePendingStudioInviteFromHash(
  env: InviteWindowLike = window,
): CapturedStudioInviteFragment {
  const parsed = parseStudioInviteHash(env.location.hash);
  if (parsed.kind === "none") {
    return parsed;
  }

  const storage = readWindowStorage(env);
  if (parsed.kind === "valid") {
    const persisted = writePendingStudioInviteToken(parsed.token, storage);
    scrubLocationHash(env.location, env.history);
    return { kind: "valid", token: parsed.token, persisted };
  }

  clearPendingStudioInviteToken(storage);
  scrubLocationHash(env.location, env.history);
  return parsed;
}

export function capturePendingStudioInviteOnBoot(
  env: InviteWindowLike = window,
): PendingStudioInviteBootResult {
  const fromHash = capturePendingStudioInviteFromHash(env);
  if (fromHash.kind === "valid") {
    return {
      kind: "token",
      token: fromHash.token,
      source: "fragment",
      persisted: fromHash.persisted,
    };
  }
  if (fromHash.kind === "malformed") {
    return { kind: "malformed" };
  }

  const stored = readPendingStudioInviteToken(readWindowStorage(env));
  return stored !== null
    ? { kind: "token", token: stored, source: "storage", persisted: true }
    : { kind: "none" };
}
