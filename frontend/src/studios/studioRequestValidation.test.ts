import { describe, expect, it } from "vitest";
import {
  buildCreateStudioRequestPayload,
  buildRejectStudioRequestPayload,
  STUDIO_PRIVATE_REJECTION_REASON_MAX_LENGTH,
  STUDIO_REQUEST_NOTE_MAX_LENGTH,
  STUDIO_SHARED_REJECTION_REASON_MAX_LENGTH,
  validatePrivateRejectionReason,
  validateSharedRejectionReason,
  validateStudioRequestNote,
} from "./studioRequestValidation.ts";

describe("studioRequestValidation", () => {
  it("validates multiline bounds, control characters, and LF payload normalization", () => {
    expect(validateStudioRequestNote("")).toBeNull();
    expect(validateStudioRequestNote("Line 1\r\nLine 2")).toBeNull();
    expect(validateStudioRequestNote("Bad\tTab")).toContain("control characters");
    expect(validateStudioRequestNote("a".repeat(STUDIO_REQUEST_NOTE_MAX_LENGTH + 1))).toContain(
      "1000",
    );

    expect(validateSharedRejectionReason("Valid\nReason")).toBeNull();
    expect(validateSharedRejectionReason("Bad\u0000Null")).toContain("control characters");
    expect(
      validateSharedRejectionReason("a".repeat(STUDIO_SHARED_REJECTION_REASON_MAX_LENGTH + 1)),
    ).toContain("500");

    expect(validatePrivateRejectionReason("Internal\nNote")).toBeNull();
    expect(validatePrivateRejectionReason("Bad\u202eBidi")).toContain("control characters");
    expect(
      validatePrivateRejectionReason("a".repeat(STUDIO_PRIVATE_REJECTION_REASON_MAX_LENGTH + 1)),
    ).toContain("1000");

    expect(
      buildCreateStudioRequestPayload(
        "  Emerald Troupe  ",
        "emerald-troupe",
        "  Line 1\r\nLine 2  ",
        "  Admin note\rLine 2  ",
      ),
    ).toEqual({
      displayName: "Emerald Troupe",
      alias: "emerald-troupe",
      description: "Line 1\nLine 2",
      requestNote: "Admin note\nLine 2",
    });
    expect(buildCreateStudioRequestPayload("Emerald", "emerald", "   ", "")).toEqual({
      displayName: "Emerald",
      alias: "emerald",
    });

    expect(buildRejectStudioRequestPayload("  Shared\r\nfeedback ", "   ")).toEqual({
      sharedReason: "Shared\nfeedback",
    });
    expect(buildRejectStudioRequestPayload("", "  Private\rnote ")).toEqual({
      privateReason: "Private\nnote",
    });
    expect(buildRejectStudioRequestPayload(" ", " ")).toEqual({});
  });
});
