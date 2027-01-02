import { createSignal } from "solid-js";
import type { AuthenticatedUser, StudioRegistrationPolicy } from "../api/authClient.ts";
import type { RequestTracker } from "../api/requestTracker.ts";
import {
  type CreateStudioRequestPayload,
  cancelStudioRequest,
  createStudioRequest,
  listStudioRequests,
  type RequesterStudioRequest,
  stripAdminStudioRequestFields,
} from "../api/studioRequestClient.ts";
import type { SessionViewState } from "./sessionController.ts";

const MY_STUDIO_REQUESTS_PAGE_SIZE = 20;

export interface MyStudioRequestsState {
  readonly requests: readonly RequesterStudioRequest[];
  readonly nextPageToken: string;
  readonly loading: boolean;
  readonly loadingMore: boolean;
  readonly loaded: boolean;
  readonly error: string | null;
  readonly cancellingIds: readonly string[];
}

export type CreateStudioRequestActionOutcome =
  | {
      readonly ok: true;
      readonly studioRequest: RequesterStudioRequest;
      readonly errorDetail: null;
      readonly refreshWarning: string | null;
    }
  | {
      readonly ok: false;
      readonly studioRequest: null;
      readonly errorDetail: string | null;
    };

export interface CancelStudioRequestActionOutcome {
  readonly ok: boolean;
  readonly errorDetail: string | null;
  readonly aborted?: boolean;
}

export interface MyStudioRequestActionsContext {
  readonly tracker: RequestTracker;
  readonly getFetchImpl: () => typeof fetch | undefined;
  readonly getSessionState: () => SessionViewState;
  readonly expireAuthenticatedSession: (generation: number, notice: string) => void;
  readonly refreshSessionMetadata: (generation: number) => Promise<string | null>;
  readonly loadMyStudios: (generation: number) => Promise<void>;
}

export const INITIAL_MY_STUDIO_REQUESTS_STATE: MyStudioRequestsState = {
  requests: [],
  nextPageToken: "",
  loading: false,
  loadingMore: false,
  loaded: false,
  error: null,
  cancellingIds: [],
};

export function shouldLoadMyStudioRequestsOnBoot(
  user: AuthenticatedUser,
  policy: StudioRegistrationPolicy,
): boolean {
  return (
    user.onboardingCompleted &&
    ((!user.instanceAdmin && policy.mode === "ADMIN_APPROVAL") || policy.openRequestCount > 0)
  );
}

export function shouldRenderStudioRequestSection(
  user: AuthenticatedUser,
  policy: StudioRegistrationPolicy,
  state: MyStudioRequestsState,
): boolean {
  return (
    (!user.instanceAdmin && policy.mode === "ADMIN_APPROVAL") ||
    policy.openRequestCount > 0 ||
    state.requests.length > 0 ||
    state.loading ||
    state.error !== null
  );
}

function mergeRequesterStudioRequests(
  existing: readonly RequesterStudioRequest[],
  incoming: readonly RequesterStudioRequest[],
  prepend: boolean,
): readonly RequesterStudioRequest[] {
  const combined = prepend ? [...incoming, ...existing] : [...existing, ...incoming];
  const seen = new Set<string>();
  const deduped: RequesterStudioRequest[] = [];
  for (const item of combined) {
    if (!seen.has(item.name)) {
      seen.add(item.name);
      deduped.push(item);
    }
  }
  return deduped;
}

function isOnboardedAuthenticated(session: SessionViewState): boolean {
  return (
    session.kind === "authenticated" && session.user.onboardingCompleted && !session.loggingOut
  );
}

