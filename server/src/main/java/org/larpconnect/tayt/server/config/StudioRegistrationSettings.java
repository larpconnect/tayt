package org.larpconnect.tayt.server.config;

import com.google.errorprone.annotations.Immutable;
import org.larpconnect.tayt.api.auth.StudioRegistrationMode;
import org.larpconnect.tayt.common.text.ControlCharacters;

/**
 * Validated, Spring-free Studio registration and concurrency settings projected from {@code
 * tayt.studios.*}.
 *
 * @param mode active Studio registration mode ({@code ADMIN_ONLY} or {@code SELF_SERVE})
 * @param maxOwnedStudiosPerUser positive per-User Studio ownership limit in {@code SELF_SERVE} mode
 * @param maxConcurrency positive bulkhead concurrency limit for {@code GET /api/v1/studios*}
 * @param createMaxConcurrency positive bulkhead concurrency limit for {@code POST /api/v1/studios}
 */
@Immutable
public record StudioRegistrationSettings(
    StudioRegistrationMode mode,
    int maxOwnedStudiosPerUser,
    int maxConcurrency,
    int createMaxConcurrency) {
  /** Default per-User Studio ownership quota when omitted. */
  public static final int DEFAULT_MAX_OWNED_STUDIOS_PER_USER = 3;

  /** Default Studio read concurrency limit when omitted. */
  public static final int DEFAULT_MAX_CONCURRENCY = 3;

  /** Default Studio creation concurrency limit when omitted. */
  public static final int DEFAULT_CREATE_MAX_CONCURRENCY = 2;

  /** Validates positive ownership quota and positive read/create concurrency bounds. */
  public StudioRegistrationSettings {
    if (maxOwnedStudiosPerUser < 1) {
      throw new IllegalArgumentException(
          "tayt.studios.registration.max-owned-studios-per-user must be at least 1: "
              + maxOwnedStudiosPerUser);
    }
    if (maxConcurrency < 1) {
      throw new IllegalArgumentException(
          "tayt.studios.max-concurrency must be at least 1: " + maxConcurrency);
    }
    if (createMaxConcurrency < 1) {
      throw new IllegalArgumentException(
          "tayt.studios.create.max-concurrency must be at least 1: " + createMaxConcurrency);
    }
  }

  /**
   * Returns fail-closed default settings ({@code ADMIN_ONLY}, max {@code 3} owned Studios, max
   * {@code 3} concurrent reads, max {@code 2} concurrent creates).
   *
   * @return default {@link StudioRegistrationSettings}
   */
  public static StudioRegistrationSettings defaults() {
    return new StudioRegistrationSettings(
        StudioRegistrationMode.ADMIN_ONLY,
        DEFAULT_MAX_OWNED_STUDIOS_PER_USER,
        DEFAULT_MAX_CONCURRENCY,
        DEFAULT_CREATE_MAX_CONCURRENCY);
  }

  /** Returns {@code true} when self-serve Studio creation is enabled for onboarded Users. */
  public boolean allowSelfServe() {
    return mode == StudioRegistrationMode.SELF_SERVE;
  }

  /**
   * Parses a raw configured {@code tayt.studios.registration.mode} string strictly against the
   * implemented {@link StudioRegistrationMode} enum variants ({@code ADMIN_ONLY} and {@code
   * SELF_SERVE}), failing closed on blank, unknown, or not-yet-implemented modes.
   *
   * @param rawMode configured registration mode string
   * @return validated {@link StudioRegistrationMode}
   */
  public static StudioRegistrationMode parseMode(String rawMode) {
    if (ControlCharacters.containsControlChar(rawMode)) {
      throw new IllegalArgumentException(
          "tayt.studios.registration.mode must not contain control characters");
    }
    var stripped = rawMode.strip();
    return switch (stripped) {
      case "ADMIN_ONLY" -> StudioRegistrationMode.ADMIN_ONLY;
      case "SELF_SERVE" -> StudioRegistrationMode.SELF_SERVE;
      default ->
          throw new IllegalArgumentException(
              "tayt.studios.registration.mode must be one of [ADMIN_ONLY, SELF_SERVE]");
    };
  }
}
