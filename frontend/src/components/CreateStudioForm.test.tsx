import { render } from "@solidjs/web";
import { fireEvent, getByTestId, queryByTestId, waitFor } from "@testing-library/dom";
import { flush } from "solid-js";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { CreateStudioRequest, Studio } from "../api/studioClient.ts";
import type { CreateStudioActionOutcome } from "../state/studioSessionActions.ts";
import {
  buildCreateStudioRequest,
  containsControlChar,
  CreateStudioForm,
  validateStudioDescription,
  validateStudioDisplayName,
  validateStudioOwnerEmail,
} from "./CreateStudioForm.tsx";

const disposers: Array<() => void> = [];

const SAMPLE_STUDIO: Studio = {
  name: "studios/550e8400-e29b-41d4-a716-446655440010",
  alias: "emerald-troupe",
  displayName: "Emerald Troupe",
  description: "Pacific Northwest parlour larps.\nMonthly one-shots.",
  viewerIsStudioAdmin: true,
  createTime: "2026-12-28T18:00:00Z",
  updateTime: "2026-12-28T18:00:00Z",
};

function mountForm(options?: {
  readonly isInstanceAdmin?: boolean;
  readonly inviteToken?: string | null;
  readonly disabled?: boolean;
  readonly onCancel?: () => void;
  readonly onCreated?: (
    studio: Studio,
    delegatedOwnerEmail: string | null,
    refreshWarning: string | null,
  ) => void;
  readonly onCreateStudio?: (payload: CreateStudioRequest) => Promise<CreateStudioActionOutcome>;
}): { container: HTMLDivElement; unmount: () => void } {
  const container = document.createElement("div");
  document.body.appendChild(container);
  let disposed = false;
  const dispose = render(
    () => (
      <CreateStudioForm
        isInstanceAdmin={options?.isInstanceAdmin ?? false}
        inviteToken={options?.inviteToken ?? null}
        disabled={options?.disabled ?? false}
        onCancel={options?.onCancel ?? (() => {})}
        onCreated={options?.onCreated ?? (() => {})}
        onCreateStudio={
          options?.onCreateStudio ??
          (async () => ({
            ok: true,
            studio: SAMPLE_STUDIO,
            errorDetail: null,
          }))
        }
      />
    ),
    container,
  );
  const unmount = () => {
    if (!disposed) {
      disposed = true;
      dispose();
      container.remove();
    }
  };
  disposers.push(unmount);
  return { container, unmount };
}

afterEach(() => {
  while (disposers.length > 0) {
    disposers.pop()?.();
  }
});

