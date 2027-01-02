import { createSignal } from "solid-js";
import type { RequestTracker } from "../api/requestTracker.ts";
import {
  approveStudioRequest,
  listStudioRequests,
  type RejectStudioRequestPayload,
  rejectStudioRequest,
  type StudioRequest,
} from "../api/studioRequestClient.ts";
import type { SessionViewState } from "./sessionController.ts";

const ADMIN_STUDIO_REQUESTS_PAGE_SIZE = 20;

export type AdminStudioRequestFilter = "PENDING" | "ALL";

export interface AdminStudioRequestsState {
  readonly filter: AdminStudioRequestFilter;
  readonly requests: readonly StudioRequest[];
  readonly nextPageToken: string;
  readonly loading: boolean;
  readonly loadingMore: boolean;
  readonly loaded: boolean;
  readonly error: string | null;
  readonly approvingIds: readonly string[];
  readonly rejectingIds: readonly string[];
}

export interface ModerateStudioRequestActionOutcome {
  readonly ok: boolean;
  readonly studioRequest: StudioRequest | null;
  readonly errorDetail: string | null;
  readonly aborted?: boolean;
}

export interface AdminStudioRequestActionsContext {
  readonly tracker: RequestTracker;
  readonly getFetchImpl: () => typeof fetch | undefined;
  readonly getSessionState: () => SessionViewState;
  readonly expireAuthenticatedSession: (generation: number, notice: string) => void;
  readonly refreshSessionMetadata: (generation: number) => Promise<string | null>;
  readonly loadMyStudios: (generation: number) => Promise<void>;
}

export const INITIAL_ADMIN_STUDIO_REQUESTS_STATE: AdminStudioRequestsState = {
  filter: "PENDING",
  requests: [],
  nextPageToken: "",
  loading: false,
  loadingMore: false,
  loaded: false,
  error: null,
  approvingIds: [],
  rejectingIds: [],
};

function mergeStudioRequests(
  existing: readonly StudioRequest[],
  incoming: readonly StudioRequest[],
): readonly StudioRequest[] {
  const seen = new Set<string>();
  const deduped: StudioRequest[] = [];
  for (const item of [...existing, ...incoming]) {
    if (!seen.has(item.name)) {
      seen.add(item.name);
      deduped.push(item);
    }
  }
  return deduped;
}

function applyModeratedRequestToQueue(
  requests: readonly StudioRequest[],
  updated: StudioRequest,
  filter: AdminStudioRequestFilter,
): readonly StudioRequest[] {
  if (filter === "PENDING" && updated.state !== "PENDING") {
    return requests.filter((item) => item.name !== updated.name);
  }
  return requests.map((item) => (item.name === updated.name ? updated : item));
}

function isOnboardedInstanceAdmin(session: SessionViewState): boolean {
  return (
    session.kind === "authenticated" &&
    session.user.onboardingCompleted &&
    session.user.instanceAdmin &&
    !session.loggingOut
  );
}

