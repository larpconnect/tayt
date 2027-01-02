package org.larpconnect.tayt.api.studio;

/**
 * Lifecycle state of a Studio approval request, matching {@code StudioRequestState} in {@code
 * openapi.json}.
 */
public enum StudioRequestState {
  /** Request is open, reserving its requested {@code StudioAlias}, and awaiting review. */
  PENDING,
  /** Request was approved by an Instance Admin and materialized into an active Studio. */
  APPROVED,
  /** Request was rejected by an Instance Admin, releasing its reserved {@code StudioAlias}. */
  REJECTED,
  /** Request was cancelled by the requesting User, releasing its reserved {@code StudioAlias}. */
  CANCELLED
}
