import { render } from "@solidjs/web";
import {
  fireEvent,
  getAllByTestId,
  getByTestId,
  queryByTestId,
  waitFor,
} from "@testing-library/dom";
import { flush } from "solid-js";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { CreateStudioInviteRequest, StudioInvite } from "../api/studioInviteClient.ts";
import type {
  CreateStudioInviteActionOutcome,
  MintedStudioInvite,
  RevokeStudioInviteActionOutcome,
} from "../state/studioInviteSessionActions.ts";
import { StudioInvitesSection } from "./StudioInvitesSection.tsx";

const disposers: Array<() => void> = [];

const UUID_1 = "01950000-0000-7000-8000-000000000001";
const UUID_2 = "01950000-0000-7000-8000-000000000002";
const UUID_3 = "01950000-0000-7000-8000-000000000003";
const UUID_4 = "01950000-0000-7000-8000-000000000004";
const TOKEN_1 = "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789-_AbCdE";

const ACTIVE_INVITE: StudioInvite = {
  name: `studioInvites/${UUID_1}`,
  state: "ACTIVE",
  restrictedEmail: "founder@example.org",
  label: "Spring Convention",
  createTime: "2026-12-29T10:00:00Z",
  expireTime: "2027-01-05T10:00:00Z",
};

const REDEEMED_INVITE: StudioInvite = {
  name: `studioInvites/${UUID_2}`,
  state: "REDEEMED",
  createTime: "2026-12-28T10:00:00Z",
  expireTime: "2027-01-04T10:00:00Z",
  redeemTime: "2026-12-28T11:00:00Z",
  redeemedStudio: "studios/550e8400-e29b-41d4-a716-446655440010",
  redeemedStudioAlias: "emerald-troupe",
};

const REVOKED_INVITE: StudioInvite = {
  name: `studioInvites/${UUID_3}`,
  state: "REVOKED",
  createTime: "2026-12-27T10:00:00Z",
  expireTime: "2027-01-03T10:00:00Z",
  revokeTime: "2026-12-27T12:00:00Z",
};

const EXPIRED_INVITE: StudioInvite = {
  name: `studioInvites/${UUID_4}`,
  state: "EXPIRED",
  createTime: "2026-12-01T10:00:00Z",
  expireTime: "2026-12-08T10:00:00Z",
};