export function createMyStudioRequestActions(context: MyStudioRequestActionsContext) {
  const [myStudioRequests, setMyStudioRequests] = createSignal<MyStudioRequestsState>(
    INITIAL_MY_STUDIO_REQUESTS_STATE,
  );
  let listVersion = 0;

  const resetMyStudioRequests = (): void => {
    listVersion += 1;
    setMyStudioRequests(INITIAL_MY_STUDIO_REQUESTS_STATE);
  };

  const clearInFlightMyStudioRequests = (): void => {
    listVersion += 1;
    setMyStudioRequests((current) => ({
      ...current,
      loading: false,
      loadingMore: false,
      cancellingIds: [],
    }));
  };

  const loadMyStudioRequests = async (generation: number): Promise<void> => {
    listVersion += 1;
    const requestVersion = listVersion;
    setMyStudioRequests((current) => ({
      ...current,
      loading: true,
      loadingMore: false,
      error: null,
    }));
    const request = context.tracker.startRequest(generation);
    try {
      const result = await listStudioRequests(
        { mine: true, pageSize: MY_STUDIO_REQUESTS_PAGE_SIZE },
        context.getFetchImpl(),
        request.controller.signal,
      );
      if (!context.tracker.isCurrentGeneration(generation)) {
        return;
      }
      if (!result.ok && result.httpStatus === 401) {
        context.expireAuthenticatedSession(generation, result.errorDetail);
        return;
      }
      if (requestVersion !== listVersion) {
        return;
      }
      if (result.ok) {
        const sanitized = result.data.studioRequests.map(stripAdminStudioRequestFields);
        setMyStudioRequests((current) => ({
          ...current,
          requests: sanitized,
          nextPageToken: result.data.nextPageToken ?? "",
          loading: false,
          loadingMore: false,
          loaded: true,
          error: null,
        }));
      } else {
        setMyStudioRequests((current) => ({
          ...current,
          loading: false,
          loadingMore: false,
          error: result.errorDetail,
        }));
      }
    } finally {
      context.tracker.finishRequest(request);
    }
  };

  const handleRetryMyStudioRequests = (): void => {
    if (!isOnboardedAuthenticated(context.getSessionState()) || myStudioRequests().loading) {
      return;
    }
    void loadMyStudioRequests(context.tracker.currentGeneration());
  };

  const handleLoadMoreMyStudioRequests = async (): Promise<void> => {
    const current = myStudioRequests();
    if (
      !isOnboardedAuthenticated(context.getSessionState()) ||
      current.loading ||
      current.loadingMore ||
      current.nextPageToken.length === 0
    ) {
      return;
    }
    const generation = context.tracker.currentGeneration();
    listVersion += 1;
    const requestVersion = listVersion;
    setMyStudioRequests((state) => ({
      ...state,
      loadingMore: true,
      error: null,
    }));
    const request = context.tracker.startRequest(generation);
    try {
      const result = await listStudioRequests(
        {
          mine: true,
          pageSize: MY_STUDIO_REQUESTS_PAGE_SIZE,
          pageToken: current.nextPageToken,
        },
        context.getFetchImpl(),
        request.controller.signal,
      );
      if (!context.tracker.isCurrentGeneration(generation)) {
        return;
      }
      if (!result.ok && result.httpStatus === 401) {
        context.expireAuthenticatedSession(generation, result.errorDetail);
        return;
      }
      if (requestVersion !== listVersion) {
        return;
      }
      if (result.ok) {
        const sanitized = result.data.studioRequests.map(stripAdminStudioRequestFields);
        setMyStudioRequests((state) => ({
          ...state,
          requests: mergeRequesterStudioRequests(state.requests, sanitized, false),
          nextPageToken: result.data.nextPageToken ?? "",
          loadingMore: false,
          loaded: true,
          error: null,
        }));
      } else {
        setMyStudioRequests((state) => ({
          ...state,
          loadingMore: false,
          error: result.errorDetail,
        }));
      }
    } finally {
      context.tracker.finishRequest(request);
    }
  };

  const handleCreateStudioRequest = async (
    payload: CreateStudioRequestPayload,
  ): Promise<CreateStudioRequestActionOutcome> => {
    if (!isOnboardedAuthenticated(context.getSessionState())) {
      return { ok: false, studioRequest: null, errorDetail: null };
    }
    const generation = context.tracker.currentGeneration();
    const request = context.tracker.startRequest(generation);
    try {
      const result = await createStudioRequest(
        payload,
        context.getFetchImpl(),
        request.controller.signal,
      );
      if (!context.tracker.isCurrentGeneration(generation)) {
        return { ok: false, studioRequest: null, errorDetail: null };
      }
      if (result.ok) {
        listVersion += 1;
        setMyStudioRequests((state) => ({
          ...state,
          requests: mergeRequesterStudioRequests(state.requests, [result.data], true),
          loaded: true,
          error: null,
        }));
        const [, refreshWarning] = await Promise.all([
          loadMyStudioRequests(generation),
          context.refreshSessionMetadata(generation),
        ]);
        if (!context.tracker.isCurrentGeneration(generation)) {
          return { ok: false, studioRequest: null, errorDetail: null };
        }
        return {
          ok: true,
          studioRequest: result.data,
          errorDetail: null,
          refreshWarning,
        };
      }
      if (result.httpStatus === 401) {
        context.expireAuthenticatedSession(generation, result.errorDetail);
      }
      return { ok: false, studioRequest: null, errorDetail: result.errorDetail };
    } finally {
      context.tracker.finishRequest(request);
    }
  };

  const handleCancelStudioRequest = async (
    requestId: string,
  ): Promise<CancelStudioRequestActionOutcome> => {
    if (
      !isOnboardedAuthenticated(context.getSessionState()) ||
      myStudioRequests().cancellingIds.includes(requestId)
    ) {
      return { ok: false, errorDetail: null, aborted: true };
    }

    const generation = context.tracker.currentGeneration();
    setMyStudioRequests((state) => ({
      ...state,
      cancellingIds: [...state.cancellingIds, requestId],
    }));

    const request = context.tracker.startRequest(generation);
    try {
      const result = await cancelStudioRequest(
        requestId,
        context.getFetchImpl(),
        request.controller.signal,
      );
      if (!context.tracker.isCurrentGeneration(generation)) {
        return { ok: false, errorDetail: null, aborted: true };
      }
      if (result.ok) {
        listVersion += 1;
        setMyStudioRequests((state) => ({
          ...state,
          requests: state.requests.map((item) =>
            item.name === result.data.name ? result.data : item,
          ),
          error: null,
        }));
        await Promise.all([
          loadMyStudioRequests(generation),
          context.refreshSessionMetadata(generation),
          context.loadMyStudios(generation),
        ]);
        return { ok: true, errorDetail: null };
      }
      if (result.httpStatus === 401) {
        context.expireAuthenticatedSession(generation, result.errorDetail);
      } else if (result.httpStatus === 404 || result.httpStatus === 409) {
        void Promise.all([
          loadMyStudioRequests(generation),
          context.refreshSessionMetadata(generation),
          context.loadMyStudios(generation),
        ]);
      }
      return { ok: false, errorDetail: result.errorDetail };
    } finally {
      if (context.tracker.isCurrentGeneration(generation)) {
        setMyStudioRequests((state) => ({
          ...state,
          cancellingIds: state.cancellingIds.filter((id) => id !== requestId),
        }));
      }
      context.tracker.finishRequest(request);
    }
  };

  return {
    myStudioRequests,
    resetMyStudioRequests,
    clearInFlightMyStudioRequests,
    loadMyStudioRequests,
    handleRetryMyStudioRequests,
    handleLoadMoreMyStudioRequests,
    handleCreateStudioRequest,
    handleCancelStudioRequest,
  };
}
