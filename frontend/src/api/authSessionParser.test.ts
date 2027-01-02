import { describe, expect, it } from "vitest";
import { parseAuthSessionPayload } from "./authClient.ts";

const VALID_USER = {
  id: "550e8400-e29b-41d4-a716-446655440000",
  displayName: "Ada Lovelace",
  primaryEmail: "ada@example.com",
  onboardingCompleted: true,
  instanceAdmin: false,
};

const VALID_POLICY = {
  mode: "SELF_SERVE" as const,
  maxOwnedStudiosPerUser: 3,
  ownedStudioCount: 1,
  canCreateStudio: true,
  maxOpenRequestsPerUser: 1,
  openRequestCount: 0,
  canRequestStudio: false,
};

describe("parseAuthSessionPayload", () => {
  it("maps HTTP 200 unauthenticated payloads with Google login enabled or disabled", () => {
    expect(
      parseAuthSessionPayload(200, true, {
        authenticated: false,
        googleLoginEnabled: true,
      }),
    ).toEqual({
      authenticated: false,
      googleLoginEnabled: true,
      httpStatus: 200,
      errorDetail: null,
    });

    expect(
      parseAuthSessionPayload(200, true, {
        authenticated: false,
        googleLoginEnabled: false,
      }),
    ).toEqual({
      authenticated: false,
      googleLoginEnabled: false,
      httpStatus: 200,
      errorDetail: null,
    });
  });

  it("maps HTTP 200 authenticated payloads with valid user details and studioRegistration policy across all four modes", () => {
    expect(
      parseAuthSessionPayload(200, true, {
        authenticated: true,
        googleLoginEnabled: true,
        user: VALID_USER,
        studioRegistration: VALID_POLICY,
      }),
    ).toEqual({
      authenticated: true,
      googleLoginEnabled: true,
      user: VALID_USER,
      studioRegistration: VALID_POLICY,
      httpStatus: 200,
      errorDetail: null,
    });

    const pendingAdminUser = {
      ...VALID_USER,
      onboardingCompleted: false,
      instanceAdmin: true,
    };
    const adminOnlyPolicy = {
      mode: "ADMIN_ONLY" as const,
      maxOwnedStudiosPerUser: 3,
      ownedStudioCount: 0,
      canCreateStudio: true,
      maxOpenRequestsPerUser: 1,
      openRequestCount: 0,
      canRequestStudio: false,
    };
    expect(
      parseAuthSessionPayload(200, true, {
        authenticated: true,
        googleLoginEnabled: true,
        user: pendingAdminUser,
        studioRegistration: adminOnlyPolicy,
      }),
    ).toEqual({
      authenticated: true,
      googleLoginEnabled: true,
      user: pendingAdminUser,
      studioRegistration: adminOnlyPolicy,
      httpStatus: 200,
      errorDetail: null,
    });

    const inviteOnlyPolicy = {
      mode: "INVITE_ONLY" as const,
      maxOwnedStudiosPerUser: 3,
      ownedStudioCount: 0,
      canCreateStudio: false,
      maxOpenRequestsPerUser: 1,
      openRequestCount: 0,
      canRequestStudio: false,
    };
    expect(
      parseAuthSessionPayload(200, true, {
        authenticated: true,
        googleLoginEnabled: true,
        user: VALID_USER,
        studioRegistration: inviteOnlyPolicy,
      }),
    ).toEqual({
      authenticated: true,
      googleLoginEnabled: true,
      user: VALID_USER,
      studioRegistration: inviteOnlyPolicy,
      httpStatus: 200,
      errorDetail: null,
    });

    const adminApprovalPolicy = {
      mode: "ADMIN_APPROVAL" as const,
      maxOwnedStudiosPerUser: 3,
      ownedStudioCount: 0,
      canCreateStudio: false,
      maxOpenRequestsPerUser: 1,
      openRequestCount: 0,
      canRequestStudio: true,
    };
    expect(
      parseAuthSessionPayload(200, true, {
        authenticated: true,
        googleLoginEnabled: true,
        user: VALID_USER,
        studioRegistration: adminApprovalPolicy,
      }),
    ).toEqual({
      authenticated: true,
      googleLoginEnabled: true,
      user: VALID_USER,
      studioRegistration: adminApprovalPolicy,
      httpStatus: 200,
      errorDetail: null,
    });
  });

  it("degrades safely on non-200 status or malformed session payloads", () => {
    const cases: Array<[number, boolean, unknown]> = [
      [500, false, { authenticated: false, googleLoginEnabled: true }],
      [200, true, null],
      [200, true, { authenticated: "yes", googleLoginEnabled: true }],
      [200, true, { authenticated: true, googleLoginEnabled: true }],
      [200, true, { authenticated: true, googleLoginEnabled: true, user: VALID_USER }],
      [
        200,
        true,
        {
          authenticated: true,
          googleLoginEnabled: true,
          user: null,
          studioRegistration: VALID_POLICY,
        },
      ],
      [
        200,
        true,
        {
          authenticated: true,
          googleLoginEnabled: true,
          user: { id: "1" },
          studioRegistration: VALID_POLICY,
        },
      ],
      [
        200,
        true,
        {
          authenticated: true,
          googleLoginEnabled: true,
          user: {
            id: " ",
            displayName: "Ada",
            primaryEmail: "ada@example.com",
            onboardingCompleted: true,
            instanceAdmin: false,
          },
          studioRegistration: VALID_POLICY,
        },
      ],
      [
        200,
        true,
        {
          authenticated: true,
          googleLoginEnabled: true,
          user: {
            id: VALID_USER.id,
            displayName: "",
            primaryEmail: "ada@example.com",
            onboardingCompleted: true,
            instanceAdmin: false,
          },
          studioRegistration: VALID_POLICY,
        },
      ],
      [
        200,
        true,
        {
          authenticated: true,
          googleLoginEnabled: true,
          user: {
            id: VALID_USER.id,
            displayName: "Ada",
            primaryEmail: 123,
            onboardingCompleted: true,
            instanceAdmin: false,
          },
          studioRegistration: VALID_POLICY,
        },
      ],
      [
        200,
        true,
        {
          authenticated: true,
          googleLoginEnabled: true,
          user: {
            id: VALID_USER.id,
            displayName: "Ada",
            primaryEmail: "ada@example.com",
            onboardingCompleted: true,
          },
          studioRegistration: VALID_POLICY,
        },
      ],
      [
        200,
        true,
        {
          authenticated: true,
          googleLoginEnabled: true,
          user: {
            id: VALID_USER.id,
            displayName: "Ada",
            primaryEmail: "ada@example.com",
            onboardingCompleted: "true",
            instanceAdmin: false,
          },
          studioRegistration: VALID_POLICY,
        },
      ],
      [
        200,
        true,
        {
          authenticated: true,
          googleLoginEnabled: true,
          user: {
            ...VALID_USER,
            instanceAdmin: "yes",
          },
          studioRegistration: VALID_POLICY,
        },
      ],
      [
        200,
        true,
        {
          authenticated: true,
          googleLoginEnabled: true,
          user: VALID_USER,
          studioRegistration: null,
        },
      ],
      [
        200,
        true,
        {
          authenticated: true,
          googleLoginEnabled: true,
          user: VALID_USER,
          studioRegistration: [],
        },
      ],
      [
        200,
        true,
        {
          authenticated: true,
          googleLoginEnabled: true,
          user: VALID_USER,
          studioRegistration: { mode: "ADMIN_ONLY" },
        },
      ],
      [
        200,
        true,
        {
          authenticated: true,
          googleLoginEnabled: true,
          user: VALID_USER,
          studioRegistration: { ...VALID_POLICY, mode: "UNKNOWN_MODE" },
        },
      ],
      [
        200,
        true,
        {
          authenticated: true,
          googleLoginEnabled: true,
          user: VALID_USER,
          studioRegistration: { ...VALID_POLICY, maxOwnedStudiosPerUser: 0 },
        },
      ],
      [
        200,
        true,
        {
          authenticated: true,
          googleLoginEnabled: true,
          user: VALID_USER,
          studioRegistration: { ...VALID_POLICY, maxOwnedStudiosPerUser: 1.5 },
        },
      ],
      [
        200,
        true,
        {
          authenticated: true,
          googleLoginEnabled: true,
          user: VALID_USER,
          studioRegistration: { ...VALID_POLICY, ownedStudioCount: -1 },
        },
      ],
      [
        200,
        true,
        {
          authenticated: true,
          googleLoginEnabled: true,
          user: VALID_USER,
          studioRegistration: { ...VALID_POLICY, canCreateStudio: "true" },
        },
      ],
      [
        200,
        true,
        {
          authenticated: true,
          googleLoginEnabled: true,
          user: VALID_USER,
          studioRegistration: { ...VALID_POLICY, maxOpenRequestsPerUser: 0 },
        },
      ],
      [
        200,
        true,
        {
          authenticated: true,
          googleLoginEnabled: true,
          user: VALID_USER,
          studioRegistration: { ...VALID_POLICY, openRequestCount: -1 },
        },
      ],
      [
        200,
        true,
        {
          authenticated: true,
          googleLoginEnabled: true,
          user: VALID_USER,
          studioRegistration: { ...VALID_POLICY, canRequestStudio: "false" },
        },
      ],
      [
        200,
        true,
        {
          authenticated: true,
          googleLoginEnabled: true,
          user: VALID_USER,
          studioRegistration: {
            mode: "SELF_SERVE",
            maxOwnedStudiosPerUser: 3,
            ownedStudioCount: 0,
            canCreateStudio: true,
          },
        },
      ],
    ];

    for (const [status, ok, body] of cases) {
      expect(parseAuthSessionPayload(status, ok, body)).toEqual({
        authenticated: false,
        googleLoginEnabled: false,
        httpStatus: status,
        errorDetail: "Received an unexpected response from the authentication service.",
      });
    }
  });
});
