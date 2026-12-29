export interface TrackedRequest {
  readonly generation: number;
  readonly controller: AbortController;
  readonly timer: ReturnType<typeof setTimeout>;
}

export interface RequestTracker {
  readonly currentGeneration: () => number;
  readonly nextGeneration: () => number;
  readonly isCurrentGeneration: (generation: number) => boolean;
  readonly startRequest: (generation: number) => TrackedRequest;
  readonly finishRequest: (request: TrackedRequest) => void;
  readonly abortAllRequests: () => void;
  readonly dispose: () => void;
}

export function createRequestTracker(getTimeoutMs: () => number): RequestTracker {
  let active = true;
  let generationCounter = 0;
  const activeRequests = new Set<TrackedRequest>();

  const abortAllRequests = (): void => {
    for (const request of activeRequests) {
      clearTimeout(request.timer);
      request.controller.abort();
    }
    activeRequests.clear();
  };

  return {
    currentGeneration: () => generationCounter,
    nextGeneration: () => {
      generationCounter += 1;
      return generationCounter;
    },
    isCurrentGeneration: (generation: number) => active && generation === generationCounter,
    startRequest: (generation: number) => {
      const controller = new AbortController();
      const timer = setTimeout(() => controller.abort(), getTimeoutMs());
      const request: TrackedRequest = { generation, controller, timer };
      activeRequests.add(request);
      return request;
    },
    finishRequest: (request: TrackedRequest) => {
      clearTimeout(request.timer);
      activeRequests.delete(request);
    },
    abortAllRequests,
    dispose: () => {
      active = false;
      abortAllRequests();
    },
  };
}
