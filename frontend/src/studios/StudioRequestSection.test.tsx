import { render } from "@solidjs/web";
import {
  fireEvent,
  getAllByTestId,
  getByTestId,
  queryByTestId,
  waitFor,
} from "@testing-library/dom";
import { createSignal, flush } from "solid-js";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { AuthenticatedUser, StudioRegistrationPolicy } from "../api/authClient.ts";
import type {
  CreateStudioRequestPayload,
  RequesterStudioRequest,
} from "../api/studioRequestClient.ts";
import type {
  CancelStudioRequestActionOutcome,
  CreateStudioRequestActionOutcome,
} from "../state/myStudioRequestActions.ts";
import {
  describeStudioRequestPolicyGuidance,
  StudioRequestSection,
} from "./StudioRequestSection.tsx";

const disposers: Array<() => void> = [];

const REQUEST_UUID_1 = "01950000-0000-7000-8000-000000000301";
const REQUEST_UUID_2 = "01950000-0000-7000-8000-000000000302";
const REQUEST_UUID_3 = "01950000-0000-7000-8000-000000000303";
const REQUEST_UUID_4 = "01950000-0000-7000-8000-000000000304";

const REGULAR_USER: AuthenticatedUser = {
  id: "550e8400-e29b-41d4-a716-446655440000",
  displayName: "Ada Lovelace",
  primaryEmail: "ada@example.com",
  onboardingCompleted: true,
  instanceAdmin: false,
};

function makeApprovalPolicy(
  overrides: Partial<StudioRegistrationPolicy> = {},
): StudioRegistrationPolicy {
  return {
    mode: "ADMIN_APPROVAL",
    maxOwnedStudiosPerUser: 3,
    ownedStudioCount: 0,
    canCreateStudio: false,
    maxOpenRequestsPerUser: 1,
    openRequestCount: 0,
    canRequestStudio: true,
    ...overrides,
  };
}

const PENDING_REQUEST: RequesterStudioRequest = {
  name: `studioRequests/${REQUEST_UUID_1}`,
  state: "PENDING",
  displayName: "Emerald Troupe",
  alias: "emerald-troupe",
  description: "Parlour larps.\n<b>Plain text</b>",
  requestNote: "Organizer background.\nLine 2",
  createTime: "2026-12-30T10:00:00Z",
};