export function createAdminStudioRequestActions(context: AdminStudioRequestActionsContext) {
  const [adminStudioRequests, setAdminStudioRequests] = createSignal<AdminStudioRequestsState>(
    INITIAL_ADMIN_STUDIO_REQUESTS_STATE,
  );
  let listVersion = 0;

  const resetAdminStudioRequests = (): void => {
    listVersion += 1;
    setAdminStudioRequests(INITIAL_ADMIN_STUDIO_REQUESTS_STATE);
  };

  const clearInFlightAdminStudioRequests = (): void => {
    listVersion += 1;
    setAdminStudioRequests((current) => ({
      ...current,
      loading: false,
      loadingMore: false,
      approvingIds: [],
      rejectingIds: [],
    }));
  };

  const loadAdminStudioRequests = async (
    generation: number,
    filterOverride?: AdminStudioRequestFilter,
  ): Promise<void> => {
    const activeFilter = filterOverride ?? adminStudioRequests().filter;
    listVersion += 1;
    const requestVersion = listVersion;
    setAdminStudioRequests((current) => ({
      ...current,
      filter: activeFilter,
      ...(filterOverride !== undefined && filterOverride !== current.filter
        ? { requests: [], nextPageToken: "", loaded: false }
        : {}),
      loading: true,
      loadingMore: false,
      error: null,
    }));

    const request = context.tracker.startRequest(generation);
    try {
      const result = await listStudioRequests(
        {
          ...(activeFilter === "PENDING" ? { state: "PENDING" } : {}),
          pageSize: ADMIN_STUDIO_REQUESTS_PAGE_SIZE,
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
        setAdminStudioRequests((current) => ({
          ...current,
          filter: activeFilter,
          requests: result.data.studioRequests,
          nextPageToken: result.data.nextPageToken ?? "",
          loading: false,
          loadingMore: false,
          loaded: true,
          error: null,
        }));
      } else {
        setAdminStudioRequests((current) => ({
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

  const handleSelectAdminStudioRequestsFilter = (filter: AdminStudioRequestFilter): void => {
    const current = adminStudioRequests();
    if (
      !isOnboardedInstanceAdmin(context.getSessionState()) ||
      (current.filter === filter && current.loading)
    ) {
      return;
    }
    if (current.filter === filter && current.loaded && current.error === null) {
      return;
    }
    void loadAdminStudioRequests(context.tracker.currentGeneration(), filter);
  };

  const handleRetryAdminStudioRequests = (): void => {
    if (!isOnboardedInstanceAdmin(context.getSessionState()) || adminStudioRequests().loading) {
      return;
    }
    void loadAdminStudioRequests(context.tracker.currentGeneration());
  };

  const handleLoadMoreAdminStudioRequests = async (): Promise<void> => {
    const current = adminStudioRequests();
    if (
      !isOnboardedInstanceAdmin(context.getSessionState()) ||
      current.loading ||
      current.loadingMore ||
      current.nextPageToken.length === 0
    ) {
      return;
    }

    const generation = context.tracker.currentGeneration();
    const activeFilter = current.filter;
    listVersion += 1;
    const requestVersion = listVersion;
    setAdminStudioRequests((state) => ({
      ...state,
      loadingMore: true,
      error: null,
    }));

    const request = context.tracker.startRequest(generation);
    try {
      const result = await listStudioRequests(
        {
          ...(activeFilter === "PENDING" ? { state: "PENDING" } : {}),
          pageSize: ADMIN_STUDIO_REQUESTS_PAGE_SIZE,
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
        setAdminStudioRequests((state) => ({
          ...state,
          requests: mergeStudioRequests(state.requests, result.data.studioRequests),
          nextPageToken: result.data.nextPageToken ?? "",
          loadingMore: false,
          loaded: true,
          error: null,
        }));
      } else {
        setAdminStudioRequests((state) => ({
          ...state,
          loadingMore: false,
          error: result.errorDetail,
        }));
      }
    } finally {
      context.tracker.finishRequest(request);
    }
  };

  const isModeratingId = (requestId: string): boolean => {
    const current = adminStudioRequests();
    return current.approvingIds.includes(requestId) || current.rejectingIds.includes(requestId);
  };

  const handleApproveStudioRequest = async (
    requestId: string,
  ): Promise<ModerateStudioRequestActionOutcome> => {
    if (!isOnboardedInstanceAdmin(context.getSessionState()) || isModeratingId(requestId)) {
      return { ok: false, studioRequest: null, errorDetail: null, aborted: true };
    }

    const generation = context.tracker.currentGeneration();
    setAdminStudioRequests((state) => ({
      ...state,
      approvingIds: [...state.approvingIds, requestId],
    }));

    const request = context.tracker.startRequest(generation);
    try {
      const result = await approveStudioRequest(
        requestId,
        context.getFetchImpl(),
        request.controller.signal,
      );
      if (!context.tracker.isCurrentGeneration(generation)) {
        return { ok: false, studioRequest: null, errorDetail: null, aborted: true };
      }
      if (result.ok) {
        listVersion += 1;
        setAdminStudioRequests((state) => ({
          ...state,
          requests: applyModeratedRequestToQueue(state.requests, result.data, state.filter),
          error: null,
        }));
        await Promise.all([
          loadAdminStudioRequests(generation),
          context.loadMyStudios(generation),
          context.refreshSessionMetadata(generation),
        ]);
        return { ok: true, studioRequest: result.data, errorDetail: null };
      }
      if (result.httpStatus === 401) {
        context.expireAuthenticatedSession(generation, result.errorDetail);
      } else if (result.httpStatus === 404 || result.httpStatus === 409) {
        void loadAdminStudioRequests(generation);
      }
      return { ok: false, studioRequest: null, errorDetail: result.errorDetail };
    } finally {
      if (context.tracker.isCurrentGeneration(generation)) {
        setAdminStudioRequests((state) => ({
          ...state,
          approvingIds: state.approvingIds.filter((id) => id !== requestId),
        }));
      }
      context.tracker.finishRequest(request);
    }
  };

  const handleRejectStudioRequest = async (
    requestId: string,
    payload: RejectStudioRequestPayload,
  ): Promise<ModerateStudioRequestActionOutcome> => {
    if (!isOnboardedInstanceAdmin(context.getSessionState()) || isModeratingId(requestId)) {
      return { ok: false, studioRequest: null, errorDetail: null, aborted: true };
    }

    const generation = context.tracker.currentGeneration();
    setAdminStudioRequests((state) => ({
      ...state,
      rejectingIds: [...state.rejectingIds, requestId],
    }));

    const request = context.tracker.startRequest(generation);
    try {
      const result = await rejectStudioRequest(
        requestId,
        payload,
        context.getFetchImpl(),
        request.controller.signal,
      );
      if (!context.tracker.isCurrentGeneration(generation)) {
        return { ok: false, studioRequest: null, errorDetail: null, aborted: true };
      }
      if (result.ok) {
        listVersion += 1;
        setAdminStudioRequests((state) => ({
          ...state,
          requests: applyModeratedRequestToQueue(state.requests, result.data, state.filter),
          error: null,
        }));
        await loadAdminStudioRequests(generation);
        return { ok: true, studioRequest: result.data, errorDetail: null };
      }
      if (result.httpStatus === 401) {
        context.expireAuthenticatedSession(generation, result.errorDetail);
      } else if (result.httpStatus === 404 || result.httpStatus === 409) {
        void loadAdminStudioRequests(generation);
      }
      return { ok: false, studioRequest: null, errorDetail: result.errorDetail };
    } finally {
      if (context.tracker.isCurrentGeneration(generation)) {
        setAdminStudioRequests((state) => ({
          ...state,
          rejectingIds: state.rejectingIds.filter((id) => id !== requestId),
        }));
      }
      context.tracker.finishRequest(request);
    }
  };

  return {
    adminStudioRequests,
    resetAdminStudioRequests,
    clearInFlightAdminStudioRequests,
    loadAdminStudioRequests,
    handleSelectAdminStudioRequestsFilter,
    handleRetryAdminStudioRequests,
    handleLoadMoreAdminStudioRequests,
    handleApproveStudioRequest,
    handleRejectStudioRequest,
  };
}
