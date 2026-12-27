package org.larpconnect.tayt.api.profile;

import com.google.errorprone.annotations.Immutable;

/** Sealed outcome of {@link ProfileService#completeOnboarding}. */
@Immutable
public sealed interface CompleteOnboardingResult
    permits CompleteOnboardingResult.Completed,
        CompleteOnboardingResult.BadRequest,
        CompleteOnboardingResult.Unauthorized,
        CompleteOnboardingResult.Forbidden {

  /**
   * Onboarding completed idempotently (HTTP 200).
   *
   * @param response canonical Profile and original onboarding completion timestamp
   */
  @Immutable
  record Completed(CompleteOnboardingResponse response) implements CompleteOnboardingResult {}

  /**
   * Request failed semantic validation (HTTP 400).
   *
   * @param detail human-readable RFC 9457 detail string
   */
  @Immutable
  record BadRequest(String detail) implements CompleteOnboardingResult {
    /** Validates RFC 9457 detail hygiene. */
    public BadRequest {
      ProfileValidationSupport.requireSafeProblemDetail(detail);
    }
  }

  /**
   * Caller lacks an active authenticated session (HTTP 401).
   *
   * @param detail human-readable RFC 9457 detail string
   * @param clearSessionCookie whether HTTP should emit an expired {@code Set-Cookie} header
   */
  @Immutable
  record Unauthorized(String detail, boolean clearSessionCookie)
      implements CompleteOnboardingResult {
    /** Validates RFC 9457 detail hygiene. */
    public Unauthorized {
      ProfileValidationSupport.requireSafeProblemDetail(detail);
    }
  }

  /**
   * Authenticated caller is not permitted to complete onboarding for another User (HTTP 403).
   *
   * @param detail human-readable RFC 9457 detail string
   */
  @Immutable
  record Forbidden(String detail) implements CompleteOnboardingResult {
    /** Validates RFC 9457 detail hygiene. */
    public Forbidden {
      ProfileValidationSupport.requireSafeProblemDetail(detail);
    }
  }
}
