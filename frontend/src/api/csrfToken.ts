export const XSRF_COOKIE_NAME = "XSRF-TOKEN";
export const XSRF_HEADER_NAME = "X-XSRF-TOKEN";

export function readXsrfToken(
  cookieHeader: string = typeof document !== "undefined" ? document.cookie : "",
): string | null {
  if (cookieHeader.trim().length === 0) {
    return null;
  }
  for (const rawPair of cookieHeader.split(";")) {
    const trimmed = rawPair.trim();
    const equalsIndex = trimmed.indexOf("=");
    if (equalsIndex <= 0) {
      continue;
    }
    const name = trimmed.slice(0, equalsIndex).trim();
    if (name !== XSRF_COOKIE_NAME) {
      continue;
    }
    const rawValue = trimmed.slice(equalsIndex + 1).trim();
    if (rawValue.length === 0) {
      return null;
    }
    try {
      const decoded = decodeURIComponent(rawValue).trim();
      return decoded.length > 0 ? decoded : null;
    } catch {
      return rawValue;
    }
  }
  return null;
}

export function xsrfHeaders(cookieHeader?: string): Record<string, string> {
  const token = readXsrfToken(cookieHeader);
  return token !== null ? { [XSRF_HEADER_NAME]: token } : {};
}