describe("CreateStudioForm pure validators and payload builder", () => {
  it("aligns containsControlChar with ControlCharacters.java for C0, DEL, C1, bidi, and line/paragraph separators", () => {
    const disallowedCodePoints = [
      0x0000, 0x0009, 0x000a, 0x000d, 0x001f, 0x007f, 0x0080, 0x0085, 0x009f, 0x061c, 0x200e,
      0x200f, 0x2028, 0x2029, 0x202a, 0x202e, 0x2066, 0x2069,
    ];
    for (const codePoint of disallowedCodePoints) {
      const char = String.fromCharCode(codePoint);
      expect(containsControlChar(`prefix${char}suffix`)).toBe(true);
      const expectedMultiline = codePoint !== 0x000a && codePoint !== 0x000d;
      expect(containsControlChar(`line1\n${char}line2`, true)).toBe(expectedMultiline);
    }

    const allowedAdjacentCodePoints = [
      0x0020, 0x007e, 0x00a0, 0x061b, 0x061d, 0x200d, 0x2010, 0x2027, 0x202f, 0x2065, 0x206a,
    ];
    for (const codePoint of allowedAdjacentCodePoints) {
      const char = String.fromCharCode(codePoint);
      expect(containsControlChar(`prefix${char}suffix`)).toBe(false);
      expect(containsControlChar(`line1\n${char}line2`, true)).toBe(false);
    }
  });

  it("validates raw displayName control chars before trimming and enforces raw length <= 120", () => {
    expect(validateStudioDisplayName("Emerald Troupe")).toBeNull();
    expect(validateStudioDisplayName("   ")).toBe("Studio display name is required.");
    expect(validateStudioDisplayName("a".repeat(121))).toBe(
      "Studio display name must be 120 characters or fewer.",
    );
    expect(validateStudioDisplayName(`  ${"a".repeat(119)}`)).toBe(
      "Studio display name must be 120 characters or fewer.",
    );

    const controlDisplayNames = [
      "\tEmerald Troupe",
      "Emerald Troupe\n",
      "Line1\nLine2",
      "C1\u0085Control",
      "Bidi\u202eOverride",
      "Isolate\u2066Name",
      "Alm\u061cName",
      "Mark\u200eName",
    ];
    for (const name of controlDisplayNames) {
      expect(validateStudioDisplayName(name)).toBe(
        "Studio display name must be a single line without control characters.",
      );
    }
  });

  it("validates description multiline control chars and length <= 2000", () => {
    expect(validateStudioDescription("")).toBeNull();
    expect(validateStudioDescription("   ")).toBeNull();
    expect(validateStudioDescription("Valid\nmulti-line\r\nwindows\rclassic")).toBeNull();
    expect(validateStudioDescription("a".repeat(2001))).toBe(
      "Studio description must be 2000 characters or fewer.",
    );

    const invalidDescriptions = [
      "\t",
      "\tLeading tab",
      "Embedded\ttab",
      "C1\u0085next-line",
      "Bidi\u202eoverride",
      "Line\u2028separator",
      "Isolate\u2069end",
    ];
    for (const description of invalidDescriptions) {
      expect(validateStudioDescription(description)).toBe(
        "Studio description must not contain disallowed control characters.",
      );
    }
  });

  it("validates ownerEmail including raw leading/trailing control characters", () => {
    expect(validateStudioOwnerEmail("")).toBeNull();
    expect(validateStudioOwnerEmail("director@example.org")).toBeNull();
    const invalidEmails = [
      "no-at-sign",
      "@example.org",
      "a@b@example.org",
      "user@localhost",
      "user@.example.org",
      "user@example.org.",
      "user@example..org",
      "user name@example.org",
      "\tdirector@example.org",
      "director@example.org\n",
      "user\u202e@example.org",
      `${"a".repeat(245)}@example.org`,
    ];
    for (const email of invalidEmails) {
      expect(validateStudioOwnerEmail(email)).toBe("Enter a valid email address.");
    }
  });

  it("builds CreateStudioRequest normalizing line endings and omitting blank/non-admin optional fields", () => {
    expect(
      buildCreateStudioRequest("  Emerald Troupe ", "emerald-troupe", "  ", "admin@ex.org", false),
    ).toEqual({
      displayName: "Emerald Troupe",
      alias: "emerald-troupe",
    });

    expect(
      buildCreateStudioRequest(
        "Raven Collective",
        "raven-collective",
        "  Line 1\r\nLine 2\rLine 3  ",
        "  Director@Example.ORG ",
        true,
      ),
    ).toEqual({
      displayName: "Raven Collective",
      alias: "raven-collective",
      description: "Line 1\nLine 2\nLine 3",
      ownerEmail: "director@example.org",
    });
  });
});

