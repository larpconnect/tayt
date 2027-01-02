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
import type { AuthenticatedUser, StudioRegistrationPolicy } from "../api/authClient.ts";
import type { CreateStudioRequest, Studio } from "../api/studioClient.ts";
import type { CreateStudioActionOutcome } from "../state/studioSessionActions.ts";
import { buildCreateStudioRequest } from "./studioFormValidation.ts";
import { describeStudioRegistrationStatus, StudiosSection } from "./StudiosSection.tsx";

const disposers: Array<() => void> = [];

const REGULAR_USER: AuthenticatedUser = {
  id: "550e8400-e29b-41d4-a716-446655440000",
  displayName: "Ada Lovelace",
  primaryEmail: "ada@example.com",
  onboardingCompleted: true,
  instanceAdmin: false,
};

const UNONBOARDED_USER: AuthenticatedUser = {
  ...REGULAR_USER,
  onboardingCompleted: false,
};

const INSTANCE_ADMIN_USER: AuthenticatedUser = {
  ...REGULAR_USER,
  instanceAdmin: true,
};

const SAMPLE_STUDIO: Studio = {
  name: "studios/550e8400-e29b-41d4-a716-446655440010",
  alias: "emerald-troupe",
  displayName: "Emerald Troupe",
  description: "Pacific Northwest parlour larps.\n<b>Not HTML</b>",
  viewerIsStudioAdmin: true,
  createTime: "2026-12-28T18:00:00Z",
  updateTime: "2026-12-28T18:00:00Z",
};

function makePolicy(overrides: Partial<StudioRegistrationPolicy> = {}): StudioRegistrationPolicy {
  return {
    mode: "SELF_SERVE",
    maxOwnedStudiosPerUser: 3,
    ownedStudioCount: 0,
    canCreateStudio: true,
    maxOpenRequestsPerUser: 1,
    openRequestCount: 0,
    canRequestStudio: false,
    ...overrides,
  };
}

