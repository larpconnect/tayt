import { describe, expect, it } from "vitest";
import {
  deriveStudioAliasFromDisplayName,
  RESERVED_STUDIO_ALIASES,
  STUDIO_ALIAS_MAX_LENGTH,
  validateStudioAlias,
} from "./studioAlias.ts";

describe("deriveStudioAliasFromDisplayName", () => {
  it("normalizes diacritics, casing, and punctuation to lowercase kebab-case", () => {
    expect(deriveStudioAliasFromDisplayName("Emerald Troupe")).toBe("emerald-troupe");
    expect(deriveStudioAliasFromDisplayName("Café Noël — Larp Collective!")).toBe(
      "cafe-noel-larp-collective",
    );
    expect(deriveStudioAliasFromDisplayName("  Raven   &  Crow__Studios  ")).toBe(
      "raven-crow-studios",
    );
  });

  it("strips leading digits and non-letter prefixes and trailing hyphens", () => {
    expect(deriveStudioAliasFromDisplayName("1st Guild of Shadows")).toBe("st-guild-of-shadows");
    expect(deriveStudioAliasFromDisplayName("2026 -- 99 Alpha Team---")).toBe("alpha-team");
    expect(deriveStudioAliasFromDisplayName("1234567890!!!")).toBe("");
    expect(deriveStudioAliasFromDisplayName("   ")).toBe("");
  });

  it("truncates cleanly to <= 63 characters without leaving a trailing hyphen", () => {
    const boundaryName = `${"a".repeat(62)} beta`;
    const derivedBoundary = deriveStudioAliasFromDisplayName(boundaryName);
    expect(derivedBoundary.length).toBe(62);
    expect(derivedBoundary.endsWith("-")).toBe(false);
    expect(validateStudioAlias(derivedBoundary)).toBeNull();

    const longWord = "a".repeat(80);
    const derivedLong = deriveStudioAliasFromDisplayName(longWord);
    expect(derivedLong.length).toBe(STUDIO_ALIAS_MAX_LENGTH);
    expect(validateStudioAlias(derivedLong)).toBeNull();
  });
});

describe("validateStudioAlias", () => {
  it("accepts valid 3..63 character lowercase [a-z]-leading kebab-case aliases", () => {
    const validAliases = [
      "abc",
      "emerald-troupe",
      "studio-2026",
      "a1b2c3",
      "a".repeat(STUDIO_ALIAS_MAX_LENGTH),
      // 32-character lowercase alphanumeric containing non-hex characters is not a UUID
      "g".repeat(32),
      // 36-character kebab string containing non-hex characters is not a UUID
      "g1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d",
    ];
    for (const alias of validAliases) {
      expect(validateStudioAlias(alias)).toBeNull();
    }
  });

  it("rejects empty, too-short, and too-long aliases", () => {
    expect(validateStudioAlias("")).toBe("Studio alias is required.");
    expect(validateStudioAlias("ab")).toBe("Studio alias must be between 3 and 63 characters.");
    expect(validateStudioAlias("a".repeat(64))).toBe(
      "Studio alias must be between 3 and 63 characters.",
    );
  });

  it("rejects leading digits, leading hyphens, uppercase, and malformed kebab syntax", () => {
    expect(validateStudioAlias("1st-guild")).toBe(
      "Studio alias must start with a lowercase letter (a-z).",
    );
    expect(validateStudioAlias("-emerald")).toBe(
      "Studio alias must start with a lowercase letter (a-z).",
    );
    expect(validateStudioAlias("Emerald")).toBe(
      "Studio alias must start with a lowercase letter (a-z).",
    );

    const malformed = ["emerald--troupe", "emerald-", "emerald_troupe", "emeraldTroupe", "em er"];
    for (const alias of malformed) {
      expect(validateStudioAlias(alias)).toBe(
        "Studio alias must use lowercase letters, digits, and single hyphens between words.",
      );
    }
  });

  it("rejects all 16 reserved route tokens", () => {
    const expectedReserved = [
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
    ];
    expect(RESERVED_STUDIO_ALIASES.size).toBe(16);
    for (const token of expectedReserved) {
      expect(validateStudioAlias(token)).toBe("This studio alias is reserved and cannot be used.");
    }
  });

  it("rejects leading-[a-f] 8-4-4-4-12 and 32-character compact lowercase hex UUID shapes", () => {
    const uuidShapes = [
      "a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d",
      "f0000000-0000-7000-8000-000000000001",
      "abcdef0123456789abcdef0123456789",
      "fedcba9876543210fedcba9876543210",
    ];
    for (const candidate of uuidShapes) {
      expect(validateStudioAlias(candidate)).toBe("Studio alias cannot resemble a UUID.");
    }
  });
});
