package org.larpconnect.tayt.api.profile;

import com.google.errorprone.annotations.Immutable;

/** Sealed outcome of {@link PronounPresetService#fetchPronounPreset}. */
@Immutable
public sealed interface GetPronounPresetResult
    permits GetPronounPresetResult.Found,
        GetPronounPresetResult.Unauthorized,
        GetPronounPresetResult.NotFound {

  /**
   * Curated pronoun preset found (HTTP 200).
   *
   * @param preset canonical pronoun preset payload
   */
  @Immutable
  record Found(PronounPresetResponse preset) implements GetPronounPresetResult {}

  /**
   * Caller lacks an active authenticated session (HTTP 401).
   *
   * @param detail human-readable RFC 9457 detail string
   * @param clearSessionCookie whether HTTP should emit an expired {@code Set-Cookie} header
   */
  @Immutable
  record Unauthorized(String detail, boolean clearSessionCookie) implements GetPronounPresetResult {
    /** Validates RFC 9457 detail hygiene. */
    public Unauthorized {
      ProfileValidationSupport.requireSafeProblemDetail(detail);
    }
  }

  /**
   * Requested UUIDv7 pronoun preset does not exist (HTTP 404).
   *
   * @param detail human-readable RFC 9457 detail string
   */
  @Immutable
  record NotFound(String detail) implements GetPronounPresetResult {
    /** Validates RFC 9457 detail hygiene. */
    public NotFound {
      ProfileValidationSupport.requireSafeProblemDetail(detail);
    }
  }
}
