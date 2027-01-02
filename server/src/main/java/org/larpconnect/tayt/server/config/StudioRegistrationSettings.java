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
 * @param mode active Studio registration mode ({@code ADMIN_ONLY}, {@code INVITE_ONLY}, {@code
 *     ADMIN_APPROVAL}, or {@code SELF_SERVE})
 * @param maxOwnedStudiosPerUser positive per-User Studio ownership limit
 * @param maxOpenRequestsPerUser positive per-User open Studio request limit in {@code
 *     ADMIN_APPROVAL} mode
 * @param inviteTtl Studio invite validity duration bounded inclusively between {@code 1m} and
 *     {@code 90d}
 * @param maxConcurrency positive bulkhead concurrency limit for {@code GET /api/v1/studios*} and
 *     {@code GET /api/v1/studioRequests?mine=true}
 * @param createMaxConcurrency positive bulkhead concurrency limit for {@code POST /api/v1/studios}
 * @param invitesMaxConcurrency positive bulkhead concurrency limit for Instance Admin {@code
 *     /api/v1/studioInvites} and {@code :revoke}
 * @param inviteInspectMaxConcurrency positive bulkhead concurrency limit for user-facing {@code
 *     POST /api/v1/studioInvites:inspect}
 * @param requestsMaxConcurrency positive bulkhead concurrency limit for {@code @AdminDatabase}
 *     {@code /api/v1/studioRequests*} operations
 */
@Immutable
public record StudioRegistrationSettings(
    StudioRegistrationMode mode,
    int maxOwnedStudiosPerUser,
    int maxOpenRequestsPerUser,
    Duration inviteTtl,
    int maxConcurrency,
    int createMaxConcurrency,
    int invitesMaxConcurrency,
    int inviteInspectMaxConcurrency,
    int requestsMaxConcurrency) {
  /** Default per-User Studio ownership quota when omitted. */
  public static final int DEFAULT_MAX_OWNED_STUDIOS_PER_USER = 3;

  /** Default per-User open Studio approval request limit when omitted. */
  public static final int DEFAULT_MAX_OPEN_REQUESTS_PER_USER = 1;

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

  /** Default Studio approval request concurrency limit when omitted. */
  public static final int DEFAULT_REQUESTS_MAX_CONCURRENCY = 1;

  /** Validates ownership and request quotas, invite TTL bounds, and positive concurrency limits. */
  public StudioRegistrationSettings {
    checkArgument(
        maxOwnedStudiosPerUser >= 1,
        "tayt.studios.registration.max-owned-studios-per-user must be at least 1: %s",
        maxOwnedStudiosPerUser);
    checkArgument(
        maxOpenRequestsPerUser >= 1,
        "tayt.studios.registration.max-open-requests-per-user must be at least 1: %s",
        maxOpenRequestsPerUser);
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
    checkArgument(
        requestsMaxConcurrency >= 1,
        "tayt.studios.requests.max-concurrency must be at least 1: %s",
        requestsMaxConcurrency);
  }

  /**
   * Returns fail-closed default settings ({@code ADMIN_ONLY}, max {@code 3} owned Studios, max
   * {@code 1} open request, {@code 7d} invite TTL, max {@code 3} concurrent reads, and {@code 1}
   * permit each for create, admin invites, invite inspect, and approval requests).
   *
   * @return default {@link StudioRegistrationSettings}
   */
  public static StudioRegistrationSettings defaults() {
    return new StudioRegistrationSettings(
        StudioRegistrationMode.ADMIN_ONLY,
        DEFAULT_MAX_OWNED_STUDIOS_PER_USER,
        DEFAULT_MAX_OPEN_REQUESTS_PER_USER,
        DEFAULT_INVITE_TTL,
        DEFAULT_MAX_CONCURRENCY,
        DEFAULT_CREATE_MAX_CONCURRENCY,
        DEFAULT_INVITES_MAX_CONCURRENCY,
        DEFAULT_INVITE_INSPECT_MAX_CONCURRENCY,
        DEFAULT_REQUESTS_MAX_CONCURRENCY);
  }

  /**
   * Parses a raw configured {@code tayt.studios.registration.mode} string strictly against all four
   * {@link StudioRegistrationMode} enum variants ({@code ADMIN_ONLY}, {@code INVITE_ONLY}, {@code
   * ADMIN_APPROVAL}, and {@code SELF_SERVE}), failing closed on blank or unknown modes.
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
      case "ADMIN_APPROVAL" -> StudioRegistrationMode.ADMIN_APPROVAL;
      case "SELF_SERVE" -> StudioRegistrationMode.SELF_SERVE;
      default ->
          throw new IllegalArgumentException(
              "tayt.studios.registration.mode must be one of [ADMIN_ONLY, INVITE_ONLY,"
                  + " ADMIN_APPROVAL, SELF_SERVE]");
    };
  }
}
