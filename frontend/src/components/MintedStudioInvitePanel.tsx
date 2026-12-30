import { createEffect, createSignal, onCleanup, Show } from "solid-js";
import { buildStudioInviteMagicLink } from "../api/studioInviteStorage.ts";

export interface MintedStudioInvitePanelProps {
  readonly inviteToken: string;
  readonly origin?: string;
  readonly disabled?: boolean;
  readonly onDismiss: () => void;
}

export async function copyInviteLink(
  magicLink: string,
  inputEl?: HTMLInputElement,
  isStillCurrent: () => boolean = () => true,
): Promise<string> {
  try {
    const clipboard = navigator.clipboard;
    if (
      clipboard !== undefined &&
      clipboard !== null &&
      typeof clipboard.writeText === "function"
    ) {
      await clipboard.writeText(magicLink);
      return "Invite link copied to clipboard.";
    }
  } catch {
    // Plain HTTP, unavailable clipboard, or denied permission; fall back to selection/execCommand.
  }

  if (!isStillCurrent()) {
    return "";
  }

  if (inputEl !== undefined) {
    inputEl.focus();
    inputEl.select();
    try {
      if (typeof document.execCommand === "function" && document.execCommand("copy")) {
        return "Invite link copied to clipboard.";
      }
    } catch {
      // execCommand unavailable or blocked; keep link selected for manual copy.
    }
  }

  return "Invite link selected. Press Ctrl+C (or Cmd+C) to copy.";
}

export function MintedStudioInvitePanel(props: MintedStudioInvitePanelProps) {
  const [copyFeedback, setCopyFeedback] = createSignal<string | null>(null);
  let inputRef: HTMLInputElement | undefined;
  let disposed = false;
  let copySequence = 0;

  onCleanup(() => {
    disposed = true;
    copySequence += 1;
  });

  createEffect(
    () => props.inviteToken,
    () => {
      copySequence += 1;
      setCopyFeedback(null);
    },
  );

  const magicLink = (): string => buildStudioInviteMagicLink(props.inviteToken, props.origin);

  const handleCopy = async (): Promise<void> => {
    const targetToken = props.inviteToken;
    copySequence += 1;
    const seq = copySequence;
    const isStillCurrent = (): boolean =>
      !disposed && copySequence === seq && props.inviteToken === targetToken;
    const feedback = await copyInviteLink(magicLink(), inputRef, isStillCurrent);
    if (isStillCurrent()) {
      setCopyFeedback(feedback);
    }
  };

  return (
    <section
      data-testid="minted-studio-invite-panel"
      aria-label="Created studio invite link"
      class="mt-4 rounded-xl border border-emerald-400/40 bg-emerald-500/15 p-4 text-emerald-100"
    >
      <div class="flex flex-wrap items-start justify-between gap-2">
        <div>
          <p class="text-sm font-semibold text-white">Studio invite link created</p>
          <p class="mt-0.5 text-xs text-emerald-100/90">
            This magic link is shown only once. Copy and share it with the recipient now.
          </p>
        </div>
        <button
          type="button"
          data-testid="dismiss-minted-studio-invite-button"
          disabled={Boolean(props.disabled)}
          onClick={() => props.onDismiss()}
          class="rounded-lg border border-emerald-300/40 bg-slate-950/50 px-2.5 py-1 text-xs font-semibold text-emerald-100 transition hover:bg-slate-950/80 disabled:cursor-not-allowed disabled:opacity-60"
        >
          Dismiss link
        </button>
      </div>

      <div class="mt-3 flex flex-wrap items-center gap-2">
        <input
          ref={(element) => {
            inputRef = element;
          }}
          type="text"
          readonly
          value={magicLink()}
          aria-label="One-time studio invite link URL"
          data-testid="minted-studio-invite-link"
          class="min-w-0 flex-1 rounded-xl border border-emerald-300/35 bg-slate-950/90 px-3 py-2 font-mono text-xs text-emerald-100 focus:border-emerald-300 focus:outline-none"
        />
        <button
          type="button"
          data-testid="copy-studio-invite-link-button"
          disabled={Boolean(props.disabled)}
          onClick={() => void handleCopy()}
          class="rounded-xl border border-emerald-300/40 bg-emerald-400 px-3.5 py-2 text-xs font-semibold text-slate-950 transition hover:bg-emerald-300 disabled:cursor-not-allowed disabled:opacity-60"
        >
          Copy link
        </button>
      </div>

      <Show when={copyFeedback()}>
        {(message) => (
          <p
            role="status"
            aria-live="polite"
            data-testid="copy-studio-invite-feedback"
            class="mt-2 text-xs font-medium text-emerald-200"
          >
            {message()}
          </p>
        )}
      </Show>
    </section>
  );
}
