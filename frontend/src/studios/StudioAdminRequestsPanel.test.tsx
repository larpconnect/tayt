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
import type { RejectStudioRequestPayload, StudioRequest } from "../api/studioRequestClient.ts";
import type {
  AdminStudioRequestFilter,
  ModerateStudioRequestActionOutcome,
} from "../state/adminStudioRequestActions.ts";
import { StudioAdminRequestsPanel } from "./StudioAdminRequestsPanel.tsx";

const disposers: Array<() => void> = [];

const REQUEST_UUID_1 = "01950000-0000-7000-8000-000000000401";
const REQUEST_UUID_2 = "01950000-0000-7000-8000-000000000402";
const REQUEST_UUID_3 = "01950000-0000-7000-8000-000000000403";

const PENDING_REQUEST_1: StudioRequest = {
  name: `studioRequests/${REQUEST_UUID_1}`,
  state: "PENDING",
  displayName: "Emerald Troupe",
  alias: "emerald-troupe",
  description: "Parlour larps.\n<b>Plain text</b>",
  requestNote: "Running events since 2021.",
  createTime: "2026-12-30T10:00:00Z",
  requester: "users/550e8400-e29b-41d4-a716-446655440000",
  requesterDisplayName: "Ada Lovelace",
  requesterEmail: "ada@example.com",
};

const APPROVED_REQUEST: StudioRequest = {
  name: `studioRequests/${REQUEST_UUID_2}`,
  state: "APPROVED",
  displayName: "Cobalt Guild",
  alias: "cobalt-guild",
  createTime: "2026-12-29T10:00:00Z",
  approveTime: "2026-12-29T11:00:00Z",
  approvedStudio: "studios/550e8400-e29b-41d4-a716-446655440011",
  approvedStudioAlias: "cobalt-guild",
  requesterEmail: "cobalt@example.org",
  decidedBy: "users/550e8400-e29b-41d4-a716-446655440099",
  decidedByEmail: "moderator@example.org",
};

const REJECTED_REQUEST: StudioRequest = {
  name: `studioRequests/${REQUEST_UUID_3}`,
  state: "REJECTED",
  displayName: "Crimson Hall",
  alias: "crimson-hall",
  createTime: "2026-12-28T10:00:00Z",
  rejectTime: "2026-12-28T12:00:00Z",
  sharedRejectionReason: "Please submit an organizer code of conduct.",
  privateRejectionReason: "Internal duplicate check awaiting domain verification.",
  requesterDisplayName: "Grace Hopper",
  decidedBy: "users/550e8400-e29b-41d4-a716-446655440099",
  decidedByEmail: "moderator@example.org",
};

function mountPanel(options?: {
  readonly filter?: AdminStudioRequestFilter;
  readonly requests?: readonly StudioRequest[];
  readonly nextPageToken?: string;
  readonly requestsLoading?: boolean;
  readonly loadingMore?: boolean;
  readonly requestsError?: string | null;
  readonly approvingIds?: readonly string[];
  readonly rejectingIds?: readonly string[];
  readonly loggingOut?: boolean;
  readonly onSelectFilter?: (filter: AdminStudioRequestFilter) => void;
  readonly onRetryRequests?: () => void;
  readonly onLoadMoreRequests?: () => void;
  readonly onApproveRequest?: (requestId: string) => Promise<ModerateStudioRequestActionOutcome>;
  readonly onRejectRequest?: (
    requestId: string,
    payload: RejectStudioRequestPayload,
  ) => Promise<ModerateStudioRequestActionOutcome>;
}): HTMLDivElement {
  const container = document.createElement("div");
  document.body.appendChild(container);
  const dispose = render(
    () => (
      <StudioAdminRequestsPanel
        filter={options?.filter ?? "PENDING"}
        requests={options?.requests ?? []}
        nextPageToken={options?.nextPageToken ?? ""}
        requestsLoading={options?.requestsLoading ?? false}
        loadingMore={options?.loadingMore ?? false}
        requestsError={options?.requestsError ?? null}
        approvingIds={options?.approvingIds ?? []}
        rejectingIds={options?.rejectingIds ?? []}
        loggingOut={options?.loggingOut ?? false}
        onSelectFilter={options?.onSelectFilter ?? (() => {})}
        onRetryRequests={options?.onRetryRequests ?? (() => {})}
        onLoadMoreRequests={options?.onLoadMoreRequests ?? (() => {})}
        onApproveRequest={
          options?.onApproveRequest ??
          (async () => ({
            ok: true,
            studioRequest: APPROVED_REQUEST,
            errorDetail: null,
          }))
        }
        onRejectRequest={
          options?.onRejectRequest ??
          (async () => ({
            ok: true,
            studioRequest: REJECTED_REQUEST,
            errorDetail: null,
          }))
        }
      />
    ),
    container,
  );
  disposers.push(() => {
    dispose();
    container.remove();
  });
  return container;
}

