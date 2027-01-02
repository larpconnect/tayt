package org.larpconnect.tayt.api.studio;

import com.google.errorprone.annotations.Immutable;

/** Sealed outcome of {@link StudioRequestService#createStudioRequest}. */
@Immutable
public sealed interface CreateStudioRequestResult
    permits CreateStudioRequestResult.Created,
        CreateStudioRequestResult.BadRequest,
        CreateStudioRequestResult.Unauthorized,
        CreateStudioRequestResult.Forbidden,
        CreateStudioRequestResult.Conflict {

  /**
   * Studio approval request submitted successfully (HTTP 201 Created with {@code Location} header).
   *
   * @param studioRequest requester-scoped {@link StudioRequest} in {@code PENDING} state
   */
  @Immutable
  record Created(StudioRequest studioRequest) implements CreateStudioRequestResult {}

  /**
   * Request failed semantic validation (HTTP 400).
   *
   * @param detail human-readable RFC 9457 detail string
   */
  @Immutable
  record BadRequest(String detail) implements CreateStudioRequestResult {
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
  record Unauthorized(String detail, boolean clearCookie) implements CreateStudioRequestResult {
    /** Validates RFC 9457 detail hygiene. */
    public Unauthorized {
      StudioValidationSupport.requireSafeProblemDetail(detail);
    }
  }

  /**
   * Active mode is not {@code ADMIN_APPROVAL}, caller onboarding is incomplete, or caller is an
   * Instance Admin (HTTP 403).
   *
   * @param detail human-readable RFC 9457 detail string
   */
  @Immutable
  record Forbidden(String detail) implements CreateStudioRequestResult {
    /** Validates RFC 9457 detail hygiene. */
    public Forbidden {
      StudioValidationSupport.requireSafeProblemDetail(detail);
    }
  }

  /**
   * Requested {@code StudioAlias} is already reserved/in use, or caller reached {@code
   * maxOpenRequestsPerUser} or combined {@code maxOwnedStudiosPerUser} (HTTP 409).
   *
   * @param detail human-readable RFC 9457 detail string
   */
  @Immutable
  record Conflict(String detail) implements CreateStudioRequestResult {
    /** Validates RFC 9457 detail hygiene. */
    public Conflict {
      StudioValidationSupport.requireSafeProblemDetail(detail);
    }
  }
}
