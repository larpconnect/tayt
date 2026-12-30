import { createSignal } from "solid-js";
import type { RequestTracker } from "../api/requestTracker.ts";
import {
  type CreateStudioInviteRequest,
  type CreateStudioInviteResponse,
  createStudioInvite,
  listStudioInvites,
  revokeStudioInvite,
  type StudioInvite,
} from "../api/studioInviteClient.ts";
import type { SessionViewState } from "./sessionController.ts";

const ADMIN_INVITES_PAGE_SIZE = 20;

export interface MintedStudioInvite {
  readonly studioInvite: StudioInvite;
  readonly inviteToken: string;
}

export interface AdminStudioInvitesState {
  readonly invites: readonly StudioInvite[];
  readonly nextPageToken: string;
  readonly loading: boolean;
  readonly loadingMore: boolean;
  readonly loaded: boolean;
  readonly error: string | null;
  readonly mintedInvite: MintedStudioInvite | null;
  readonly revokingIds: readonly string[];
}

export type CreateStudioInviteActionOutcome =
  | {
      readonly ok: true;
      readonly data: CreateStudioInviteResponse;
      readonly errorDetail: null;
    }
  | {
      readonly ok: false;
      readonly data: null;
      readonly errorDetail: string | null;
    };

export interface RevokeStudioInviteActionOutcome {
  readonly ok: boolean;
  readonly errorDetail: string | null;
  readonly aborted?: boolean;
}

export interface AdminStudioInviteActionsContext {
  readonly tracker: RequestTracker;
  readonly getFetchImpl: () => typeof fetch | undefined;
  readonly getSessionState: () => SessionViewState;
  readonly expireAuthenticatedSession: (generation: number, notice: string) => void;
}

export const INITIAL_ADMIN_STUDIO_INVITES_STATE: AdminStudioInvitesState = {
  invites: [],
  nextPageToken: "",
  loading: false,
  loadingMore: false,
  loaded: false,
  error: null,
  mintedInvite: null,
  revokingIds: [],
};

function mergeStudioInvites(
  existing: readonly StudioInvite[],
  incoming: readonly StudioInvite[],
  prepend: boolean,
): readonly StudioInvite[] {
  const combined = prepend ? [...incoming, ...existing] : [...existing, ...incoming];
  const seen = new Set<string>();
  const deduped: StudioInvite[] = [];
  for (const item of combined) {
    if (!seen.has(item.name)) {
      seen.add(item.name);
      deduped.push(item);
    }
  }
  return deduped;
}

function mergeServerPageWithLocalMutations(
  currentInvites: readonly StudioInvite[],
  serverInvites: readonly StudioInvite[],
  mintedVersions: ReadonlyMap<string, number>,
  mutatedVersions: ReadonlyMap<string, number>,
  requestVersion: number,
): readonly StudioInvite[] {
  const recentLocalByName = new Map<string, StudioInvite>();
  for (const item of currentInvites) {
    if ((mutatedVersions.get(item.name) ?? 0) > requestVersion) {
      recentLocalByName.set(item.name, item);
    }
  }
  const serverNames = new Set(serverInvites.map((item) => item.name));
  const localOnly: StudioInvite[] = [];
  for (const [name, item] of recentLocalByName) {
    if ((mintedVersions.get(name) ?? 0) > requestVersion && !serverNames.has(name)) {
      localOnly.push(item);
    }
  }
  const mergedServer = serverInvites.map((item) => recentLocalByName.get(item.name) ?? item);
  return [...localOnly, ...mergedServer];
}

function isOnboardedInstanceAdmin(session: SessionViewState): boolean {
  return (
    session.kind === "authenticated" &&
    session.user.onboardingCompleted &&
    session.user.instanceAdmin &&
    !session.loggingOut
  );
}

