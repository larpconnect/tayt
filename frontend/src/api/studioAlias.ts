export const STUDIO_ALIAS_MIN_LENGTH = 3;
export const STUDIO_ALIAS_MAX_LENGTH = 63;

export const RESERVED_STUDIO_ALIASES: ReadonlySet<string> = new Set([
  "admin",
  "api",
  "auth",
  "healthz",
  "login",
  "logout",
  "me",
  "new",
  "pronoun-presets",
  "pronounpresets",
  "session",
  "studio-invites",
  "studio-requests",
  "studios",
  "users",
  "well-known",
]);

const STUDIO_ALIAS_PATTERN = /^[a-z][a-z0-9]*(?:-[a-z0-9]+)*$/;
const HYPHENATED_UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const COMPACT_UUID_PATTERN = /^[0-9a-f]{32}$/;

/**
 * Derives a candidate lowercase `[a-z]`-leading kebab-case Studio alias from a display name.
 * Strips diacritics, collapses non-alphanumerics to `-`, removes leading non-`[a-z]` characters
 * and trailing hyphens, and truncates safely to `<= 63` characters without a trailing hyphen.
 */
export function deriveStudioAliasFromDisplayName(displayName: string): string {
  const normalized = displayName
    .normalize("NFKD")
    .replace(/[\u0300-\u036f]/g, "")
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, "-")
    .replace(/^[^a-z]+/, "")
    .replace(/-+$/, "");

  return normalized.slice(0, STUDIO_ALIAS_MAX_LENGTH).replace(/-+$/, "");
}

/**
 * Validates a Studio alias against ADR-0017 and OpenAPI 3.1 invariants:
 * length 3..63, leading `[a-z]`, kebab-case, non-reserved, and non-UUID shape.
 */
export function validateStudioAlias(alias: string): string | null {
  if (alias.length === 0) {
    return "Studio alias is required.";
  }
  if (RESERVED_STUDIO_ALIASES.has(alias)) {
    return "This studio alias is reserved and cannot be used.";
  }
  if (alias.length < STUDIO_ALIAS_MIN_LENGTH || alias.length > STUDIO_ALIAS_MAX_LENGTH) {
    return `Studio alias must be between ${STUDIO_ALIAS_MIN_LENGTH} and ${STUDIO_ALIAS_MAX_LENGTH} characters.`;
  }
  if (!/^[a-z]/.test(alias)) {
    return "Studio alias must start with a lowercase letter (a-z).";
  }
  if (!STUDIO_ALIAS_PATTERN.test(alias)) {
    return "Studio alias must use lowercase letters, digits, and single hyphens between words.";
  }
  if (HYPHENATED_UUID_PATTERN.test(alias) || COMPACT_UUID_PATTERN.test(alias)) {
    return "Studio alias cannot resemble a UUID.";
  }
  return null;
}
