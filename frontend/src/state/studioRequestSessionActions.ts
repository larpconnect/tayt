import type { AuthenticatedUser, StudioRegistrationPolicy } from "../api/authClient.ts";
import type { RequestTracker } from "../api/requestTracker.ts";
import {
  type AdminStudioRequestFilter,
  type AdminStudioRequestsState,
  createAdminStudioRequestActions,
  INITIAL_ADMIN_STUDIO_REQUESTS_STATE,
  type ModerateStudioRequestActionOutcome,
} from "./adminStudioRequestActions.ts";
import {
  type CancelStudioRequestActionOutcome,
  type CreateStudioRequestActionOutcome,
  createMyStudioRequestActions,
  INITIAL_MY_STUDIO_REQUESTS_STATE,
  type MyStudioRequestsState,
  shouldLoadMyStudioRequestsOnBoot,
  shouldRenderStudioRequestSection,
} from "./myStudioRequestActions.ts";
import type { SessionViewState } from "./sessionController.ts";

export {
  type AdminStudioRequestFilter,
  type AdminStudioRequestsState,
  type CancelStudioRequestActionOutcome,
  type CreateStudioRequestActionOutcome,
  INITIAL_ADMIN_STUDIO_REQUESTS_STATE,
  INITIAL_MY_STUDIO_REQUESTS_STATE,
  type ModerateStudioRequestActionOutcome,
  type MyStudioRequestsState,
  shouldLoadMyStudioRequestsOnBoot,
  shouldRenderStudioRequestSection,
};

export interface StudioRequestSessionActionsContext {
  readonly tracker: RequestTracker;
  readonly getFetchImpl: () => typeof fetch | undefined;
  readonly getSessionState: () => SessionViewState;
  readonly expireAuthenticatedSession: (generation: number, notice: string) => void;
  readonly refreshSessionMetadata: (generation: number) => Promise<string | null>;
  readonly loadMyStudios: (generation: number) => Promise<void>;
}

export function createStudioRequestSessionActions(context: StudioRequestSessionActionsContext) {
  const myActions = createMyStudioRequestActions(context);
  const adminActions = createAdminStudioRequestActions(context);

  const resetAll = (): void => {
    myActions.resetMyStudioRequests();
    adminActions.resetAdminStudioRequests();
  };

  const onLogoutStarted = (): void => {
    myActions.clearInFlightMyStudioRequests();
    adminActions.clearInFlightAdminStudioRequests();
  };

  const syncForWorkspace = (
    generation: number,
    user: AuthenticatedUser,
    studioRegistration: StudioRegistrationPolicy,
  ): void => {
    if (shouldLoadMyStudioRequestsOnBoot(user, studioRegistration)) {
      void myActions.loadMyStudioRequests(generation);
    } else {
      myActions.resetMyStudioRequests();
    }

    if (user.onboardingCompleted && user.instanceAdmin) {
      void adminActions.loadAdminStudioRequests(generation);
    } else {
      adminActions.resetAdminStudioRequests();
    }
  };

  const onLogoutFailed = (
    generation: number,
    shouldReloadMyRequests: boolean,
    shouldReloadAdminRequests: boolean,
  ): void => {
    if (shouldReloadMyRequests) {
      void myActions.loadMyStudioRequests(generation);
    }
    if (shouldReloadAdminRequests) {
      void adminActions.loadAdminStudioRequests(generation);
    }
  };

  return {
    myStudioRequests: myActions.myStudioRequests,
    adminStudioRequests: adminActions.adminStudioRequests,
    resetAll,
    onLogoutStarted,
    syncForWorkspace,
    onLogoutFailed,
    handleRetryMyStudioRequests: myActions.handleRetryMyStudioRequests,
    handleLoadMoreMyStudioRequests: myActions.handleLoadMoreMyStudioRequests,
    handleCreateStudioRequest: myActions.handleCreateStudioRequest,
    handleCancelStudioRequest: myActions.handleCancelStudioRequest,
    handleSelectAdminStudioRequestsFilter: adminActions.handleSelectAdminStudioRequestsFilter,
    handleRetryAdminStudioRequests: adminActions.handleRetryAdminStudioRequests,
    handleLoadMoreAdminStudioRequests: adminActions.handleLoadMoreAdminStudioRequests,
    handleApproveStudioRequest: adminActions.handleApproveStudioRequest,
    handleRejectStudioRequest: adminActions.handleRejectStudioRequest,
  };
}