function mountSection(options?: {
  readonly user?: AuthenticatedUser;
  readonly studioRegistration?: StudioRegistrationPolicy | (() => StudioRegistrationPolicy);
  readonly usableInviteToken?: string | null;
  readonly requests?: readonly RequesterStudioRequest[];
  readonly nextPageToken?: string;
  readonly requestsLoading?: boolean;
  readonly loadingMore?: boolean;
  readonly requestsError?: string | null;
  readonly cancellingIds?: readonly string[];
  readonly loggingOut?: boolean;
  readonly onRetryRequests?: () => void;
  readonly onLoadMoreRequests?: () => void;
  readonly onCreateRequest?: (
    payload: CreateStudioRequestPayload,
  ) => Promise<CreateStudioRequestActionOutcome>;
  readonly onCancelRequest?: (requestId: string) => Promise<CancelStudioRequestActionOutcome>;
}): HTMLDivElement {
  const container = document.createElement("div");
  document.body.appendChild(container);
  const dispose = render(
    () => (
      <StudioRequestSection
        user={options?.user ?? REGULAR_USER}
        studioRegistration={
          typeof options?.studioRegistration === "function"
            ? options.studioRegistration()
            : (options?.studioRegistration ?? makeApprovalPolicy())
        }
        usableInviteToken={options?.usableInviteToken ?? null}
        requests={options?.requests ?? []}
        nextPageToken={options?.nextPageToken ?? ""}
        requestsLoading={options?.requestsLoading ?? false}
        loadingMore={options?.loadingMore ?? false}
        requestsError={options?.requestsError ?? null}
        cancellingIds={options?.cancellingIds ?? []}
        loggingOut={options?.loggingOut ?? false}
        onRetryRequests={options?.onRetryRequests ?? (() => {})}
        onLoadMoreRequests={options?.onLoadMoreRequests ?? (() => {})}
        onCreateRequest={
          options?.onCreateRequest ??
          (async () => ({
            ok: true,
            studioRequest: PENDING_REQUEST,
            errorDetail: null,
            refreshWarning: null,
          }))
        }
        onCancelRequest={
          options?.onCancelRequest ?? (async () => ({ ok: true, errorDetail: null }))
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

describe("describeStudioRequestPolicyGuidance", () => {
  it("explains ADMIN_APPROVAL review, open-request caps, ownership caps, usable invites, and mode switches", () => {
    expect(
      describeStudioRequestPolicyGuidance(
        { ...REGULAR_USER, onboardingCompleted: false },
        makeApprovalPolicy({ canRequestStudio: false }),
      ),
    ).toBe("Complete account setup before requesting a studio.");

    expect(
      describeStudioRequestPolicyGuidance(
        { ...REGULAR_USER, instanceAdmin: true },
        makeApprovalPolicy({ canRequestStudio: false, canCreateStudio: true }),
      ),
    ).toContain("Instance Admins can create studios directly");

    expect(describeStudioRequestPolicyGuidance(REGULAR_USER, makeApprovalPolicy(), true)).toContain(
      "active invitation link unlocks instant studio creation",
    );

    expect(
      describeStudioRequestPolicyGuidance(
        REGULAR_USER,
        makeApprovalPolicy({ mode: "ADMIN_ONLY", canRequestStudio: false, openRequestCount: 1 }),
      ),
    ).toContain("track or cancel your existing requests");

    expect(describeStudioRequestPolicyGuidance(REGULAR_USER, makeApprovalPolicy())).toContain(
      "Submit a studio request for Instance Admin review",
    );

    expect(
      describeStudioRequestPolicyGuidance(
        REGULAR_USER,
        makeApprovalPolicy({
          canRequestStudio: false,
          ownedStudioCount: 3,
          maxOwnedStudiosPerUser: 3,
        }),
      ),
    ).toContain("reached your studio ownership limit (3 of 3 studios)");

    expect(
      describeStudioRequestPolicyGuidance(
        REGULAR_USER,
        makeApprovalPolicy({
          canRequestStudio: false,
          openRequestCount: 1,
          maxOpenRequestsPerUser: 1,
        }),
      ),
    ).toContain("1 of 1 open request");

    expect(
      describeStudioRequestPolicyGuidance(
        REGULAR_USER,
        makeApprovalPolicy({
          canRequestStudio: false,
          openRequestCount: 2,
          maxOpenRequestsPerUser: 2,
        }),
      ),
    ).toContain("2 of 2 open requests");

    expect(
      describeStudioRequestPolicyGuidance(
        REGULAR_USER,
        makeApprovalPolicy({
          canRequestStudio: false,
          ownedStudioCount: 2,
          maxOwnedStudiosPerUser: 3,
          openRequestCount: 1,
          maxOpenRequestsPerUser: 2,
        }),
      ),
    ).toContain("owned studios (2) and pending requests (1) have reached your limit of 3 studios");
  });
});

describe("StudioRequestSection and RequestStudioForm", () => {
  it("derives live non-UUID alias, validates fields, handles submit errors, and displays submission confirmation", async () => {
    let attempts = 0;
    const onCreateRequest = vi.fn<
      (payload: CreateStudioRequestPayload) => Promise<CreateStudioRequestActionOutcome>
    >(async () => {
      attempts += 1;
      if (attempts === 1) {
        return {
          ok: false,
          studioRequest: null,
          errorDetail: "Studio alias is already reserved.",
        };
      }
      return {
        ok: true,
        studioRequest: PENDING_REQUEST,
        errorDetail: null,
        refreshWarning: "Session quota refresh delayed.",
      };
    });

    const container = mountSection({ onCreateRequest });
    fireEvent.click(getByTestId(container, "request-studio-toggle"));
    flush();

    // Blank submission validates displayName and alias first
    fireEvent.submit(getByTestId(container, "request-studio-form"));
    flush();
    expect(getByTestId(container, "request-studio-display-name-error").textContent).toContain(
      "required",
    );
    expect(getByTestId(container, "request-studio-alias-error").textContent).toContain("required");
    expect(onCreateRequest).not.toHaveBeenCalled();

    // Auto-derives alias from display name until manually edited
    fireEvent.input(getByTestId(container, "request-studio-display-name-input"), {
      target: { value: "123 Emerald Troupe!" },
    });
    flush();
    expect((getByTestId(container, "request-studio-alias-input") as HTMLInputElement).value).toBe(
      "emerald-troupe",
    );
    expect(queryByTestId(container, "request-studio-display-name-error")).toBeNull();
    expect(queryByTestId(container, "request-studio-alias-error")).toBeNull();

    // Rejects leading-digit and UUID-shaped manual aliases and control chars in description / note
    fireEvent.input(getByTestId(container, "request-studio-alias-input"), {
      target: { value: "1emerald-troupe" },
    });
    flush();
    expect(getByTestId(container, "request-studio-alias-error").textContent).toContain(
      "lowercase letter",
    );

    fireEvent.input(getByTestId(container, "request-studio-alias-input"), {
      target: { value: "a50e8400-e29b-41d4-a716-446655440000" },
    });
    flush();
    expect(getByTestId(container, "request-studio-alias-error").textContent).toContain("UUID");

    fireEvent.input(getByTestId(container, "request-studio-alias-input"), {
      target: { value: "emerald-troupe" },
    });
    fireEvent.input(getByTestId(container, "request-studio-description-input"), {
      target: { value: "Bad\tDescription" },
    });
    fireEvent.input(getByTestId(container, "request-studio-note-input"), {
      target: { value: "Bad\tNote" },
    });
    flush();
    fireEvent.submit(getByTestId(container, "request-studio-form"));
    flush();
    expect(getByTestId(container, "request-studio-description-error")).not.toBeNull();
    expect(getByTestId(container, "request-studio-note-error")).not.toBeNull();

    fireEvent.input(getByTestId(container, "request-studio-description-input"), {
      target: { value: "Parlour larps." },
    });
    fireEvent.input(getByTestId(container, "request-studio-note-input"), {
      target: { value: "Organizer background." },
    });
    flush();
    expect(getByTestId(container, "request-studio-note-hint").textContent).toContain(
      "Visible only to Instance Admins and you",
    );

    // First submit returns 409 error
    fireEvent.submit(getByTestId(container, "request-studio-form"));
    await waitFor(() => {
      expect(getByTestId(container, "request-studio-error").textContent).toBe(
        "Studio alias is already reserved.",
      );
    });

    // Second submit succeeds and shows status + soft refresh warning
    fireEvent.submit(getByTestId(container, "request-studio-form"));
    await waitFor(() => {
      expect(queryByTestId(container, "request-studio-form")).toBeNull();
    });
    expect(onCreateRequest).toHaveBeenLastCalledWith({
      displayName: "123 Emerald Troupe!",
      alias: "emerald-troupe",
      description: "Parlour larps.",
      requestNote: "Organizer background.",
    });
    expect(getByTestId(container, "create-studio-request-success").textContent).toContain(
      'Submitted studio request "Emerald Troupe" (emerald-troupe)',
    );
    expect(getByTestId(container, "studio-request-refresh-warning").textContent).toBe(
      "Session quota refresh delayed.",
    );
  });

  it("hides Request a studio toggle when usableInviteToken is present and renders all 4 states without leaking private notes", async () => {
    const invitedContainer = mountSection({
      usableInviteToken: "AbCdEfGhIjKlMnOpQrStUvWxYz0123456789-_AbCdE",
    });
    expect(queryByTestId(invitedContainer, "request-studio-toggle")).toBeNull();
    expect(getByTestId(invitedContainer, "studio-request-policy-guidance").textContent).toContain(
      "active invitation link",
    );

    const onCancelRequest = vi.fn<(requestId: string) => Promise<CancelStudioRequestActionOutcome>>(
      async () => ({
        ok: false,
        errorDetail: "Request was already adjudicated.",
      }),
    );
    const onRetryRequests = vi.fn();
    const onLoadMoreRequests = vi.fn();

    // Even if an untyped object carried privateRejectionReason or decidedByEmail at runtime, requester UI never renders them
    const rejectedWithExtraFields = {
      name: `studioRequests/${REQUEST_UUID_3}`,
      state: "REJECTED" as const,
      displayName: "Crimson Hall",
      alias: "crimson-hall",
      createTime: "2026-12-28T10:00:00Z",
      rejectTime: "2026-12-28T12:00:00Z",
      sharedRejectionReason: "Please include venue safety contact info.",
      privateRejectionReason: "SECRET_INTERNAL_MODERATION_NOTE",
      decidedByEmail: "secret-moderator@example.org",
    } as unknown as RequesterStudioRequest;

    const requests: readonly RequesterStudioRequest[] = [
      PENDING_REQUEST,
      {
        name: `studioRequests/${REQUEST_UUID_2}`,
        state: "APPROVED",
        displayName: "Cobalt Guild",
        alias: "cobalt-guild",
        createTime: "2026-12-29T10:00:00Z",
        approveTime: "2026-12-29T11:00:00Z",
        approvedStudio: "studios/550e8400-e29b-41d4-a716-446655440011",
        approvedStudioAlias: "cobalt-guild",
      },
      rejectedWithExtraFields,
      {
        name: `studioRequests/${REQUEST_UUID_4}`,
        state: "CANCELLED",
        displayName: "Silver Circle",
        alias: "silver-circle",
        createTime: "2026-12-27T10:00:00Z",
        cancelTime: "2026-12-27T10:05:00Z",
      },
    ];

    const container = mountSection({
      studioRegistration: makeApprovalPolicy({ canRequestStudio: false, openRequestCount: 1 }),
      requests,
      nextPageToken: "page-2",
      requestsError: "Transient refresh failure.",
      onCancelRequest,
      onRetryRequests,
      onLoadMoreRequests,
    });

    const items = getAllByTestId(container, "my-studio-request-item");
    expect(items).toHaveLength(4);
    expect(
      getAllByTestId(container, "my-studio-request-state-badge").map((el) => el.textContent),
    ).toEqual(["PENDING", "APPROVED", "REJECTED", "CANCELLED"]);
    expect(getByTestId(container, "my-studio-request-approved-alias").textContent).toBe(
      "cobalt-guild",
    );
    expect(getByTestId(container, "my-studio-request-shared-reason").textContent).toBe(
      "Please include venue safety contact info.",
    );
    expect(getByTestId(container, "my-studio-request-description").querySelector("b")).toBeNull();
    expect(container.textContent).not.toContain("SECRET_INTERNAL_MODERATION_NOTE");
    expect(container.textContent).not.toContain("secret-moderator@example.org");
    expect(queryByTestId(container, "private-admin-note-badge")).toBeNull();

    // Only PENDING item has Cancel request button
    const cancelButtons = getAllByTestId(container, "cancel-studio-request-button");
    expect(cancelButtons).toHaveLength(1);
    fireEvent.click(cancelButtons[0] as HTMLButtonElement);
    await waitFor(() => {
      expect(onCancelRequest).toHaveBeenCalledWith(REQUEST_UUID_1);
      expect(getByTestId(container, "cancel-studio-request-error").textContent).toBe(
        "Request was already adjudicated.",
      );
    });

    fireEvent.click(getByTestId(container, "retry-my-studio-requests-button"));
    expect(onRetryRequests).toHaveBeenCalledTimes(1);

    fireEvent.click(getByTestId(container, "my-studio-requests-next-page-button"));
    expect(onLoadMoreRequests).toHaveBeenCalledTimes(1);
  });

  it("renders create-studio-request-success when onCreateRequest flips canRequestStudio to false before resolving", async () => {
    const [policy, setPolicy] = createSignal<StudioRegistrationPolicy>(
      makeApprovalPolicy({
        maxOpenRequestsPerUser: 1,
        openRequestCount: 0,
        canRequestStudio: true,
      }),
    );
    let containerRef: HTMLDivElement | undefined;
    const onCreateRequest = vi.fn<
      (payload: CreateStudioRequestPayload) => Promise<CreateStudioRequestActionOutcome>
    >(async () => {
      setPolicy(
        makeApprovalPolicy({
          maxOpenRequestsPerUser: 1,
          openRequestCount: 1,
          canRequestStudio: false,
        }),
      );
      flush();
      expect(containerRef).toBeDefined();
      expect(queryByTestId(containerRef as HTMLDivElement, "request-studio-form")).toBeNull();
      return {
        ok: true,
        studioRequest: PENDING_REQUEST,
        errorDetail: null,
        refreshWarning: null,
      };
    });

    const container = mountSection({
      studioRegistration: policy,
      onCreateRequest,
    });
    containerRef = container;

    fireEvent.click(getByTestId(container, "request-studio-toggle"));
    flush();
    expect(getByTestId(container, "request-studio-form")).not.toBeNull();

    fireEvent.input(getByTestId(container, "request-studio-display-name-input"), {
      target: { value: "Emerald Troupe" },
    });
    flush();
    fireEvent.submit(getByTestId(container, "request-studio-form"));

    await waitFor(() => {
      expect(getByTestId(container, "create-studio-request-success").textContent).toContain(
        'Submitted studio request "Emerald Troupe" (emerald-troupe)',
      );
    });
    expect(queryByTestId(container, "request-studio-form")).toBeNull();
    expect(queryByTestId(container, "request-studio-toggle")).toBeNull();
    expect(queryByTestId(container, "studio-request-refresh-warning")).toBeNull();
  });
});