function mountSection(options?: {
  readonly invites?: readonly StudioInvite[];
  readonly nextPageToken?: string;
  readonly invitesLoading?: boolean;
  readonly loadingMore?: boolean;
  readonly invitesError?: string | null;
  readonly mintedInvite?: MintedStudioInvite | null;
  readonly revokingIds?: readonly string[];
  readonly loggingOut?: boolean;
  readonly origin?: string;
  readonly onRetryInvites?: () => void;
  readonly onLoadMoreInvites?: () => void;
  readonly onCreateInvite?: (
    payload: CreateStudioInviteRequest,
  ) => Promise<CreateStudioInviteActionOutcome>;
  readonly onRevokeInvite?: (inviteId: string) => Promise<RevokeStudioInviteActionOutcome>;
  readonly onDismissMintedInvite?: () => void;
}): { container: HTMLDivElement; unmount: () => void } {
  const container = document.createElement("div");
  document.body.appendChild(container);
  let disposed = false;
  const dispose = render(
    () => (
      <StudioInvitesSection
        invites={options?.invites ?? []}
        nextPageToken={options?.nextPageToken ?? ""}
        invitesLoading={options?.invitesLoading ?? false}
        loadingMore={options?.loadingMore ?? false}
        invitesError={options?.invitesError ?? null}
        mintedInvite={options?.mintedInvite ?? null}
        revokingIds={options?.revokingIds ?? []}
        loggingOut={options?.loggingOut ?? false}
        origin={options?.origin}
        onRetryInvites={options?.onRetryInvites ?? (() => {})}
        onLoadMoreInvites={options?.onLoadMoreInvites ?? (() => {})}
        onCreateInvite={
          options?.onCreateInvite ??
          (async () => ({
            ok: true,
            data: { studioInvite: ACTIVE_INVITE, inviteToken: TOKEN_1 },
            errorDetail: null,
          }))
        }
        onRevokeInvite={options?.onRevokeInvite ?? (async () => ({ ok: true, errorDetail: null }))}
        onDismissMintedInvite={options?.onDismissMintedInvite ?? (() => {})}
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
  vi.restoreAllMocks();
});

describe("StudioInvitesSection & CreateStudioInviteForm", () => {
  it("renders loading, error + retry, empty, and paginated states across all 4 invite states", () => {
    const onRetryInvites = vi.fn();
    const onLoadMoreInvites = vi.fn();

    const loading = mountSection({ invitesLoading: true });
    expect(getByTestId(loading.container, "studio-invites-loading").textContent).toContain(
      "Loading studio invites",
    );

    const errored = mountSection({
      invitesError: "Invite bulkhead saturated.",
      onRetryInvites,
    });
    expect(getByTestId(errored.container, "studio-invites-error").textContent).toBe(
      "Invite bulkhead saturated.",
    );
    fireEvent.click(getByTestId(errored.container, "retry-studio-invites-button"));
    expect(onRetryInvites).toHaveBeenCalledTimes(1);

    const empty = mountSection({ invites: [] });
    expect(getByTestId(empty.container, "studio-invites-empty").textContent).toContain(
      "No studio invites",
    );
    expect(queryByTestId(empty.container, "studio-invites-next-page-button")).toBeNull();

    const nonUuidFallbackInvite: StudioInvite = {
      name: "legacy-invite-id",
      state: "EXPIRED",
      createTime: "2026-12-01T10:00:00Z",
      expireTime: "2026-12-02T10:00:00Z",
    };
    const listView = mountSection({
      invites: [
        ACTIVE_INVITE,
        REDEEMED_INVITE,
        REVOKED_INVITE,
        EXPIRED_INVITE,
        nonUuidFallbackInvite,
      ],
      nextPageToken: "cursor-2",
      loadingMore: false,
      onLoadMoreInvites,
    });
    const rows = getAllByTestId(listView.container, "studio-invite-list-item");
    expect(rows).toHaveLength(5);
    expect(rows[0]?.getAttribute("data-invite-id")).toBe(UUID_1);
    expect(rows[0]?.getAttribute("data-invite-state")).toBe("ACTIVE");
    expect(rows[0]?.querySelector("[data-testid='studio-invite-state-badge']")?.textContent).toBe(
      "ACTIVE",
    );
    expect(rows[0]?.querySelector("[data-testid='studio-invite-label']")?.textContent).toBe(
      "Spring Convention",
    );
    expect(
      rows[0]?.querySelector("[data-testid='studio-invite-restricted-email']")?.textContent,
    ).toBe("founder@example.org");
    expect(rows[0]?.querySelector("[data-testid='revoke-studio-invite-button']")).not.toBeNull();

    expect(rows[1]?.getAttribute("data-invite-state")).toBe("REDEEMED");
    expect(
      rows[1]?.querySelector("[data-testid='studio-invite-redeemed-studio-alias']")?.textContent,
    ).toBe("emerald-troupe");
    expect(rows[1]?.querySelector("[data-testid='revoke-studio-invite-button']")).toBeNull();
    expect(rows[2]?.querySelector("[data-testid='revoke-studio-invite-button']")).toBeNull();
    expect(rows[3]?.querySelector("[data-testid='revoke-studio-invite-button']")).toBeNull();
    expect(rows[4]?.getAttribute("data-invite-id")).toBe("legacy-invite-id");

    const nextPageButton = getByTestId(
      listView.container,
      "studio-invites-next-page-button",
    ) as HTMLButtonElement;
    expect(nextPageButton.textContent).toBe("Load more invites");
    fireEvent.click(nextPageButton);
    expect(onLoadMoreInvites).toHaveBeenCalledTimes(1);

    const loadingMoreView = mountSection({
      invites: [ACTIVE_INVITE],
      nextPageToken: "cursor-2",
      loadingMore: true,
      revokingIds: [UUID_1],
    });
    expect(
      getByTestId(loadingMoreView.container, "studio-invites-next-page-button").textContent,
    ).toBe("Loading more...");
    expect(getByTestId(loadingMoreView.container, "revoke-studio-invite-button").textContent).toBe(
      "Revoking...",
    );
  });

  it("validates form fields, focuses invalid inputs, handles double-submit, errors, cancel, and revoke outcomes", async () => {
    let createAttempt = 0;
    let resolveCreate: ((outcome: CreateStudioInviteActionOutcome) => void) | undefined;
    const onCreateInvite = vi.fn<
      (payload: CreateStudioInviteRequest) => Promise<CreateStudioInviteActionOutcome>
    >(() => {
      createAttempt += 1;
      if (createAttempt === 1) {
        return Promise.resolve({ ok: false, data: null, errorDetail: "Restricted email invalid." });
      }
      if (createAttempt === 2) {
        return Promise.resolve({ ok: false, data: null, errorDetail: null });
      }
      return new Promise<CreateStudioInviteActionOutcome>((resolve) => {
        resolveCreate = resolve;
      });
    });

    let revokeAttempt = 0;
    const onRevokeInvite = vi.fn<(inviteId: string) => Promise<RevokeStudioInviteActionOutcome>>(
      async () => {
        revokeAttempt += 1;
        if (revokeAttempt === 1) {
          return { ok: false, errorDetail: "Invite already redeemed." };
        }
        if (revokeAttempt === 2) {
          return { ok: false, errorDetail: null };
        }
        if (revokeAttempt === 3) {
          return { ok: false, errorDetail: null, aborted: true };
        }
        return { ok: true, errorDetail: null };
      },
    );

    const { container } = mountSection({
      invites: [ACTIVE_INVITE],
      mintedInvite: { studioInvite: ACTIVE_INVITE, inviteToken: TOKEN_1 },
      origin: "http://haproxy:8080",
      onCreateInvite,
      onRevokeInvite,
    });

    expect(getByTestId(container, "minted-studio-invite-panel")).not.toBeNull();

    const toggle = getByTestId(container, "create-studio-invite-toggle");
    expect(toggle.getAttribute("aria-expanded")).toBe("false");
    fireEvent.click(toggle);
    flush();
    expect(toggle.getAttribute("aria-expanded")).toBe("true");
    fireEvent.click(getByTestId(container, "cancel-create-studio-invite-button"));
    flush();
    expect(queryByTestId(container, "create-studio-invite-form")).toBeNull();

    fireEvent.click(toggle);
    flush();
    const emailInput = getByTestId(
      container,
      "studio-invite-restricted-email-input",
    ) as HTMLInputElement;
    const labelInput = getByTestId(container, "studio-invite-label-input") as HTMLInputElement;

    fireEvent.input(emailInput, { target: { value: "bad-email" } });
    flush();
    fireEvent.submit(getByTestId(container, "create-studio-invite-form"));
    flush();
    expect(document.activeElement).toBe(emailInput);
    expect(getByTestId(container, "studio-invite-restricted-email-error").textContent).toBe(
      "Enter a valid email address.",
    );

    fireEvent.input(emailInput, { target: { value: "Founder@Example.ORG" } });
    fireEvent.input(labelInput, { target: { value: "Bad\tLabel" } });
    flush();
    expect(queryByTestId(container, "studio-invite-restricted-email-error")).toBeNull();
    fireEvent.submit(getByTestId(container, "create-studio-invite-form"));
    flush();
    expect(document.activeElement).toBe(labelInput);
    expect(getByTestId(container, "studio-invite-label-error").textContent).toContain(
      "single line",
    );

    fireEvent.input(labelInput, { target: { value: "Launch Invite" } });
    flush();
    expect(queryByTestId(container, "studio-invite-label-error")).toBeNull();

    fireEvent.submit(getByTestId(container, "create-studio-invite-form"));
    await waitFor(() => {
      expect(getByTestId(container, "create-studio-invite-error").textContent).toBe(
        "Restricted email invalid.",
      );
    });
    fireEvent.submit(getByTestId(container, "create-studio-invite-form"));
    await waitFor(() => {
      expect(getByTestId(container, "create-studio-invite-error").textContent).toBe(
        "Unable to create studio invite right now.",
      );
    });

    fireEvent.submit(getByTestId(container, "create-studio-invite-form"));
    fireEvent.submit(getByTestId(container, "create-studio-invite-form"));
    flush();
    expect(onCreateInvite).toHaveBeenCalledTimes(3);
    expect(getByTestId(container, "submit-create-studio-invite-button").textContent).toBe(
      "Creating...",
    );
    resolveCreate?.({
      ok: true,
      data: { studioInvite: ACTIVE_INVITE, inviteToken: TOKEN_1 },
      errorDetail: null,
    });
    await waitFor(() => {
      expect(queryByTestId(container, "create-studio-invite-form")).toBeNull();
    });
    expect(onCreateInvite).toHaveBeenLastCalledWith({
      restrictedEmail: "founder@example.org",
      label: "Launch Invite",
    });

    const revokeBtn = getByTestId(container, "revoke-studio-invite-button");
    fireEvent.click(revokeBtn);
    await waitFor(() => {
      expect(getByTestId(container, "revoke-studio-invite-error").textContent).toBe(
        "Invite already redeemed.",
      );
    });
    fireEvent.click(revokeBtn);
    await waitFor(() => {
      expect(getByTestId(container, "revoke-studio-invite-error").textContent).toBe(
        "Unable to revoke studio invite right now.",
      );
    });
    fireEvent.click(revokeBtn);
    await waitFor(() => {
      expect(onRevokeInvite).toHaveBeenCalledTimes(3);
      expect(queryByTestId(container, "revoke-studio-invite-error")).toBeNull();
    });
    fireEvent.click(revokeBtn);
    await waitFor(() => {
      expect(onRevokeInvite).toHaveBeenCalledTimes(4);
      expect(queryByTestId(container, "revoke-studio-invite-error")).toBeNull();
    });
    expect(onRevokeInvite).toHaveBeenCalledWith(UUID_1);
  });

  it("ignores toggle/revoke while loggingOut and handles unmount during in-flight create/revoke cleanly", async () => {
    const loggingOutView = mountSection({ invites: [ACTIVE_INVITE], loggingOut: true });
    const toggleBtn = getByTestId(
      loggingOutView.container,
      "create-studio-invite-toggle",
    ) as HTMLButtonElement;
    toggleBtn.disabled = false;
    fireEvent.click(toggleBtn);
    flush();
    expect(queryByTestId(loggingOutView.container, "create-studio-invite-form")).toBeNull();

    const revokeBtn = getByTestId(
      loggingOutView.container,
      "revoke-studio-invite-button",
    ) as HTMLButtonElement;
    revokeBtn.disabled = false;
    fireEvent.click(revokeBtn);

    let resolveCreate: ((outcome: CreateStudioInviteActionOutcome) => void) | undefined;
    let resolveRevoke: ((outcome: RevokeStudioInviteActionOutcome) => void) | undefined;
    const unmountingView = mountSection({
      invites: [ACTIVE_INVITE],
      onCreateInvite: () =>
        new Promise<CreateStudioInviteActionOutcome>((resolve) => {
          resolveCreate = resolve;
        }),
      onRevokeInvite: () =>
        new Promise<RevokeStudioInviteActionOutcome>((resolve) => {
          resolveRevoke = resolve;
        }),
    });
    fireEvent.click(getByTestId(unmountingView.container, "create-studio-invite-toggle"));
    flush();
    fireEvent.submit(getByTestId(unmountingView.container, "create-studio-invite-form"));
    fireEvent.click(getByTestId(unmountingView.container, "revoke-studio-invite-button"));
    unmountingView.unmount();

    resolveCreate?.({
      ok: true,
      data: { studioInvite: ACTIVE_INVITE, inviteToken: TOKEN_1 },
      errorDetail: null,
    });
    resolveRevoke?.({ ok: false, errorDetail: "Ignored" });
    await Promise.resolve();
  });
});
