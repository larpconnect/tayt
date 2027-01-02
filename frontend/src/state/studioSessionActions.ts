import {
  type AuthenticatedUser,
  fetchAuthSession,
  type StudioRegistrationPolicy,
} from "../api/authClient.ts";
import type { RequestTracker } from "../api/requestTracker.ts";
import {
  type CreateStudioRequest,
  createStudio,
  listMyStudios,
  type Studio,
} from "../api/studioClient.ts";
import type { AuthenticatedSessionState } from "./sessionController.ts";

const SESSION_METADATA_REFRESH_WARNING =
  "Studio quota and session metadata could not be refreshed automatically. Refresh the page if your studio limit looks out of date.";

export type CreateStudioActionOutcome =
  | {
      readonly ok: true;
      readonly studio: Studio;
      readonly errorDetail: null;
      readonly refreshWarning?: string | null;
    }
  | {
      readonly ok: false;
      readonly studio: null;
      readonly errorDetail: string | null;
    };

export interface StudioActionsContext {
  readonly tracker: RequestTracker;
  readonly getFetchImpl: () => typeof fetch | undefined;
  readonly updateAuthenticatedSession: (
    generation: number,
    updater: (current: AuthenticatedSessionState) => AuthenticatedSessionState,
  ) => void;
  readonly expireAuthenticatedSession: (generation: number, notice: string) => void;
  readonly onInviteRedeemed: (generation: number, inviteToken: string) => void;
  readonly onInviteRedemptionRejected: (generation: number, inviteToken: string) => Promise<void>;
}

export function mergeCreatedStudio(studios: readonly Studio[], created: Studio): readonly Studio[] {
  if (!created.viewerIsStudioAdmin || studios.some((item) => item.name === created.name)) {
    return studios;
  }
  return [...studios, created];
}

export function canCreateAfterOnboarding(
  user: AuthenticatedUser,
  policy: StudioRegistrationPolicy,
): boolean {
  return (
    user.instanceAdmin ||
    (policy.mode === "SELF_SERVE" && policy.ownedStudioCount < policy.maxOwnedStudiosPerUser)
  );
}

export function canRequestAfterOnboarding(
  user: AuthenticatedUser,
  policy: StudioRegistrationPolicy,
): boolean {
  return (
    !user.instanceAdmin &&
    policy.mode === "ADMIN_APPROVAL" &&
    policy.openRequestCount < policy.maxOpenRequestsPerUser &&
    policy.ownedStudioCount + policy.openRequestCount < policy.maxOwnedStudiosPerUser
  );
}

export function createStudioSessionActions(context: StudioActionsContext) {
  const loadMyStudios = async (generation: number): Promise<void> => {
    context.updateAuthenticatedSession(generation, (current) => ({
      ...current,
      studiosLoading: true,
      studiosError: null,
    }));
    const request = context.tracker.startRequest(generation);
    try {
      const result = await listMyStudios(context.getFetchImpl(), request.controller.signal);
      if (result.ok) {
        context.updateAuthenticatedSession(generation, (current) => ({
          ...current,
          studios: result.data,
          studiosLoading: false,
          studiosError: null,
          studiosLoaded: true,
        }));
      } else if (result.httpStatus === 401) {
        context.expireAuthenticatedSession(generation, result.errorDetail);
      } else {
        context.updateAuthenticatedSession(generation, (current) => ({
          ...current,
          studiosLoading: false,
          studiosError: result.errorDetail,
        }));
      }
    } finally {
      context.tracker.finishRequest(request);
    }
  };

  const refreshSessionMetadata = async (generation: number): Promise<string | null> => {
    const request = context.tracker.startRequest(generation);
    try {
      const session = await fetchAuthSession(context.getFetchImpl(), request.controller.signal);
      if (!context.tracker.isCurrentGeneration(generation)) {
        return null;
      }
      if (session.authenticated) {
        context.updateAuthenticatedSession(generation, (current) => ({
          ...current,
          googleLoginEnabled: session.googleLoginEnabled,
          user: session.user,
          studioRegistration: session.studioRegistration,
        }));
        return null;
      }
      if (session.httpStatus === 200 && session.errorDetail === null) {
        context.expireAuthenticatedSession(generation, "Your session has expired.");
        return null;
      }
      return SESSION_METADATA_REFRESH_WARNING;
    } finally {
      context.tracker.finishRequest(request);
    }
  };

  const handleCreateStudio = async (
    payload: CreateStudioRequest,
  ): Promise<CreateStudioActionOutcome> => {
    const generation = context.tracker.currentGeneration();
    const request = context.tracker.startRequest(generation);
    try {
      const result = await createStudio(payload, context.getFetchImpl(), request.controller.signal);
      if (!context.tracker.isCurrentGeneration(generation)) {
        return { ok: false, studio: null, errorDetail: null };
      }
      if (result.ok) {
        if (payload.inviteToken !== undefined) {
          context.onInviteRedeemed(generation, payload.inviteToken);
        }
        context.updateAuthenticatedSession(generation, (current) => ({
          ...current,
          studios: mergeCreatedStudio(current.studios, result.data),
          studiosError: null,
        }));
        const [, refreshWarning] = await Promise.all([
          loadMyStudios(generation),
          refreshSessionMetadata(generation),
        ]);
        if (!context.tracker.isCurrentGeneration(generation)) {
          return { ok: false, studio: null, errorDetail: null };
        }
        return { ok: true, studio: result.data, errorDetail: null, refreshWarning };
      }
      if (result.httpStatus === 401) {
        context.expireAuthenticatedSession(generation, result.errorDetail);
      } else if (
        payload.inviteToken !== undefined &&
        (result.httpStatus === 403 || result.httpStatus === 404 || result.httpStatus === 409)
      ) {
        await context.onInviteRedemptionRejected(generation, payload.inviteToken);
      }
      return { ok: false, studio: null, errorDetail: result.errorDetail };
    } finally {
      context.tracker.finishRequest(request);
    }
  };

  return {
    loadMyStudios,
    refreshSessionMetadata,
    handleCreateStudio,
  };
}
