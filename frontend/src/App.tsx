import { Match, onSettled, Switch } from "solid-js";
import type { AuthenticatedUser, StudioRegistrationPolicy } from "./api/authClient.ts";
import { HealthStatusCard } from "./components/HealthStatusCard.tsx";
import { OnboardingCard } from "./components/OnboardingCard.tsx";
import type { PendingStudioInviteBannerProps } from "./components/PendingStudioInviteBanner.tsx";
import { SignedInWorkspaceCard } from "./components/SignedInWorkspaceCard.tsx";
import { SignedOutWelcomeCard } from "./components/SignedOutWelcomeCard.tsx";
import { createSessionController } from "./state/sessionController.ts";
import { shouldRenderStudioRequestSection } from "./state/studioRequestSessionActions.ts";

export interface AppProps {
  readonly fetchImpl?: typeof fetch;
  readonly timeoutMs?: number;
}

export function App(props: AppProps = {}) {
  const controller = createSessionController({
    getFetchImpl: () => props.fetchImpl,
    getTimeoutMs: () => props.timeoutMs,
  });

  onSettled(() => {
    const onHashChange = (): void => {
      controller.handleHashChange();
    };
    window.addEventListener("hashchange", onHashChange);
    void controller.refreshStatus();
    return () => {
      window.removeEventListener("hashchange", onHashChange);
      controller.dispose();
    };
  });

  const onboardingSession = () => {
    const current = controller.sessionState();
    return current.kind === "authenticated" && !current.user.onboardingCompleted ? current : null;
  };

  const workspaceSession = () => {
    const current = controller.sessionState();
    return current.kind === "authenticated" && current.user.onboardingCompleted ? current : null;
  };

  const unauthenticatedSession = () => {
    const current = controller.sessionState();
    return current.kind === "unauthenticated" ? current : null;
  };

  const headerContextLabel = (): string => {
    const current = controller.sessionState();
    if (current.kind !== "authenticated") {
      return "Status console";
    }
    return current.user.onboardingCompleted ? "Workspace" : "Onboarding";
  };

  const pendingInviteBanner = (
    includeWorkspaceActions: boolean,
  ): PendingStudioInviteBannerProps | null => {
    const pending = controller.pendingStudioInvite();
    if (pending === null) {
      return null;
    }
    return {
      status: pending.status,
      expireTime: pending.expireTime,
      errorDetail: pending.errorDetail,
      persisted: pending.persisted,
      onDismiss: controller.handleDismissPendingInvite,
      ...(includeWorkspaceActions
        ? {
            onSwitchAccount: () => void controller.handleSwitchAccountForInvite(),
            onRetryInspect: controller.handleRetryInspectInvite,
          }
        : {}),
    };
  };

  const usableInviteToken = (): string | null => {
    const pending = controller.pendingStudioInvite();
    return pending !== null && pending.status === "USABLE" ? pending.token : null;
  };

  const adminInvitesProps = () => {
    const state = controller.adminStudioInvites();
    return {
      invites: state.invites,
      nextPageToken: state.nextPageToken,
      invitesLoading: state.loading,
      loadingMore: state.loadingMore,
      invitesError: state.error,
      mintedInvite: state.mintedInvite,
      revokingIds: state.revokingIds,
      onRetryInvites: controller.handleRetryStudioInvites,
      onLoadMoreInvites: () => void controller.handleLoadNextStudioInvitesPage(),
      onCreateInvite: controller.handleCreateStudioInvite,
      onRevokeInvite: controller.handleRevokeStudioInvite,
      onDismissMintedInvite: controller.handleDismissMintedInvite,
    };
  };

  const myStudioRequestsProps = (
    user: AuthenticatedUser,
    studioRegistration: StudioRegistrationPolicy,
  ) => {
    const state = controller.myStudioRequests();
    if (!shouldRenderStudioRequestSection(user, studioRegistration, state)) {
      return null;
    }
    return {
      requests: state.requests,
      nextPageToken: state.nextPageToken,
      requestsLoading: state.loading,
      loadingMore: state.loadingMore,
      requestsError: state.error,
      cancellingIds: state.cancellingIds,
      onRetryRequests: controller.handleRetryMyStudioRequests,
      onLoadMoreRequests: () => void controller.handleLoadMoreMyStudioRequests(),
      onCreateRequest: controller.handleCreateStudioRequest,
      onCancelRequest: controller.handleCancelStudioRequest,
    };
  };

  const adminStudioRequestsProps = () => {
    const state = controller.adminStudioRequests();
    return {
      filter: state.filter,
      requests: state.requests,
      nextPageToken: state.nextPageToken,
      requestsLoading: state.loading,
      loadingMore: state.loadingMore,
      requestsError: state.error,
      approvingIds: state.approvingIds,
      rejectingIds: state.rejectingIds,
      onSelectFilter: controller.handleSelectAdminStudioRequestsFilter,
      onRetryRequests: controller.handleRetryAdminStudioRequests,
      onLoadMoreRequests: () => void controller.handleLoadMoreAdminStudioRequests(),
      onApproveRequest: controller.handleApproveStudioRequest,
      onRejectRequest: controller.handleRejectStudioRequest,
    };
  };

  return (
    <div class="min-h-screen">
      <header class="border-b border-slate-800/80 bg-slate-950/90">
        <div class="mx-auto flex max-w-4xl items-center justify-between px-6 py-5">
          <div>
            <h1 class="text-2xl font-bold tracking-tight text-white">Skein</h1>
            <p class="mt-0.5 text-sm text-slate-400">
              Platform frame for larp studios and interactive theatre groups
            </p>
          </div>
          <span class="rounded-md border border-slate-700 bg-slate-900 px-2.5 py-1 text-xs font-medium text-slate-300">
            {headerContextLabel()}
          </span>
        </div>
      </header>

      <main class="mx-auto max-w-4xl space-y-6 px-6 py-10">
        <Switch>
          <Match when={controller.sessionState().kind === "checking"}>
            <section
              aria-busy="true"
              data-testid="session-loading"
              class="rounded-2xl border border-slate-800 bg-slate-900/70 p-6 shadow-xl shadow-slate-950/50"
            >
              <p class="text-sm font-medium text-slate-300">Checking Skein session...</p>
            </section>
          </Match>
          <Match when={onboardingSession()}>
            {(session) => (
              <OnboardingCard
                user={session().user}
                pronounPresets={session().pronounPresets}
                presetsLoading={session().presetsLoading}
                loggingOut={session().loggingOut}
                logoutError={session().logoutError}
                pendingInvite={pendingInviteBanner(false)}
                onLogout={() => void controller.handleLogout()}
                onCompleteOnboarding={controller.handleCompleteOnboarding}
              />
            )}
          </Match>
          <Match when={workspaceSession()}>
            {(session) => (
              <SignedInWorkspaceCard
                user={session().user}
                studioRegistration={session().studioRegistration}
                profile={session().profile}
                profileLoading={session().profileLoading}
                profileError={session().profileError}
                pronounPresets={session().pronounPresets}
                presetsLoading={session().presetsLoading}
                studios={session().studios}
                studiosLoading={session().studiosLoading}
                studiosError={session().studiosError}
                loggingOut={session().loggingOut}
                logoutError={session().logoutError}
                pendingInvite={pendingInviteBanner(true)}
                usableInviteToken={usableInviteToken()}
                myStudioRequests={myStudioRequestsProps(
                  session().user,
                  session().studioRegistration,
                )}
                adminInvites={session().user.instanceAdmin ? adminInvitesProps() : null}
                adminStudioRequests={
                  session().user.instanceAdmin ? adminStudioRequestsProps() : null
                }
                onLogout={() => void controller.handleLogout()}
                onRetryProfile={controller.handleRetryProfile}
                onEnsurePronounPresets={controller.handleEnsurePronounPresets}
                onSaveProfile={controller.handleSaveProfile}
                onRetryStudios={controller.handleRetryStudios}
                onCreateStudio={controller.handleCreateStudio}
              />
            )}
          </Match>
          <Match when={unauthenticatedSession()}>
            {(session) => (
              <SignedOutWelcomeCard
                googleLoginEnabled={session().googleLoginEnabled}
                notice={session().notice}
                pendingInvite={pendingInviteBanner(false)}
              />
            )}
          </Match>
        </Switch>

        <HealthStatusCard
          state={controller.healthState()}
          onRefresh={() => void controller.refreshStatus()}
        />
      </main>
    </div>
  );
}
