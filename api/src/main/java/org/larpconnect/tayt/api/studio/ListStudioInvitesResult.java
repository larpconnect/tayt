package org.larpconnect.tayt.api.studio;

import com.google.errorprone.annotations.Immutable;

/** Sealed outcome of {@link StudioInviteService#listStudioInvites}. */
@Immutable
public sealed interface ListStudioInvitesResult
    permits ListStudioInvitesResult.Success,
        ListStudioInvitesResult.BadRequest,
        ListStudioInvitesResult.Unauthorized,
        ListStudioInvitesResult.Forbidden {

  /**
   * Paginated list of Studio invites fetched successfully (HTTP 200 OK).
   *
   * @param response ordered page of Studio invites and cursor token
   */
  @Immutable
  record Success(ListStudioInvitesResponse response) implements ListStudioInvitesResult {}

  /**
   * Pagination query parameter failed semantic validation (HTTP 400).
   *
   * @param detail human-readable RFC 9457 detail string
   */
  @Immutable
  record BadRequest(String detail) implements ListStudioInvitesResult {
    /** Validates RFC 9457 detail hygiene. */
    public BadRequest {
      StudioValidationSupport.requireSafeProblemDetail(detail);
    }
  }

  /**
   * Caller authentication is missing or invalid (HTTP 401).
   *
   * @param detail human-readable RFC 9457 detail string
   * @param clearCookie whether the HTTP layer should expire a stale session cookie
   */
  @Immutable
  record Unauthorized(String detail, boolean clearCookie) implements ListStudioInvitesResult {
    /** Validates RFC 9457 detail hygiene. */
    public Unauthorized {
      StudioValidationSupport.requireSafeProblemDetail(detail);
    }
  }

  /**
   * Caller is not an Instance Admin (HTTP 403).
   *
   * @param detail human-readable RFC 9457 detail string
   */
  @Immutable
  record Forbidden(String detail) implements ListStudioInvitesResult {
    /** Validates RFC 9457 detail hygiene. */
    public Forbidden {
      StudioValidationSupport.requireSafeProblemDetail(detail);
    }
  }
}
