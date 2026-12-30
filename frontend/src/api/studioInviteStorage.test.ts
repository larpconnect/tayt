import { afterEach, describe, expect, it, vi } from "vitest";
import {
  buildStudioInviteMagicLink,
  capturePendingStudioInviteFromHash,
  capturePendingStudioInviteOnBoot,
  clearPendingStudioInviteToken,
  type InviteStorageLike,
  type InviteWindowLike,
  isValidStudioInviteToken,
  PENDING_STUDIO_INVITE_STORAGE_KEY,
  parseStudioInviteHash,
  readPendingStudioInviteToken,
  writePendingStudioInviteToken,
} from "./studioInviteStorage.ts";

const VALID_TOKEN = "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789-_AbCdE";
const SECOND_VALID_TOKEN = "ZyXwVuTsRqPoNmLkJiHgFeDcBa9876543210_-ZyXwV";

afterEach(() => {
  vi.restoreAllMocks();
  window.sessionStorage.clear();
  window.history.replaceState(null, "", "/");
});

describe("isValidStudioInviteToken & buildStudioInviteMagicLink", () => {
  it("validates 43-char Base64URL tokens strictly", () => {
    expect(isValidStudioInviteToken(VALID_TOKEN)).toBe(true);
    expect(isValidStudioInviteToken(SECOND_VALID_TOKEN)).toBe(true);
    expect(isValidStudioInviteToken("")).toBe(false);
    expect(isValidStudioInviteToken(VALID_TOKEN.slice(0, 42))).toBe(false);
    expect(isValidStudioInviteToken(`${VALID_TOKEN}a`)).toBe(false);
    expect(isValidStudioInviteToken(`${VALID_TOKEN.slice(0, 42)}+`)).toBe(false);
    expect(isValidStudioInviteToken(`${VALID_TOKEN.slice(0, 42)}/`)).toBe(false);
    expect(isValidStudioInviteToken(`${VALID_TOKEN.slice(0, 42)}=`)).toBe(false);
    expect(isValidStudioInviteToken(null)).toBe(false);
    expect(isValidStudioInviteToken(123)).toBe(false);
  });

  it("builds <origin>/#invite=<token> with default window origin and trailing-slash normalization", () => {
    expect(buildStudioInviteMagicLink(VALID_TOKEN)).toBe(
      `${window.location.origin}/#invite=${VALID_TOKEN}`,
    );
    expect(buildStudioInviteMagicLink(VALID_TOKEN, "http://haproxy:8080")).toBe(
      `http://haproxy:8080/#invite=${VALID_TOKEN}`,
    );
    expect(buildStudioInviteMagicLink(VALID_TOKEN, "https://skein.example.org/")).toBe(
      `https://skein.example.org/#invite=${VALID_TOKEN}`,
    );
  });

  it("rejects non-http(s), malformed, opaque, credentialed, or non-origin URLs", () => {
    const invalidOrigins = [
      "",
      "not-a-url",
      "null",
      "javascript:alert(1)",
      "data:text/html,hi",
      "file:///etc/passwd",
      "ftp://skein.example.org",
      "https://user@skein.example.org",
      "https://:pass@skein.example.org",
      "https://skein.example.org/subpath",
      "https://skein.example.org/?foo=bar",
      "https://skein.example.org/#existing",
    ];
    for (const invalidOrigin of invalidOrigins) {
      expect(() => buildStudioInviteMagicLink(VALID_TOKEN, invalidOrigin)).toThrow(
        "Invalid studio invite link origin",
      );
    }
  });
});

describe("parseStudioInviteHash", () => {
  it("returns none for empty or non-invite fragments", () => {
    for (const hash of ["", "#", "#section", "#foo=bar", "#invite-other=abc", "section"]) {
      expect(parseStudioInviteHash(hash)).toEqual({ kind: "none" });
    }
  });

  it("extracts valid 43-char Base64URL invite tokens including alongside other params", () => {
    expect(parseStudioInviteHash(`#invite=${VALID_TOKEN}`)).toEqual({
      kind: "valid",
      token: VALID_TOKEN,
    });
    expect(parseStudioInviteHash(`invite=${VALID_TOKEN}`)).toEqual({
      kind: "valid",
      token: VALID_TOKEN,
    });
    expect(parseStudioInviteHash(`#foo=1&invite=${VALID_TOKEN}&bar=2`)).toEqual({
      kind: "valid",
      token: VALID_TOKEN,
    });
  });

  it("returns malformed for bare #invite, empty, invalid-character, percent-encoded, or duplicate invite params", () => {
    const malformedCases = [
      "#invite",
      "#invite=",
      "#invite=bad!token",
      `#invite=${VALID_TOKEN.slice(0, 42)}`,
      `#invite=${VALID_TOKEN}x`,
      `#invite=${VALID_TOKEN.slice(0, 40)}%2D`,
      `#invite=${VALID_TOKEN}&invite=${SECOND_VALID_TOKEN}`,
      "#invite=bad&foo=1",
      "#foo=1&invite",
    ];
    for (const hash of malformedCases) {
      expect(parseStudioInviteHash(hash)).toEqual({ kind: "malformed" });
    }
  });
});

