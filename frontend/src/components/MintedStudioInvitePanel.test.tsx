import { render } from "@solidjs/web";
import { fireEvent, getByTestId, queryByTestId, waitFor } from "@testing-library/dom";
import { createSignal, flush } from "solid-js";
import { afterEach, describe, expect, it, vi } from "vitest";
import { copyInviteLink, MintedStudioInvitePanel } from "./MintedStudioInvitePanel.tsx";
import {
  buildCreateStudioInviteRequest,
  STUDIO_INVITE_LABEL_MAX_LENGTH,
  validateStudioInviteLabel,
  validateStudioInviteRestrictedEmail,
} from "./studioInviteFormValidation.ts";

const disposers: Array<() => void> = [];
const TOKEN_1 = "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789-_AbCdE";
const TOKEN_2 = "ZyXwVuTsRqPoNmLkJiHgFeDcBa9876543210_-ZyXwV";

afterEach(() => {
  while (disposers.length > 0) {
    disposers.pop()?.();
  }
  vi.restoreAllMocks();
});

describe("studioInviteFormValidation", () => {
  it("validates optional single-line label (< 256, no control/bidi), restricted email, and builds normalized payloads", () => {
    expect(validateStudioInviteLabel("")).toBeNull();
    expect(validateStudioInviteLabel("   ")).toBeNull();
    expect(validateStudioInviteLabel("a".repeat(STUDIO_INVITE_LABEL_MAX_LENGTH))).toBeNull();
    expect(validateStudioInviteLabel("a".repeat(STUDIO_INVITE_LABEL_MAX_LENGTH + 1))).toBe(
      "Invite label must be 255 characters or fewer.",
    );
    expect(validateStudioInviteLabel("Line1\nLine2")).toBe(
      "Invite label must be a single line without control characters.",
    );
    expect(validateStudioInviteLabel("Tab\there")).toBe(
      "Invite label must be a single line without control characters.",
    );
    expect(validateStudioInviteLabel("Bidi\u202eLabel")).toBe(
      "Invite label must be a single line without control characters.",
    );

    expect(validateStudioInviteRestrictedEmail("")).toBeNull();
    expect(validateStudioInviteRestrictedEmail("founder@example.org")).toBeNull();
    expect(validateStudioInviteRestrictedEmail("not-an-email")).toBe(
      "Enter a valid email address.",
    );

    expect(buildCreateStudioInviteRequest("   ", "   ")).toEqual({});
    expect(buildCreateStudioInviteRequest("  Founder@Example.ORG ", "  Launch Invite  ")).toEqual({
      restrictedEmail: "founder@example.org",
      label: "Launch Invite",
    });
  });
});

