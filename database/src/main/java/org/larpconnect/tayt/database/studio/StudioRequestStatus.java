package org.larpconnect.tayt.database.studio;

/**
 * Persisted lifecycle status of a Studio approval request across {@code tayt_admin.studio_requests}
 * and its mutually exclusive {@code 1:0..1} open-alias and terminal decision tables.
 */
public enum StudioRequestStatus {
  /**
   * Request is open for Instance Admin review and holds an active reservation in {@code
   * tayt_admin.studio_request_open_aliases} and {@code tayt_admin.reserved_studio_aliases}.
   */
  PENDING,
  /**
   * Request was approved by an Instance Admin into a live {@code tayt_user.studios} record recorded
   * in {@code tayt_admin.studio_request_approvals}.
   */
  APPROVED,
  /**
   * Request was rejected by an Instance Admin as recorded in {@code
   * tayt_admin.studio_request_rejections}, releasing its reserved alias.
   */
  REJECTED,
  /**
   * Request was cancelled by the requesting User while {@code PENDING} as recorded in {@code
   * tayt_admin.studio_request_cancellations}, releasing its reserved alias.
   */
  CANCELLED
}