describe("CreateStudioForm behavior, focus management, and unmount cleanup", () => {
  it("moves focus to the first invalid input (aria-invalid=true) on failed submit across all fields", () => {
    const onCreateStudio = vi.fn();
    const { container } = mountForm({ isInstanceAdmin: true, onCreateStudio });

    const displayNameInput = getByTestId(
      container,
      "studio-display-name-input",
    ) as HTMLInputElement;
    const aliasInput = getByTestId(container, "studio-alias-input") as HTMLInputElement;
    const descriptionInput = getByTestId(
      container,
      "studio-description-input",
    ) as HTMLTextAreaElement;
    const ownerEmailInput = getByTestId(container, "studio-owner-email-input") as HTMLInputElement;

    // 1. Empty form -> focuses displayName first
    fireEvent.submit(getByTestId(container, "create-studio-form"));
    flush();
    expect(document.activeElement).toBe(displayNameInput);
    expect(displayNameInput.getAttribute("aria-invalid")).toBe("true");

    // 2. Valid displayName, invalid alias -> focuses alias
    fireEvent.input(displayNameInput, { target: { value: "Emerald Troupe" } });
    fireEvent.input(aliasInput, { target: { value: "admin" } });
    flush();
    fireEvent.submit(getByTestId(container, "create-studio-form"));
    flush();
    expect(document.activeElement).toBe(aliasInput);
    expect(aliasInput.getAttribute("aria-invalid")).toBe("true");

    // 3. Valid alias, invalid description (tab control char) -> focuses description
    fireEvent.input(aliasInput, { target: { value: "emerald-troupe" } });
    fireEvent.input(descriptionInput, { target: { value: "Tab\tdisallowed" } });
    flush();
    fireEvent.submit(getByTestId(container, "create-studio-form"));
    flush();
    expect(document.activeElement).toBe(descriptionInput);
    expect(descriptionInput.getAttribute("aria-invalid")).toBe("true");

    // 4. Valid description, invalid ownerEmail -> focuses ownerEmail
    fireEvent.input(descriptionInput, { target: { value: "Valid description" } });
    fireEvent.input(ownerEmailInput, { target: { value: "not-an-email" } });
    flush();
    fireEvent.submit(getByTestId(container, "create-studio-form"));
    flush();
    expect(document.activeElement).toBe(ownerEmailInput);
    expect(ownerEmailInput.getAttribute("aria-invalid")).toBe("true");

    expect(onCreateStudio).not.toHaveBeenCalled();
  });

  it("supports live auto-slug, manual alias override, ProblemDetail/fallback errors, and self-serve submit", async () => {
    let attempts = 0;
    const onCreated = vi.fn();
    const onCreateStudio = vi.fn<
      (payload: CreateStudioRequest) => Promise<CreateStudioActionOutcome>
    >(async () => {
      attempts += 1;
      if (attempts === 1) {
        return { ok: false, studio: null, errorDetail: "Studio alias is already in use." };
      }
      if (attempts === 2) {
        return { ok: false, studio: null, errorDetail: null };
      }
      return {
        ok: true,
        studio: { ...SAMPLE_STUDIO, displayName: "Emerald Troupe", alias: "custom-troupe" },
        errorDetail: null,
      };
    });

    const { container } = mountForm({ isInstanceAdmin: false, onCreated, onCreateStudio });
    expect(queryByTestId(container, "studio-owner-email-input")).toBeNull();

    const displayNameInput = getByTestId(
      container,
      "studio-display-name-input",
    ) as HTMLInputElement;
    const aliasInput = getByTestId(container, "studio-alias-input") as HTMLInputElement;
    const descriptionInput = getByTestId(
      container,
      "studio-description-input",
    ) as HTMLTextAreaElement;

    fireEvent.submit(getByTestId(container, "create-studio-form"));
    flush();
    expect(getByTestId(container, "studio-display-name-error").textContent).toBe(
      "Studio display name is required.",
    );
    expect(getByTestId(container, "studio-alias-error").textContent).toBe(
      "Studio alias is required.",
    );

    fireEvent.input(displayNameInput, { target: { value: "1st Emerald Troupe!" } });
    flush();
    expect(aliasInput.value).toBe("st-emerald-troupe");
    expect(queryByTestId(container, "studio-display-name-error")).toBeNull();
    expect(queryByTestId(container, "studio-alias-error")).toBeNull();

    fireEvent.input(aliasInput, { target: { value: "a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d" } });
    flush();
    expect(getByTestId(container, "studio-alias-error").textContent).toBe(
      "Studio alias cannot resemble a UUID.",
    );

    fireEvent.input(aliasInput, { target: { value: "custom-troupe" } });
    fireEvent.input(displayNameInput, { target: { value: "Emerald Troupe" } });
    fireEvent.input(descriptionInput, { target: { value: "Monthly parlour larps." } });
    flush();
    expect(aliasInput.value).toBe("custom-troupe");

    fireEvent.submit(getByTestId(container, "create-studio-form"));
    await waitFor(() => {
      expect(getByTestId(container, "create-studio-error").textContent).toBe(
        "Studio alias is already in use.",
      );
    });

    fireEvent.submit(getByTestId(container, "create-studio-form"));
    await waitFor(() => {
      expect(getByTestId(container, "create-studio-error").textContent).toBe(
        "Unable to create studio right now.",
      );
    });

    fireEvent.submit(getByTestId(container, "create-studio-form"));
    await waitFor(() => {
      expect(onCreated).toHaveBeenCalledTimes(1);
    });
    expect(onCreateStudio).toHaveBeenLastCalledWith({
      displayName: "Emerald Troupe",
      alias: "custom-troupe",
      description: "Monthly parlour larps.",
    });
    expect(onCreated).toHaveBeenCalledWith(
      expect.objectContaining({ alias: "custom-troupe" }),
      null,
      null,
    );
  });

  it("ignores duplicate submits while in flight and submits delegated ownerEmail for Instance Admins", async () => {
    let resolveCreate: ((outcome: CreateStudioActionOutcome) => void) | undefined;
    const onCreated = vi.fn();
    const onCreateStudio = vi.fn<
      (payload: CreateStudioRequest) => Promise<CreateStudioActionOutcome>
    >(
      () =>
        new Promise<CreateStudioActionOutcome>((resolve) => {
          resolveCreate = resolve;
        }),
    );

    const { container } = mountForm({ isInstanceAdmin: true, onCreated, onCreateStudio });

    fireEvent.input(getByTestId(container, "studio-display-name-input"), {
      target: { value: "Raven Collective" },
    });
    fireEvent.input(getByTestId(container, "studio-owner-email-input"), {
      target: { value: "Director@Example.ORG" },
    });
    flush();

    fireEvent.submit(getByTestId(container, "create-studio-form"));
    fireEvent.submit(getByTestId(container, "create-studio-form"));
    flush();
    expect(onCreateStudio).toHaveBeenCalledTimes(1);
    expect(getByTestId(container, "submit-create-studio-button").textContent).toBe("Creating...");

    const delegatedStudio: Studio = {
      name: "studios/550e8400-e29b-41d4-a716-446655440012",
      alias: "raven-collective",
      displayName: "Raven Collective",
      viewerIsStudioAdmin: false,
      createTime: "2026-12-28T19:00:00Z",
      updateTime: "2026-12-28T19:00:00Z",
    };
    resolveCreate?.({ ok: true, studio: delegatedStudio, errorDetail: null });

    await waitFor(() => {
      expect(onCreated).toHaveBeenCalledWith(delegatedStudio, "director@example.org", null);
    });
    expect(onCreateStudio).toHaveBeenCalledWith({
      displayName: "Raven Collective",
      alias: "raven-collective",
      ownerEmail: "director@example.org",
    });
  });

  it("hides ownerEmail input and submits inviteToken when redeeming an invite with 409 retry", async () => {
    const validToken = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijk012345";
    let attempts = 0;
    const onCreated = vi.fn();
    const onCreateStudio = vi.fn<
      (payload: CreateStudioRequest) => Promise<CreateStudioActionOutcome>
    >(async () =>
      ++attempts === 1
        ? { ok: false, studio: null, errorDetail: "Studio alias is already in use." }
        : { ok: true, studio: SAMPLE_STUDIO, errorDetail: null },
    );

    const { container } = mountForm({
      isInstanceAdmin: true,
      inviteToken: validToken,
      onCreated,
      onCreateStudio,
    });
    expect(queryByTestId(container, "studio-owner-email-input")).toBeNull();

    fireEvent.input(getByTestId(container, "studio-display-name-input"), {
      target: { value: "Emerald Troupe" },
    });
    flush();
    fireEvent.submit(getByTestId(container, "create-studio-form"));
    await waitFor(() => {
      expect(getByTestId(container, "create-studio-error").textContent).toBe(
        "Studio alias is already in use.",
      );
    });
    expect(onCreateStudio).toHaveBeenLastCalledWith({
      displayName: "Emerald Troupe",
      alias: "emerald-troupe",
      inviteToken: validToken,
    });

    fireEvent.input(getByTestId(container, "studio-alias-input"), {
      target: { value: "emerald-troupe-two" },
    });
    flush();
    fireEvent.submit(getByTestId(container, "create-studio-form"));
    await waitFor(() => {
      expect(onCreated).toHaveBeenCalledWith(SAMPLE_STUDIO, null, null);
    });
    expect(onCreateStudio).toHaveBeenLastCalledWith({
      displayName: "Emerald Troupe",
      alias: "emerald-troupe-two",
      inviteToken: validToken,
    });
  });

  it("does not write stale state or invoke onCreated when onCreateStudio resolves after unmount", async () => {
    let resolveSuccess: ((outcome: CreateStudioActionOutcome) => void) | undefined;
    const onCreated = vi.fn();
    const first = mountForm({
      onCreated,
      onCreateStudio: () =>
        new Promise<CreateStudioActionOutcome>((resolve) => {
          resolveSuccess = resolve;
        }),
    });

    fireEvent.input(getByTestId(first.container, "studio-display-name-input"), {
      target: { value: "Emerald Troupe" },
    });
    flush();
    fireEvent.submit(getByTestId(first.container, "create-studio-form"));
    flush();

    first.unmount();
    resolveSuccess?.({ ok: true, studio: SAMPLE_STUDIO, errorDetail: null });
    await Promise.resolve();
    await Promise.resolve();
    expect(onCreated).not.toHaveBeenCalled();

    let resolveFailure: ((outcome: CreateStudioActionOutcome) => void) | undefined;
    const second = mountForm({
      onCreated,
      onCreateStudio: () =>
        new Promise<CreateStudioActionOutcome>((resolve) => {
          resolveFailure = resolve;
        }),
    });

    fireEvent.input(getByTestId(second.container, "studio-display-name-input"), {
      target: { value: "Emerald Troupe" },
    });
    flush();
    fireEvent.submit(getByTestId(second.container, "create-studio-form"));
    flush();

    second.unmount();
    resolveFailure?.({ ok: false, studio: null, errorDetail: "Session expired." });
    await Promise.resolve();
    await Promise.resolve();
    expect(second.container.textContent).toBe("");
    expect(onCreated).not.toHaveBeenCalled();
  });
});