describe("MintedStudioInvitePanel & copyInviteLink", () => {
  it("covers clipboard success, rejected clipboard + execCommand true/false/throw, and missing inputEl fallback", async () => {
    const writeText = vi.fn(async () => {});
    Object.defineProperty(navigator, "clipboard", {
      configurable: true,
      value: { writeText },
    });
    expect(await copyInviteLink("http://haproxy:8080/#invite=abc")).toBe(
      "Invite link copied to clipboard.",
    );
    expect(writeText).toHaveBeenCalledWith("http://haproxy:8080/#invite=abc");

    const input = document.createElement("input");
    const focusSpy = vi.spyOn(input, "focus");
    const selectSpy = vi.spyOn(input, "select");

    Object.defineProperty(navigator, "clipboard", {
      configurable: true,
      value: {
        writeText: vi.fn(async () => {
          throw new Error("NotAllowedError");
        }),
      },
    });
    Object.defineProperty(document, "execCommand", {
      configurable: true,
      value: vi.fn(() => true),
    });
    expect(await copyInviteLink("http://haproxy:8080/#invite=abc", input)).toBe(
      "Invite link copied to clipboard.",
    );
    expect(focusSpy).toHaveBeenCalled();
    expect(selectSpy).toHaveBeenCalled();

    Object.defineProperty(navigator, "clipboard", {
      configurable: true,
      value: undefined,
    });
    Object.defineProperty(document, "execCommand", {
      configurable: true,
      value: vi.fn(() => false),
    });
    expect(await copyInviteLink("http://haproxy:8080/#invite=abc", input)).toBe(
      "Invite link selected. Press Ctrl+C (or Cmd+C) to copy.",
    );

    Object.defineProperty(document, "execCommand", {
      configurable: true,
      value: vi.fn(() => {
        throw new Error("Unsupported");
      }),
    });
    expect(await copyInviteLink("http://haproxy:8080/#invite=abc", input)).toBe(
      "Invite link selected. Press Ctrl+C (or Cmd+C) to copy.",
    );
    expect(await copyInviteLink("http://haproxy:8080/#invite=abc")).toBe(
      "Invite link selected. Press Ctrl+C (or Cmd+C) to copy.",
    );
  });

  it("renders readonly magic link, resets copy feedback when inviteToken changes, and supports dismiss", async () => {
    Object.defineProperty(navigator, "clipboard", {
      configurable: true,
      value: { writeText: vi.fn(async () => {}) },
    });
    const [token, setToken] = createSignal(TOKEN_1);
    const onDismiss = vi.fn();
    const container = document.createElement("div");
    document.body.appendChild(container);
    const dispose = render(
      () => (
        <MintedStudioInvitePanel
          inviteToken={token()}
          origin="http://haproxy:8080"
          onDismiss={onDismiss}
        />
      ),
      container,
    );
    disposers.push(() => {
      dispose();
      container.remove();
    });

    const panel = getByTestId(container, "minted-studio-invite-panel");
    expect(panel.getAttribute("aria-label")).toBe("Created studio invite link");
    const linkInput = getByTestId(container, "minted-studio-invite-link") as HTMLInputElement;
    expect(linkInput.getAttribute("aria-label")).toBe("One-time studio invite link URL");
    expect(linkInput.readOnly).toBe(true);
    expect(linkInput.value).toBe(`http://haproxy:8080/#invite=${TOKEN_1}`);

    fireEvent.click(getByTestId(container, "copy-studio-invite-link-button"));
    await waitFor(() => {
      expect(getByTestId(container, "copy-studio-invite-feedback").textContent).toBe(
        "Invite link copied to clipboard.",
      );
    });

    setToken(TOKEN_2);
    flush();
    expect(linkInput.value).toBe(`http://haproxy:8080/#invite=${TOKEN_2}`);
    expect(queryByTestId(container, "copy-studio-invite-feedback")).toBeNull();

    fireEvent.click(getByTestId(container, "dismiss-minted-studio-invite-button"));
    expect(onDismiss).toHaveBeenCalledTimes(1);
  });

  it("handles navigator.clipboard === null and throwing navigator.clipboard getter without errors", async () => {
    const consoleErrorSpy = vi.spyOn(console, "error").mockImplementation(() => {});
    const input = document.createElement("input");
    Object.defineProperty(document, "execCommand", {
      configurable: true,
      value: vi.fn(() => true),
    });

    Object.defineProperty(navigator, "clipboard", {
      configurable: true,
      value: null,
    });
    expect(await copyInviteLink(`http://haproxy:8080/#invite=${TOKEN_1}`, input)).toBe(
      "Invite link copied to clipboard.",
    );

    Object.defineProperty(navigator, "clipboard", {
      configurable: true,
      get() {
        throw new DOMException("Clipboard unavailable", "SecurityError");
      },
    });
    expect(await copyInviteLink(`http://haproxy:8080/#invite=${TOKEN_1}`, input)).toBe(
      "Invite link copied to clipboard.",
    );

    const container = document.createElement("div");
    document.body.appendChild(container);
    const dispose = render(
      () => (
        <MintedStudioInvitePanel
          inviteToken={TOKEN_1}
          origin="http://haproxy:8080"
          onDismiss={() => {}}
        />
      ),
      container,
    );
    disposers.push(() => {
      dispose();
      container.remove();
    });

    fireEvent.click(getByTestId(container, "copy-studio-invite-link-button"));
    await waitFor(() => {
      expect(getByTestId(container, "copy-studio-invite-feedback").textContent).toBe(
        "Invite link copied to clipboard.",
      );
    });
    expect(consoleErrorSpy).not.toHaveBeenCalled();
  });

  it("ignores stale copyInviteLink resolve and reject settling after inviteToken changes to a 2nd mint", async () => {
    let resolveFirstCopy: (() => void) | undefined;
    let rejectSecondCopy: ((reason?: unknown) => void) | undefined;
    let copyCall = 0;
    const writeText = vi.fn(() => {
      copyCall += 1;
      if (copyCall === 1) {
        return new Promise<void>((resolve) => {
          resolveFirstCopy = resolve;
        });
      }
      return new Promise<void>((_resolve, reject) => {
        rejectSecondCopy = reject;
      });
    });
    const execCommandSpy = vi.fn(() => true);
    Object.defineProperty(navigator, "clipboard", {
      configurable: true,
      value: { writeText },
    });
    Object.defineProperty(document, "execCommand", {
      configurable: true,
      value: execCommandSpy,
    });

    const [token, setToken] = createSignal(TOKEN_1);
    const container = document.createElement("div");
    document.body.appendChild(container);
    const dispose = render(
      () => (
        <MintedStudioInvitePanel
          inviteToken={token()}
          origin="http://haproxy:8080"
          onDismiss={() => {}}
        />
      ),
      container,
    );
    disposers.push(() => {
      dispose();
      container.remove();
    });

    const linkInput = getByTestId(container, "minted-studio-invite-link") as HTMLInputElement;
    const focusSpy = vi.spyOn(linkInput, "focus");
    const selectSpy = vi.spyOn(linkInput, "select");

    // 1. Slow resolve from Invite #1 settling after Invite #2 is minted must not set feedback.
    fireEvent.click(getByTestId(container, "copy-studio-invite-link-button"));
    setToken(TOKEN_2);
    flush();
    resolveFirstCopy?.();
    await Promise.resolve();
    await Promise.resolve();
    expect(queryByTestId(container, "copy-studio-invite-feedback")).toBeNull();

    // 2. Slow reject from Invite #2 settling after Invite #1 is minted must not focus/select/execCommand or set feedback.
    fireEvent.click(getByTestId(container, "copy-studio-invite-link-button"));
    setToken(TOKEN_1);
    flush();
    rejectSecondCopy?.(new DOMException("NotAllowedError", "NotAllowedError"));
    await Promise.resolve();
    await Promise.resolve();
    expect(focusSpy).not.toHaveBeenCalled();
    expect(selectSpy).not.toHaveBeenCalled();
    expect(execCommandSpy).not.toHaveBeenCalled();
    expect(queryByTestId(container, "copy-studio-invite-feedback")).toBeNull();
  });
});
