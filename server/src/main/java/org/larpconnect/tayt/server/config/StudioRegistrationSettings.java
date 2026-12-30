package org.larpconnect.tayt.server.config;

import static com.google.common.base.Preconditions.checkArgument;

import com.google.errorprone.annotations.Immutable;
import java.time.Duration;
import org.larpconnect.tayt.api.auth.StudioRegistrationMode;
import org.larpconnect.tayt.common.text.ControlCharacters;

/**
 * Validated, Spring-free Studio registration and concurrency settings projected from {@code
 * tayt.studios.*}.
 *
 * @param mode active Studio registration mode ({@code ADMIN_ONLY}, {@code INVITE_ONLY}, or {@code
 *     SELF_SERVE})
 * @param maxOwnedStudiosPerUser positive per-User Studio ownership limit in {@code SELF_SERVE} mode
 * @param inviteTtl Studio invite validity duration bounded inclusively between {@code 1m} and
 *     {@code 90d}
 * @param maxConcurrency positive bulkhead concurrency limit for {@code GET /api/v1/studios*}
 * @param createMaxConcurrency positive bulkhead concurrency limit for {@code POST /api/v1/studios}
 * @param invitesMaxConcurrency positive bulkhead concurrency limit for Instance Admin {@code
 *     /api/v1/studioInvites} and {@code :revoke}
 * @param inviteInspectMaxConcurrency positive bulkhead concurrency limit for user-facing {@code
 *     POST /api/v1/studioInvites:inspect}
 */
@Immutable
public record StudioRegistrationSettings(
    StudioRegistrationMode mode,
    int maxOwnedStudiosPerUser,
    Duration inviteTtl,
    int maxConcurrency,
    int createMaxConcurrency,
    int invitesMaxConcurrency,
    int inviteInspectMaxConcurrency) {
  /** Default per-User Studio ownership quota when omitted. */
  public static final int DEFAULT_MAX_OWNED_STUDIOS_PER_USER = 3;

  /** Default lifetime for newly minted Studio invites when omitted ({@code 7d}). */
  public static final Duration DEFAULT_INVITE_TTL = Duration.ofDays(7);

  /** Minimum permitted Studio invite lifetime ({@code 1m}). */
  public static final Duration MIN_INVITE_TTL = Duration.ofMinutes(1);

  /** Maximum permitted Studio invite lifetime ({@code 90d}). */
  public static final Duration MAX_INVITE_TTL = Duration.ofDays(90);

  /** Default Studio read concurrency limit when omitted. */
  public static final int DEFAULT_MAX_CONCURRENCY = 3;

  /** Default Studio creation concurrency limit when omitted. */
  public static final int DEFAULT_CREATE_MAX_CONCURRENCY = 1;

  /** Default Instance Admin Studio invite management concurrency limit when omitted. */
  public static final int DEFAULT_INVITES_MAX_CONCURRENCY = 1;

  /** Default user-facing Studio invite inspection concurrency limit when omitted. */
  public static final int DEFAULT_INVITE_INSPECT_MAX_CONCURRENCY = 1;

  /** Validates ownership quota, invite TTL bounds, and positive concurrency limits. */
  public StudioRegistrationSettings {
    checkArgument(
        maxOwnedStudiosPerUser >= 1,
        "tayt.studios.registration.max-owned-studios-per-user must be at least 1: %s",
        maxOwnedStudiosPerUser);
    checkArgument(
        inviteTtl.compareTo(MIN_INVITE_TTL) >= 0 && inviteTtl.compareTo(MAX_INVITE_TTL) <= 0,
        "tayt.studios.registration.invite-ttl must be between 1m and 90d: %s",
        inviteTtl);
    checkArgument(
        maxConcurrency >= 1, "tayt.studios.max-concurrency must be at least 1: %s", maxConcurrency);
    checkArgument(
        createMaxConcurrency >= 1,
        "tayt.studios.create.max-concurrency must be at least 1: %s",
        createMaxConcurrency);
    checkArgument(
        invitesMaxConcurrency >= 1,
        "tayt.studios.invites.max-concurrency must be at least 1: %s",
        invitesMaxConcurrency);
    checkArgument(
        inviteInspectMaxConcurrency >= 1,
        "tayt.studios.invites.inspect.max-concurrency must be at least 1: %s",
        inviteInspectMaxConcurrency);
  }

  /**
   * Returns fail-closed default settings ({@code ADMIN_ONLY}, max {@code 3} owned Studios, {@code
   * 7d} invite TTL, max {@code 3} concurrent reads, max {@code 1} concurrent create, max {@code 1}
   * concurrent admin invite operation, max {@code 1} concurrent invite inspect).
   *
   * @return default {@link StudioRegistrationSettings}
   */
  public static StudioRegistrationSettings defaults() {
    return new StudioRegistrationSettings(
        StudioRegistrationMode.ADMIN_ONLY,
        DEFAULT_MAX_OWNED_STUDIOS_PER_USER,
        DEFAULT_INVITE_TTL,
        DEFAULT_MAX_CONCURRENCY,
        DEFAULT_CREATE_MAX_CONCURRENCY,
        DEFAULT_INVITES_MAX_CONCURRENCY,
        DEFAULT_INVITE_INSPECT_MAX_CONCURRENCY);
  }

  /** Returns {@code true} when self-serve Studio creation is enabled for onboarded Users. */
  public boolean allowSelfServe() {
    return mode == StudioRegistrationMode.SELF_SERVE;
  }

  /**
   * Parses a raw configured {@code tayt.studios.registration.mode} string strictly against the
   * implemented {@link StudioRegistrationMode} enum variants ({@code ADMIN_ONLY}, {@code
   * INVITE_ONLY}, and {@code SELF_SERVE}), failing closed on blank, unknown, or not-yet-implemented
   * modes.
   *
   * @param rawMode configured registration mode string
   * @return validated {@link StudioRegistrationMode}
   */
  public static StudioRegistrationMode parseMode(String rawMode) {
    checkArgument(
        !ControlCharacters.containsControlChar(rawMode),
        "tayt.studios.registration.mode must not contain control characters");
    var stripped = rawMode.strip();
    return switch (stripped) {
      case "ADMIN_ONLY" -> StudioRegistrationMode.ADMIN_ONLY;
      case "INVITE_ONLY" -> StudioRegistrationMode.INVITE_ONLY;
      case "SELF_SERVE" -> StudioRegistrationMode.SELF_SERVE;
      default ->
          throw new IllegalArgumentException(
              "tayt.studios.registration.mode must be one of [ADMIN_ONLY, INVITE_ONLY,"
                  + " SELF_SERVE]");
    };
  }
}
