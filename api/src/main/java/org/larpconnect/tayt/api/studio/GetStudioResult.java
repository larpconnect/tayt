package org.larpconnect.tayt.api.studio;

import com.google.errorprone.annotations.Immutable;

/** Sealed outcome of {@link StudioService#fetchStudio}. */
@Immutable
public sealed interface GetStudioResult
    permits GetStudioResult.Found, GetStudioResult.Unauthorized, GetStudioResult.NotFound {

  /**
   * Studio found and visible to the authenticated caller (HTTP 200).
   *
   * @param studio canonical Studio payload
   */
  @Immutable
  record Found(StudioResponse studio) implements GetStudioResult {}

  /**
   * Caller authentication is missing or invalid (HTTP 401).
   *
   * @param detail human-readable RFC 9457 detail string
   * @param clearCookie whether the HTTP layer should expire a stale session cookie
   */
  @Immutable
  record Unauthorized(String detail, boolean clearCookie) implements GetStudioResult {
    /** Validates RFC 9457 detail hygiene. */
    public Unauthorized {
      StudioValidationSupport.requireSafeProblemDetail(detail);
    }
  }

  /**
   * No Studio exists for the requested UUIDv4 {@code public_id} or {@code StudioAlias} (HTTP 404).
   *
   * @param detail human-readable RFC 9457 detail string
   */
  @Immutable
  record NotFound(String detail) implements GetStudioResult {
    /** Validates RFC 9457 detail hygiene. */
    public NotFound {
      StudioValidationSupport.requireSafeProblemDetail(detail);
    }
  }
}
