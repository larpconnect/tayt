import { createSignal } from "solid-js";
import type { RequestTracker } from "../api/requestTracker.ts";
import { inspectStudioInvite } from "../api/studioInviteClient.ts";
import {
  capturePendingStudioInviteFromHash,
  capturePendingStudioInviteOnBoot,
  clearPendingStudioInviteToken,
  readPendingStudioInviteToken,
} from "../api/studioInviteStorage.ts";
import {
  type AdminStudioInvitesState,
  type CreateStudioInviteActionOutcome,
  createAdminStudioInviteActions,
  INITIAL_ADMIN_STUDIO_INVITES_STATE,
  type MintedStudioInvite,
  type RevokeStudioInviteActionOutcome,
} from "./adminStudioInviteActions.ts";
import type { SessionViewState } from "./sessionController.ts";

export {
  type AdminStudioInvitesState,
  type CreateStudioInviteActionOutcome,
  INITIAL_ADMIN_STUDIO_INVITES_STATE,
  type MintedStudioInvite,
  type RevokeStudioInviteActionOutcome,
};

export type PendingStudioInviteStatus =
  | "pending-auth"
  | "pending-onboarding"
  | "inspecting"
  | "USABLE"
  | "EMAIL_MISMATCH"
  | "EXPIRED"
  | "ALREADY_REDEEMED"
  | "REVOKED"
  | "INVALID_TOKEN"
  | "ERROR";

export interface PendingStudioInviteState {
  readonly status: PendingStudioInviteStatus;
  readonly token: string | null;
  readonly expireTime: string | null;
  readonly errorDetail: string | null;
  readonly persisted: boolean;
}

export interface StudioInviteActionsContext {
  readonly tracker: RequestTracker;
  readonly getFetchImpl: () => typeof fetch | undefined;
  readonly getSessionState: () => SessionViewState;
  readonly expireAuthenticatedSession: (generation: number, notice: string) => void;
}

function createInitialPendingInvite(): PendingStudioInviteState | null {
  const boot = capturePendingStudioInviteOnBoot();
  if (boot.kind === "token") {
    return {
      status: "pending-auth",
      token: boot.token,
      expireTime: null,
      errorDetail: null,
      persisted: boot.persisted,
    };
  }
  if (boot.kind === "malformed") {
    return {
      status: "INVALID_TOKEN",
      token: null,
      expireTime: null,
      errorDetail: null,
      persisted: true,
    };
  }
  return null;
}