export function createAdminStudioInviteActions(context: AdminStudioInviteActionsContext) {
  const [adminStudioInvites, setAdminStudioInvites] = createSignal<AdminStudioInvitesState>(
    INITIAL_ADMIN_STUDIO_INVITES_STATE,
  );
  let listVersion = 0;
  let latestLoadVersion = 0;
  const mintedVersions = new Map<string, number>();
  const mutatedVersions = new Map<string, number>();

  const resetAdminInvites = (): void => {
    listVersion += 1;
    latestLoadVersion = listVersion;
    mintedVersions.clear();
    mutatedVersions.clear();
    setAdminStudioInvites(INITIAL_ADMIN_STUDIO_INVITES_STATE);
  };

  const clearInFlightAdminRequests = (): void => {
    listVersion += 1;
    latestLoadVersion = listVersion;
    setAdminStudioInvites((current) => ({
      ...current,
      loading: false,
      loadingMore: false,
      revokingIds: [],
    }));
  };

  const loadStudioInvites = async (generation: number): Promise<void> => {
    listVersion += 1;
    const requestVersion = listVersion;
    latestLoadVersion = requestVersion;
    setAdminStudioInvites((current) => ({
      ...current,
      loading: true,
      loadingMore: false,
      error: null,
    }));
    const request = context.tracker.startRequest(generation);
    try {
      const result = await listStudioInvites(
        { pageSize: ADMIN_INVITES_PAGE_SIZE },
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
      if (requestVersion !== latestLoadVersion) {
        return;
      }
      if (requestVersion !== listVersion) {
        if (result.ok) {
          setAdminStudioInvites((current) => ({
            ...current,
            invites: mergeServerPageWithLocalMutations(
              current.invites,
              result.data.studioInvites,
              mintedVersions,
              mutatedVersions,
              requestVersion,
            ),
            nextPageToken: result.data.nextPageToken,
            loading: false,
            loadingMore: false,
            loaded: true,
            error: null,
          }));
        } else {
          setAdminStudioInvites((current) => ({
            ...current,
            loading: false,
            loadingMore: false,
            error: current.invites.length > 0 ? null : result.errorDetail,
          }));
        }
        return;
      }
      if (result.ok) {
        mintedVersions.clear();
        mutatedVersions.clear();
        setAdminStudioInvites((current) => ({
          ...current,
          invites: result.data.studioInvites,
          nextPageToken: result.data.nextPageToken,
          loading: false,
          loadingMore: false,
          loaded: true,
          error: null,
        }));
      } else {
        setAdminStudioInvites((current) => ({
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

  const handleRetryStudioInvites = (): void => {
    if (!isOnboardedInstanceAdmin(context.getSessionState()) || adminStudioInvites().loading) {
      return;
    }
    void loadStudioInvites(context.tracker.currentGeneration());
  };

  const handleLoadNextStudioInvitesPage = async (): Promise<void> => {
    const admin = adminStudioInvites();
    if (
      !isOnboardedInstanceAdmin(context.getSessionState()) ||
      admin.loading ||
      admin.loadingMore ||
      admin.nextPageToken.length === 0
    ) {
      return;
    }

    const generation = context.tracker.currentGeneration();
    listVersion += 1;
    const requestVersion = listVersion;
    setAdminStudioInvites((state) => ({
      ...state,
      loadingMore: true,
      error: null,
    }));
    const request = context.tracker.startRequest(generation);
    try {
      const result = await listStudioInvites(
        { pageSize: ADMIN_INVITES_PAGE_SIZE, pageToken: admin.nextPageToken },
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
      if (latestLoadVersion > requestVersion) {
        return;
      }
      if (result.ok) {
        setAdminStudioInvites((state) => ({
          ...state,
          invites: mergeStudioInvites(state.invites, result.data.studioInvites, false),
          nextPageToken: result.data.nextPageToken,
          loadingMore: false,
          loaded: true,
          error: null,
        }));
      } else {
        setAdminStudioInvites((state) => ({
          ...state,
          loadingMore: false,
          error: result.errorDetail,
        }));
      }
    } finally {
      context.tracker.finishRequest(request);
    }
  };

  const handleCreateStudioInvite = async (
    payload: CreateStudioInviteRequest,
  ): Promise<CreateStudioInviteActionOutcome> => {
    if (!isOnboardedInstanceAdmin(context.getSessionState())) {
      return { ok: false, data: null, errorDetail: null };
    }
    const generation = context.tracker.currentGeneration();
    const request = context.tracker.startRequest(generation);
    try {
      const result = await createStudioInvite(
        payload,
        context.getFetchImpl(),
        request.controller.signal,
      );
      if (!context.tracker.isCurrentGeneration(generation)) {
        return { ok: false, data: null, errorDetail: null };
      }
      if (result.ok) {
        listVersion += 1;
        mintedVersions.set(result.data.studioInvite.name, listVersion);
        mutatedVersions.set(result.data.studioInvite.name, listVersion);
        setAdminStudioInvites((state) => ({
          ...state,
          invites: mergeStudioInvites(state.invites, [result.data.studioInvite], true),
          loaded: true,
          error: null,
          mintedInvite: {
            studioInvite: result.data.studioInvite,
            inviteToken: result.data.inviteToken,
          },
        }));
        return { ok: true, data: result.data, errorDetail: null };
      }
      if (result.httpStatus === 401) {
        context.expireAuthenticatedSession(generation, result.errorDetail);
      }
      return { ok: false, data: null, errorDetail: result.errorDetail };
    } finally {
      context.tracker.finishRequest(request);
    }
  };

  const handleRevokeStudioInvite = async (
    inviteId: string,
  ): Promise<RevokeStudioInviteActionOutcome> => {
    if (
      !isOnboardedInstanceAdmin(context.getSessionState()) ||
      adminStudioInvites().revokingIds.includes(inviteId)
    ) {
      return { ok: false, errorDetail: null, aborted: true };
    }

    const generation = context.tracker.currentGeneration();
    setAdminStudioInvites((state) => ({
      ...state,
      revokingIds: [...state.revokingIds, inviteId],
    }));

    const request = context.tracker.startRequest(generation);
    try {
      const result = await revokeStudioInvite(
        inviteId,
        context.getFetchImpl(),
        request.controller.signal,
      );
      if (!context.tracker.isCurrentGeneration(generation)) {
        return { ok: false, errorDetail: null, aborted: true };
      }
      if (result.ok) {
        listVersion += 1;
        mutatedVersions.set(result.data.name, listVersion);
        setAdminStudioInvites((state) => ({
          ...state,
          invites: state.invites.map((item) =>
            item.name === result.data.name ? result.data : item,
          ),
          mintedInvite:
            state.mintedInvite?.studioInvite.name === result.data.name ? null : state.mintedInvite,
        }));
        return { ok: true, errorDetail: null };
      }
      if (result.httpStatus === 401) {
        context.expireAuthenticatedSession(generation, result.errorDetail);
      } else if (result.httpStatus === 404 || result.httpStatus === 409) {
        void loadStudioInvites(generation);
      }
      return { ok: false, errorDetail: result.errorDetail };
    } finally {
      if (context.tracker.isCurrentGeneration(generation)) {
        setAdminStudioInvites((state) => ({
          ...state,
          revokingIds: state.revokingIds.filter((id) => id !== inviteId),
        }));
      }
      context.tracker.finishRequest(request);
    }
  };

  const handleDismissMintedInvite = (): void => {
    setAdminStudioInvites((state) => ({
      ...state,
      mintedInvite: null,
    }));
  };

  return {
    adminStudioInvites,
    resetAdminInvites,
    clearInFlightAdminRequests,
    loadStudioInvites,
    handleRetryStudioInvites,
    handleLoadNextStudioInvitesPage,
    handleCreateStudioInvite,
    handleRevokeStudioInvite,
    handleDismissMintedInvite,
  };
}