describe("sessionStorage helpers", () => {
  it("reads, writes, clears, and auto-cleans corrupted stored tokens using default and explicit storage", () => {
    expect(readPendingStudioInviteToken()).toBeNull();
    expect(writePendingStudioInviteToken("short-invalid")).toBe(false);
    expect(window.sessionStorage.getItem(PENDING_STUDIO_INVITE_STORAGE_KEY)).toBeNull();

    expect(writePendingStudioInviteToken(VALID_TOKEN)).toBe(true);
    expect(readPendingStudioInviteToken()).toBe(VALID_TOKEN);

    clearPendingStudioInviteToken();
    expect(readPendingStudioInviteToken()).toBeNull();

    window.sessionStorage.setItem(PENDING_STUDIO_INVITE_STORAGE_KEY, "corrupted-value!");
    expect(readPendingStudioInviteToken()).toBeNull();
    expect(window.sessionStorage.getItem(PENDING_STUDIO_INVITE_STORAGE_KEY)).toBeNull();
  });

  it("handles null storage, throwing Storage methods, and throwing window.sessionStorage getter gracefully", () => {
    expect(readPendingStudioInviteToken(null)).toBeNull();
    expect(writePendingStudioInviteToken(VALID_TOKEN, null)).toBe(false);
    clearPendingStudioInviteToken(null);

    const throwingStorage: InviteStorageLike = {
      getItem: () => {
        throw new Error("SecurityError");
      },
      setItem: () => {
        throw new Error("QuotaExceededError");
      },
      removeItem: () => {
        throw new Error("SecurityError");
      },
    };
    expect(readPendingStudioInviteToken(throwingStorage)).toBeNull();
    expect(writePendingStudioInviteToken(VALID_TOKEN, throwingStorage)).toBe(false);
    expect(() => clearPendingStudioInviteToken(throwingStorage)).not.toThrow();

    const storageSpy = vi.spyOn(window, "sessionStorage", "get").mockImplementation(() => {
      throw new Error("Storage blocked");
    });
    try {
      expect(readPendingStudioInviteToken()).toBeNull();
      expect(writePendingStudioInviteToken(VALID_TOKEN)).toBe(false);
      expect(() => clearPendingStudioInviteToken()).not.toThrow();
    } finally {
      storageSpy.mockRestore();
    }
  });
});