export function createStudioInviteSessionActions(context: StudioInviteActionsContext) {
  const [pendingStudioInvite, setPendingStudioInvite] =
    createSignal<PendingStudioInviteState | null>(createInitialPendingInvite());
  const adminActions = createAdminStudioInviteActions(context);
  let inspectSequence = 0;

  const transitionTokenStatus = (status: "pending-auth" | "pending-onboarding"): void => {
    setPendingStudioInvite((current) =>
      current !== null && current.token !== null
        ? {
            status,
            token: current.token,
            expireTime: null,
            errorDetail: null,
            persisted: current.persisted,
          }
        : current,
    );
  };

  const clearPendingInvite = (): void => {
    inspectSequence += 1;
    clearPendingStudioInviteToken();
    setPendingStudioInvite(null);
  };

  const inspectPendingInvite = async (
    generation: number,
    token: string,
    persisted: boolean,
    quiet = false,
  ): Promise<void> => {
    inspectSequence += 1;
    const requestInspectSequence = inspectSequence;
    if (!quiet) {
      setPendingStudioInvite({
        status: "inspecting",
        token,
        expireTime: null,
        errorDetail: null,
        persisted,
      });
    }
    const request = context.tracker.startRequest(generation);
    try {
      const result = await inspectStudioInvite(
        { inviteToken: token },
        context.getFetchImpl(),
        request.controller.signal,
      );
      if (
        requestInspectSequence !== inspectSequence ||
        !context.tracker.isCurrentGeneration(generation) ||
        pendingStudioInvite()?.token !== token
      ) {
        return;
      }
      if (result.ok) {
        if (result.data.status === "USABLE") {
          setPendingStudioInvite({
            status: "USABLE",
            token,
            expireTime: result.data.expireTime,
            errorDetail: null,
            persisted,
          });
        } else if (result.data.status === "EMAIL_MISMATCH") {
          setPendingStudioInvite({
            status: "EMAIL_MISMATCH",
            token,
            expireTime: null,
            errorDetail: null,
            persisted,
          });
        } else {
          clearPendingStudioInviteToken();
          setPendingStudioInvite({
            status: result.data.status,
            token: null,
            expireTime: null,
            errorDetail: null,
            persisted: true,
          });
        }
      } else if (result.httpStatus === 401) {
        context.expireAuthenticatedSession(generation, result.errorDetail);
      } else if (!quiet) {
        setPendingStudioInvite({
          status: "ERROR",
          token,
          expireTime: null,
          errorDetail: result.errorDetail,
          persisted,
        });
      }
    } finally {
      context.tracker.finishRequest(request);
    }
  };

  const reinspectPendingInviteQuietly = (generation: number, token: string): Promise<void> => {
    const pending = pendingStudioInvite();
    if (!context.tracker.isCurrentGeneration(generation) || pending?.token !== token) {
      return Promise.resolve();
    }
    return inspectPendingInvite(generation, token, pending.persisted, true);
  };

  const onInviteRedeemed = (generation: number, redeemedToken: string): void => {
    if (pendingStudioInvite()?.token === redeemedToken) {
      clearPendingInvite();
    }
    const current = context.getSessionState();
    if (
      current.kind === "authenticated" &&
      current.user.onboardingCompleted &&
      current.user.instanceAdmin &&
      !current.loggingOut
    ) {
      void adminActions.loadStudioInvites(generation);
    }
  };

  const handleHashChange = (): void => {
    const captured = capturePendingStudioInviteFromHash();
    if (captured.kind === "none") {
      return;
    }
    inspectSequence += 1;
    if (captured.kind === "malformed") {
      setPendingStudioInvite({
        status: "INVALID_TOKEN",
        token: null,
        expireTime: null,
        errorDetail: null,
        persisted: true,
      });
      return;
    }
    const current = context.getSessionState();
    if (
      current.kind === "authenticated" &&
      current.user.onboardingCompleted &&
      !current.loggingOut
    ) {
      void inspectPendingInvite(
        context.tracker.currentGeneration(),
        captured.token,
        captured.persisted,
      );
      return;
    }
    const status =
      current.kind === "authenticated" && !current.user.onboardingCompleted
        ? "pending-onboarding"
        : "pending-auth";
    setPendingStudioInvite({
      status,
      token: captured.token,
      expireTime: null,
      errorDetail: null,
      persisted: captured.persisted,
    });
  };

  const syncForUnauthenticated = (): void => {
    inspectSequence += 1;
    adminActions.resetAdminInvites();
    transitionTokenStatus("pending-auth");
  };

  const syncForOnboarding = (): void => {
    inspectSequence += 1;
    adminActions.resetAdminInvites();
    transitionTokenStatus("pending-onboarding");
  };

  const syncForWorkspace = (generation: number, isInstanceAdmin: boolean): void => {
    const pending = pendingStudioInvite();
    if (pending !== null && pending.token !== null) {
      void inspectPendingInvite(generation, pending.token, pending.persisted);
    }
    if (isInstanceAdmin) {
      void adminActions.loadStudioInvites(generation);
    } else {
      adminActions.resetAdminInvites();
    }
  };

  const onSessionExpired = (): void => {
    inspectSequence += 1;
    adminActions.resetAdminInvites();
    transitionTokenStatus("pending-auth");
  };

  const onLogoutSucceeded = (preservePendingInvite: boolean): void => {
    inspectSequence += 1;
    adminActions.resetAdminInvites();
    if (preservePendingInvite) {
      const currentPending = pendingStudioInvite();
      const token = currentPending?.token ?? readPendingStudioInviteToken();
      const persisted = currentPending?.persisted ?? true;
      setPendingStudioInvite(
        token !== null
          ? {
              status: "pending-auth",
              token,
              expireTime: null,
              errorDetail: null,
              persisted,
            }
          : null,
      );
      return;
    }
    clearPendingInvite();
  };

  const onLogoutFailed = (
    generation: number,
    wasInspecting: boolean,
    shouldReloadAdminInvites: boolean,
  ): void => {
    const current = context.getSessionState();
    const pending = pendingStudioInvite();
    if (
      current.kind === "authenticated" &&
      current.user.onboardingCompleted &&
      pending !== null &&
      pending.token !== null &&
      (wasInspecting || pending.status === "pending-auth")
    ) {
      void inspectPendingInvite(generation, pending.token, pending.persisted);
    }
    if (shouldReloadAdminInvites) {
      void adminActions.loadStudioInvites(generation);
    }
  };

  const handleDismissPendingInvite = (): void => {
    clearPendingInvite();
  };

  const handleRetryInspectInvite = (): void => {
    const current = context.getSessionState();
    const pending = pendingStudioInvite();
    if (
      current.kind !== "authenticated" ||
      !current.user.onboardingCompleted ||
      current.loggingOut ||
      pending === null ||
      pending.status !== "ERROR" ||
      pending.token === null
    ) {
      return;
    }
    void inspectPendingInvite(
      context.tracker.currentGeneration(),
      pending.token,
      pending.persisted,
    );
  };

  return {
    pendingStudioInvite,
    adminStudioInvites: adminActions.adminStudioInvites,
    resetAdminInvites: adminActions.resetAdminInvites,
    clearPendingInvite,
    onInviteRedeemed,
    reinspectPendingInviteQuietly,
    handleHashChange,
    syncForUnauthenticated,
    syncForOnboarding,
    syncForWorkspace,
    onSessionExpired,
    onLogoutStarted: adminActions.clearInFlightAdminRequests,
    onLogoutSucceeded,
    onLogoutFailed,
    handleDismissPendingInvite,
    handleRetryInspectInvite,
    handleRetryStudioInvites: adminActions.handleRetryStudioInvites,
    handleLoadNextStudioInvitesPage: adminActions.handleLoadNextStudioInvitesPage,
    handleCreateStudioInvite: adminActions.handleCreateStudioInvite,
    handleRevokeStudioInvite: adminActions.handleRevokeStudioInvite,
    handleDismissMintedInvite: adminActions.handleDismissMintedInvite,
  };
}