afterEach(() => {
  while (disposers.length > 0) {
    disposers.pop()?.();
  }
});

describe("StudioAdminRequestsPanel and RejectStudioRequestForm", () => {
  it("renders Pending and All requests empty/loading/error states, filter buttons, and Load more cursor pagination", () => {
    const pendingEmpty = mountPanel({ filter: "PENDING", requests: [] });
    expect(getByTestId(pendingEmpty, "admin-studio-requests-empty").textContent).toBe(
      "No pending studio requests awaiting review.",
    );
    expect(
      getByTestId(pendingEmpty, "admin-requests-filter-pending").getAttribute("aria-pressed"),
    ).toBe("true");
    expect(
      getByTestId(pendingEmpty, "admin-requests-filter-all").getAttribute("aria-pressed"),
    ).toBe("false");

    const allEmpty = mountPanel({ filter: "ALL", requests: [], requestsLoading: true });
    expect(getByTestId(allEmpty, "admin-studio-requests-loading")).not.toBeNull();
    expect(queryByTestId(allEmpty, "admin-studio-requests-empty")).toBeNull();

    const allLoadedEmpty = mountPanel({ filter: "ALL", requests: [] });
    expect(getByTestId(allLoadedEmpty, "admin-studio-requests-empty").textContent).toBe(
      "No studio requests have been submitted yet.",
    );

    const onSelectFilter = vi.fn();
    const onRetryRequests = vi.fn();
    const onLoadMoreRequests = vi.fn();
    const interactive = mountPanel({
      filter: "PENDING",
      requests: [PENDING_REQUEST_1],
      nextPageToken: "cursor-page-2",
      requestsError: "Bulkhead temporarily saturated.",
      onSelectFilter,
      onRetryRequests,
      onLoadMoreRequests,
    });

    fireEvent.click(getByTestId(interactive, "admin-requests-filter-all"));
    expect(onSelectFilter).toHaveBeenCalledWith("ALL");

    fireEvent.click(getByTestId(interactive, "retry-admin-studio-requests-button"));
    expect(onRetryRequests).toHaveBeenCalledTimes(1);

    fireEvent.click(getByTestId(interactive, "admin-studio-requests-load-more-button"));
    expect(onLoadMoreRequests).toHaveBeenCalledTimes(1);
  });

  it("displays requester details, historical audit fields with Private admin note badge, and executes Approve + dual-reason Reject", async () => {
    let approveCalls = 0;
    const onApproveRequest = vi.fn<
      (requestId: string) => Promise<ModerateStudioRequestActionOutcome>
    >(async () => {
      approveCalls += 1;
      if (approveCalls === 1) {
        return {
          ok: false,
          studioRequest: null,
          errorDetail: "Request already processed.",
        };
      }
      return {
        ok: true,
        studioRequest: APPROVED_REQUEST,
        errorDetail: null,
      };
    });

    let rejectCalls = 0;
    const onRejectRequest = vi.fn<
      (
        requestId: string,
        payload: RejectStudioRequestPayload,
      ) => Promise<ModerateStudioRequestActionOutcome>
    >(async () => {
      rejectCalls += 1;
      if (rejectCalls === 1) {
        return {
          ok: false,
          studioRequest: null,
          errorDetail: "Temporary moderation error.",
        };
      }
      return {
        ok: true,
        studioRequest: REJECTED_REQUEST,
        errorDetail: null,
      };
    });

    const container = mountPanel({
      filter: "ALL",
      requests: [PENDING_REQUEST_1, APPROVED_REQUEST, REJECTED_REQUEST],
      onApproveRequest,
      onRejectRequest,
    });

    expect(getAllByTestId(container, "admin-studio-request-item")).toHaveLength(3);
    expect(
      getAllByTestId(container, "admin-studio-request-requester-name").map((el) => el.textContent),
    ).toEqual(["Ada Lovelace", "Grace Hopper"]);
    expect(
      getAllByTestId(container, "admin-studio-request-requester-email").map((el) => el.textContent),
    ).toEqual(["ada@example.com", "cobalt@example.org"]);
    expect(
      getByTestId(container, "admin-studio-request-description").querySelector("b"),
    ).toBeNull();
    expect(getByTestId(container, "admin-studio-request-note").textContent).toBe(
      "Running events since 2021.",
    );
    expect(getByTestId(container, "admin-studio-request-approved-alias").textContent).toBe(
      "cobalt-guild",
    );
    expect(getByTestId(container, "admin-studio-request-shared-reason").textContent).toBe(
      "Please submit an organizer code of conduct.",
    );
    expect(getByTestId(container, "private-admin-note-badge").textContent).toBe(
      "Private admin note",
    );
    expect(getByTestId(container, "admin-studio-request-private-reason").textContent).toBe(
      "Internal duplicate check awaiting domain verification.",
    );
    expect(getAllByTestId(container, "admin-studio-request-decided-by")).toHaveLength(2);

    // Open reject form, test Cancel, re-open, test validation errors, submit error, and dual-reason success
    fireEvent.click(getByTestId(container, "open-reject-studio-request-button"));
    flush();
    expect(getByTestId(container, "reject-studio-request-form")).not.toBeNull();
    fireEvent.click(getByTestId(container, "cancel-reject-studio-request-button"));
    flush();
    expect(queryByTestId(container, "reject-studio-request-form")).toBeNull();

    fireEvent.click(getByTestId(container, "open-reject-studio-request-button"));
    flush();

    const sharedInput = getByTestId(container, "reject-shared-reason-input") as HTMLTextAreaElement;
    const privateInput = getByTestId(
      container,
      "reject-private-reason-input",
    ) as HTMLTextAreaElement;
    expect(sharedInput.maxLength).toBe(500);
    expect(privateInput.maxLength).toBe(1000);

    fireEvent.input(sharedInput, { target: { value: "Bad\tShared" } });
    fireEvent.input(privateInput, { target: { value: "Bad\tPrivate" } });
    flush();
    fireEvent.submit(getByTestId(container, "reject-studio-request-form"));
    flush();
    expect(getByTestId(container, "reject-shared-reason-error")).not.toBeNull();
    expect(getByTestId(container, "reject-private-reason-error")).not.toBeNull();
    expect(onRejectRequest).not.toHaveBeenCalled();

    fireEvent.input(sharedInput, {
      target: { value: "Please clarify your venue safety policy." },
    });
    fireEvent.input(privateInput, {
      target: { value: "Internal check: follow up after safety doc received." },
    });
    flush();
    expect(queryByTestId(container, "reject-shared-reason-error")).toBeNull();
    expect(queryByTestId(container, "reject-private-reason-error")).toBeNull();

    fireEvent.submit(getByTestId(container, "reject-studio-request-form"));
    await waitFor(() => {
      expect(getByTestId(container, "reject-studio-request-error").textContent).toBe(
        "Temporary moderation error.",
      );
    });

    fireEvent.submit(getByTestId(container, "reject-studio-request-form"));
    await waitFor(() => {
      expect(queryByTestId(container, "reject-studio-request-form")).toBeNull();
    });
    expect(onRejectRequest).toHaveBeenLastCalledWith(REQUEST_UUID_1, {
      sharedReason: "Please clarify your venue safety policy.",
      privateReason: "Internal check: follow up after safety doc received.",
    });

    // Test Approve error then success (closing open reject form when open)
    fireEvent.click(getByTestId(container, "open-reject-studio-request-button"));
    flush();
    fireEvent.click(getByTestId(container, "approve-studio-request-button"));
    await waitFor(() => {
      expect(getByTestId(container, "admin-studio-request-action-error").textContent).toBe(
        "Request already processed.",
      );
    });

    fireEvent.click(getByTestId(container, "approve-studio-request-button"));
    await waitFor(() => {
      expect(onApproveRequest).toHaveBeenCalledTimes(2);
      expect(queryByTestId(container, "reject-studio-request-form")).toBeNull();
      expect(queryByTestId(container, "admin-studio-request-action-error")).toBeNull();
    });
  });
});