function mountStudios(options?: {
  readonly user?: AuthenticatedUser;
  readonly studioRegistration?: StudioRegistrationPolicy;
  readonly usableInviteToken?: string | null;
  readonly studios?: readonly Studio[];
  readonly studiosLoading?: boolean;
  readonly studiosError?: string | null;
  readonly loggingOut?: boolean;
  readonly onRetryStudios?: () => void;
  readonly onCreateStudio?: (payload: CreateStudioRequest) => Promise<CreateStudioActionOutcome>;
}): HTMLDivElement {
  const container = document.createElement("div");
  document.body.appendChild(container);
  const dispose = render(
    () => (
      <StudiosSection
        user={options?.user ?? REGULAR_USER}
        studioRegistration={options?.studioRegistration ?? makePolicy()}
        usableInviteToken={options?.usableInviteToken ?? null}
        studios={options?.studios ?? []}
        studiosLoading={options?.studiosLoading ?? false}
        studiosError={options?.studiosError ?? null}
        loggingOut={options?.loggingOut ?? false}
        onRetryStudios={options?.onRetryStudios ?? (() => {})}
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

describe("describeStudioRegistrationStatus", () => {
  it("guards un-onboarded users explicitly so quota-exhausted messaging is never shown", () => {
    expect(
      describeStudioRegistrationStatus(UNONBOARDED_USER, makePolicy({ canCreateStudio: false })),
    ).toBe("Complete account setup before creating a studio.");

    expect(
      describeStudioRegistrationStatus(
        { ...INSTANCE_ADMIN_USER, onboardingCompleted: false },
        makePolicy({ mode: "ADMIN_ONLY", canCreateStudio: false }),
      ),
    ).toBe("Complete account setup before creating a studio.");
  });

  it("describes ADMIN_APPROVAL requestable, pending-request, ownership-cap, and combined-cap states", () => {
    expect(
      describeStudioRegistrationStatus(
        REGULAR_USER,
        makePolicy({
          mode: "ADMIN_APPROVAL",
          canCreateStudio: false,
          canRequestStudio: true,
        }),
      ),
    ).toBe("Creating studios requires Instance Admin approval. Submit a studio request below.");

    expect(
      describeStudioRegistrationStatus(
        REGULAR_USER,
        makePolicy({
          mode: "ADMIN_APPROVAL",
          canCreateStudio: false,
          canRequestStudio: false,
          openRequestCount: 1,
          maxOpenRequestsPerUser: 1,
        }),
      ),
    ).toBe(
      "Creating studios requires Instance Admin approval. Your pending studio request is awaiting review.",
    );

    expect(
      describeStudioRegistrationStatus(
        REGULAR_USER,
        makePolicy({
          mode: "ADMIN_APPROVAL",
          canCreateStudio: false,
          canRequestStudio: false,
          ownedStudioCount: 3,
          maxOwnedStudiosPerUser: 3,
        }),
      ),
    ).toBe("You have reached your studio limit (3 of 3 studios).");

    expect(
      describeStudioRegistrationStatus(
        REGULAR_USER,
        makePolicy({
          mode: "ADMIN_APPROVAL",
          canCreateStudio: false,
          canRequestStudio: false,
          ownedStudioCount: 2,
          maxOwnedStudiosPerUser: 3,
          openRequestCount: 1,
          maxOpenRequestsPerUser: 2,
        }),
      ),
    ).toBe("Creating studios requires Instance Admin approval (2 owned, 1 pending of 3 studios).");
  });
});

describe("StudiosSection", () => {
  it("hides Create studio toggle and shows setup-required guidance if rendered while un-onboarded", () => {
    const container = mountStudios({
      user: UNONBOARDED_USER,
      studioRegistration: makePolicy(),
    });

    expect(getByTestId(container, "studio-registration-status").textContent).toBe(
      "Complete account setup before creating a studio.",
    );
    expect(queryByTestId(container, "create-studio-toggle")).toBeNull();
    expect(queryByTestId(container, "create-studio-form")).toBeNull();
  });

  it("renders ADMIN_ONLY restriction guidance without Create studio toggle for regular users", () => {
    const container = mountStudios({
      user: REGULAR_USER,
      studioRegistration: makePolicy({ mode: "ADMIN_ONLY", canCreateStudio: false }),
      studios: [],
    });

    expect(getByTestId(container, "studio-registration-status").textContent).toContain(
      "restricted to Instance Admins",
    );
    expect(queryByTestId(container, "create-studio-toggle")).toBeNull();
    expect(queryByTestId(container, "create-studio-form")).toBeNull();
    expect(getByTestId(container, "studios-empty").textContent).toContain(
      "do not own any studios yet",
    );
  });

  it("renders SELF_SERVE quota-reached guidance and lists owned studios safely", () => {
    const container = mountStudios({
      user: REGULAR_USER,
      studioRegistration: makePolicy({
        mode: "SELF_SERVE",
        maxOwnedStudiosPerUser: 3,
        ownedStudioCount: 3,
        canCreateStudio: false,
      }),
      studios: [SAMPLE_STUDIO],
    });

    expect(getByTestId(container, "studio-registration-status").textContent).toContain(
      "3 of 3 studios",
    );
    expect(queryByTestId(container, "create-studio-toggle")).toBeNull();
    expect(queryByTestId(container, "studios-empty")).toBeNull();

    const items = getAllByTestId(container, "studio-list-item");
    expect(items).toHaveLength(1);
    expect(getByTestId(container, "studio-display-name").textContent).toBe("Emerald Troupe");
    expect(getByTestId(container, "studio-alias").textContent).toBe("emerald-troupe");
    const desc = getByTestId(container, "studio-description");
    expect(desc.className).toContain("whitespace-pre-line");
    expect(desc.textContent).toBe("Pacific Northwest parlour larps.\n<b>Not HTML</b>");
    expect(desc.querySelector("b")).toBeNull();
  });

  it("renders loading and error states with Retry button", () => {
    const onRetryStudios = vi.fn();
    const loadingContainer = mountStudios({ studiosLoading: true });
    expect(getByTestId(loadingContainer, "studios-loading").textContent).toContain(
      "Loading your studios",
    );

    const errorContainer = mountStudios({
      studiosError: "Studios service unavailable.",
      onRetryStudios,
    });
    expect(getByTestId(errorContainer, "studios-error").textContent).toBe(
      "Studios service unavailable.",
    );
    fireEvent.click(getByTestId(errorContainer, "retry-studios-button"));
    expect(onRetryStudios).toHaveBeenCalledTimes(1);
  });

  it("displays both creation confirmation and soft refresh warning when metadata refresh fails, and clears both on toggle", async () => {
    const container = mountStudios({
      user: REGULAR_USER,
      studioRegistration: makePolicy({ ownedStudioCount: 1 }),
      onCreateStudio: async () => ({
        ok: true,
        studio: SAMPLE_STUDIO,
        errorDetail: null,
        refreshWarning:
          "Studio quota and session metadata could not be refreshed automatically. Refresh the page if your studio limit looks out of date.",
      }),
    });

    expect(getByTestId(container, "studio-registration-status").textContent).toContain(
      "1 of 3 studios used",
    );

    fireEvent.click(getByTestId(container, "create-studio-toggle"));
    flush();
    fireEvent.input(getByTestId(container, "studio-display-name-input"), {
      target: { value: "Emerald Troupe" },
    });
    flush();
    fireEvent.submit(getByTestId(container, "create-studio-form"));

    await waitFor(() => {
      expect(queryByTestId(container, "create-studio-form")).toBeNull();
    });

    expect(getByTestId(container, "create-studio-success").textContent).toBe(
      'Created studio "Emerald Troupe" (emerald-troupe).',
    );
    expect(getByTestId(container, "studio-refresh-warning").textContent).toContain(
      "Studio quota and session metadata could not be refreshed automatically.",
    );

    fireEvent.click(getByTestId(container, "create-studio-toggle"));
    flush();
    expect(queryByTestId(container, "create-studio-success")).toBeNull();
    expect(queryByTestId(container, "studio-refresh-warning")).toBeNull();
  });

  it("shows Instance Admin status and closes form on Cancel", () => {
    const container = mountStudios({
      user: INSTANCE_ADMIN_USER,
      studioRegistration: makePolicy({
        mode: "ADMIN_ONLY",
        ownedStudioCount: 4,
        canCreateStudio: true,
      }),
    });

    expect(getByTestId(container, "studio-registration-status").textContent).toContain(
      "Instance Admin access",
    );

    fireEvent.click(getByTestId(container, "create-studio-toggle"));
    flush();
    expect(getByTestId(container, "create-studio-form")).not.toBeNull();
    expect(getByTestId(container, "studio-owner-email-input")).not.toBeNull();

    fireEvent.click(getByTestId(container, "cancel-create-studio-button"));
    flush();
    expect(queryByTestId(container, "create-studio-form")).toBeNull();
  });

  it("renders INVITE_ONLY guidance for uninvited regular users and unlocks studio creation when usableInviteToken is present", async () => {
    const validToken = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijk012345";
    expect(
      buildCreateStudioRequest(
        "Invited Guild",
        "invited-guild",
        "",
        "director@example.org",
        true,
        `  ${validToken}  `,
      ),
    ).toEqual({
      displayName: "Invited Guild",
      alias: "invited-guild",
      inviteToken: validToken,
    });
    const inviteOnlyPolicy: StudioRegistrationPolicy = makePolicy({
      mode: "INVITE_ONLY",
      canCreateStudio: false,
    });

    const blockedContainer = mountStudios({
      user: REGULAR_USER,
      studioRegistration: inviteOnlyPolicy,
    });
    expect(
      getByTestId(blockedContainer, "studio-registration-status").textContent?.toLowerCase(),
    ).toContain("invitation");
    expect(queryByTestId(blockedContainer, "create-studio-toggle")).toBeNull();

    const unonboardedInvited = mountStudios({
      user: UNONBOARDED_USER,
      studioRegistration: inviteOnlyPolicy,
      usableInviteToken: validToken,
    });
    expect(queryByTestId(unonboardedInvited, "create-studio-toggle")).toBeNull();

    const onCreateStudio = vi.fn<
      (payload: CreateStudioRequest) => Promise<CreateStudioActionOutcome>
    >(async () => ({
      ok: true,
      studio: SAMPLE_STUDIO,
      errorDetail: null,
    }));
    const unlockedContainer = mountStudios({
      user: REGULAR_USER,
      studioRegistration: inviteOnlyPolicy,
      usableInviteToken: validToken,
      onCreateStudio,
    });
    expect(
      getByTestId(unlockedContainer, "studio-registration-status").textContent?.toLowerCase(),
    ).toContain("invitation");
    fireEvent.click(getByTestId(unlockedContainer, "create-studio-toggle"));
    flush();
    expect(queryByTestId(unlockedContainer, "studio-owner-email-input")).toBeNull();
    fireEvent.input(getByTestId(unlockedContainer, "studio-display-name-input"), {
      target: { value: "Emerald Troupe" },
    });
    flush();
    fireEvent.submit(getByTestId(unlockedContainer, "create-studio-form"));

    await waitFor(() => {
      expect(onCreateStudio).toHaveBeenCalledWith({
        displayName: "Emerald Troupe",
        alias: "emerald-troupe",
        inviteToken: validToken,
      });
    });
  });
});
