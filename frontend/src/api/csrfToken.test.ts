import { afterEach, describe, expect, it, vi } from "vitest";
import { readXsrfToken, XSRF_HEADER_NAME, xsrfHeaders } from "./csrfToken.ts";

afterEach(() => {
  vi.restoreAllMocks();
});

describe("readXsrfToken and xsrfHeaders", () => {
  it("returns null and empty headers when XSRF-TOKEN cookie is absent, blank, or malformed percent-encoding", () => {
    expect(readXsrfToken("")).toBeNull();
    expect(readXsrfToken("   ")).toBeNull();
    expect(readXsrfToken("theme=dark; malformed; =value")).toBeNull();
    expect(readXsrfToken("XSRF-TOKEN=")).toBeNull();
    expect(readXsrfToken("XSRF-TOKEN=%20%20")).toBeNull();
    expect(readXsrfToken("XSRF-TOKEN=%E0%A4%A")).toBeNull();
    expect(readXsrfToken("XSRF-TOKEN=bad%ZZtoken")).toBeNull();
    expect(xsrfHeaders("")).toEqual({});
    expect(xsrfHeaders("XSRF-TOKEN=%E0%A4%A")).toEqual({});
  });

  it("extracts and URL-decodes XSRF-TOKEN from cookie headers and document.cookie", () => {
    expect(readXsrfToken("theme=dark; XSRF-TOKEN=abc%2B123%3D; other=1")).toBe("abc+123=");
    expect(xsrfHeaders("XSRF-TOKEN=token-42")).toEqual({
      [XSRF_HEADER_NAME]: "token-42",
    });

    vi.spyOn(document, "cookie", "get").mockReturnValue("XSRF-TOKEN=live-csrf-token%2F1");
    expect(readXsrfToken()).toBe("live-csrf-token/1");
    expect(xsrfHeaders()).toEqual({
      [XSRF_HEADER_NAME]: "live-csrf-token/1",
    });
  });
});