describe("capturePendingStudioInviteOnBoot", () => {
  it("captures valid #invite fragment into sessionStorage and scrubs URL while preserving pathname and search", () => {
    window.history.replaceState(null, "", `/?utm=1#invite=${VALID_TOKEN}`);

    const result = capturePendingStudioInviteOnBoot();

    expect(result).toEqual({
      kind: "token",
      token: VALID_TOKEN,
      source: "fragment",
      persisted: true,
    });
    expect(window.location.hash).toBe("");
    expect(window.location.search).toBe("?utm=1");
    expect(window.sessionStorage.getItem(PENDING_STUDIO_INVITE_STORAGE_KEY)).toBe(VALID_TOKEN);
  });

  it("propagates persisted: true and persisted: false from capturePendingStudioInviteFromHash while scrubbing", () => {
    const entries = new Map<string, string>();
    const workingStorage: InviteStorageLike = {
      getItem: (key) => entries.get(key) ?? null,
      setItem: (key, value) => {
        entries.set(key, value);
      },
      removeItem: (key) => {
        entries.delete(key);
      },
    };
    const replaceWorking = vi.fn();
    expect(
      capturePendingStudioInviteFromHash({
        location: { pathname: "/", search: "", hash: `#invite=${VALID_TOKEN}` },
        history: { replaceState: replaceWorking },
        sessionStorage: workingStorage,
      }),
    ).toEqual({ kind: "valid", token: VALID_TOKEN, persisted: true });
    expect(replaceWorking).toHaveBeenCalledWith(null, "", "/");

    const replaceFailing = vi.fn();
    expect(
      capturePendingStudioInviteFromHash({
        location: { pathname: "/", search: "?s=1", hash: `#invite=${SECOND_VALID_TOKEN}` },
        history: { replaceState: replaceFailing },
        sessionStorage: null,
      }),
    ).toEqual({ kind: "valid", token: SECOND_VALID_TOKEN, persisted: false });
    expect(replaceFailing).toHaveBeenCalledWith(null, "", "/?s=1");
  });

  it("scrubs malformed #invite fragment and clears any stale stored token", () => {
    window.sessionStorage.setItem(PENDING_STUDIO_INVITE_STORAGE_KEY, VALID_TOKEN);
    window.history.replaceState(null, "", "/?ref=2#invite=bad!token");

    const result = capturePendingStudioInviteOnBoot();

    expect(result).toEqual({ kind: "malformed" });
    expect(window.location.hash).toBe("");
    expect(window.location.search).toBe("?ref=2");
    expect(window.sessionStorage.getItem(PENDING_STUDIO_INVITE_STORAGE_KEY)).toBeNull();
  });

  it("leaves non-invite hashes untouched and reads existing valid token from sessionStorage", () => {
    const replaceSpy = vi.spyOn(window.history, "replaceState");
    window.history.replaceState(null, "", "/#section");
    replaceSpy.mockClear();

    expect(capturePendingStudioInviteOnBoot()).toEqual({ kind: "none" });
    expect(replaceSpy).not.toHaveBeenCalled();
    expect(window.location.hash).toBe("#section");

    window.sessionStorage.setItem(PENDING_STUDIO_INVITE_STORAGE_KEY, VALID_TOKEN);
    expect(capturePendingStudioInviteOnBoot()).toEqual({
      kind: "token",
      token: VALID_TOKEN,
      source: "storage",
      persisted: true,
    });
    expect(replaceSpy).not.toHaveBeenCalled();
  });

  it("survives throwing history.replaceState and missing/throwing env.sessionStorage with persisted: false", () => {
    const throwingEnv: InviteWindowLike = {
      location: { pathname: "/", search: "?x=1", hash: `#invite=${VALID_TOKEN}` },
      history: {
        replaceState: () => {
          throw new Error("History blocked");
        },
      },
      get sessionStorage(): InviteStorageLike | null {
        throw new Error("Storage blocked");
      },
    };
    expect(capturePendingStudioInviteOnBoot(throwingEnv)).toEqual({
      kind: "token",
      token: VALID_TOKEN,
      source: "fragment",
      persisted: false,
    });

    const missingStorageEnv: InviteWindowLike = {
      location: { pathname: "/", search: "", hash: "" },
      history: { replaceState: vi.fn() },
    };
    expect(capturePendingStudioInviteOnBoot(missingStorageEnv)).toEqual({ kind: "none" });
  });

  it("clears stale prior stored invite token and returns persisted: false when setItem throws QuotaExceededError", () => {
    const entries = new Map<string, string>([[PENDING_STUDIO_INVITE_STORAGE_KEY, VALID_TOKEN]]);
    const quotaStorage: InviteStorageLike = {
      getItem: (key) => entries.get(key) ?? null,
      setItem: () => {
        throw new DOMException("Storage quota exceeded", "QuotaExceededError");
      },
      removeItem: (key) => {
        entries.delete(key);
      },
    };
    const replaceState = vi.fn();
    const env: InviteWindowLike = {
      location: { pathname: "/", search: "", hash: `#invite=${SECOND_VALID_TOKEN}` },
      history: { replaceState },
      sessionStorage: quotaStorage,
    };

    const result = capturePendingStudioInviteOnBoot(env);

    expect(result).toEqual({
      kind: "token",
      token: SECOND_VALID_TOKEN,
      source: "fragment",
      persisted: false,
    });
    expect(replaceState).toHaveBeenCalledWith(null, "", "/");
    expect(quotaStorage.getItem(PENDING_STUDIO_INVITE_STORAGE_KEY)).toBeNull();
  });
});
