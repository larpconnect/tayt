package org.larpconnect.tayt.server;

import static com.google.common.base.Preconditions.checkArgument;
import static java.util.Objects.requireNonNull;

import com.google.errorprone.annotations.Immutable;
import java.time.Duration;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.server.config.StudioRegistrationSettings;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Bound {@code tayt.studios.*} Studio registration and concurrency properties projected into {@link
 * StudioRegistrationSettings}.
 *
 * @param registration nested {@code tayt.studios.registration.*} mode, quota, and invite TTL
 *     settings
 * @param maxConcurrency positive concurrency limit for authenticated Studio and own-request reads
 * @param create nested {@code tayt.studios.create.*} creation bulkhead settings
 * @param invites nested {@code tayt.studios.invites.*} invite bulkhead settings
 * @param requests nested {@code tayt.studios.requests.*} approval request bulkhead settings
 */
@Immutable
@ConfigurationProperties(prefix = "tayt.studios", ignoreUnknownFields = false)
public record StudioProperties(
    @DefaultValue @Nullable Registration registration,
    @DefaultValue("3") int maxConcurrency,
    @DefaultValue @Nullable Create create,
    @DefaultValue @Nullable Invites invites,
    @DefaultValue @Nullable Requests requests) {
  /** Rejects explicit {@code null} nested blocks from YAML binding before projection. */
  public StudioProperties {
    checkArgument(registration != null, "tayt.studios.registration must not be null");
    checkArgument(create != null, "tayt.studios.create must not be null");
    checkArgument(invites != null, "tayt.studios.invites must not be null");
    checkArgument(requests != null, "tayt.studios.requests must not be null");
  }

  /**
   * Projects these bound properties into a validated, Spring-free {@link
   * StudioRegistrationSettings} record.
   *
   * @return immutable validated {@link StudioRegistrationSettings}
   */
  public StudioRegistrationSettings toStudioRegistrationSettings() {
    var validatedRegistration = requireNonNull(registration);
    var validatedCreate = requireNonNull(create);
    var validatedInvites = requireNonNull(invites);
    var validatedInspect = requireNonNull(validatedInvites.inspect());
    var validatedRequests = requireNonNull(requests);
    return new StudioRegistrationSettings(
        StudioRegistrationSettings.parseMode(validatedRegistration.mode()),
        validatedRegistration.maxOwnedStudiosPerUser(),
        validatedRegistration.maxOpenRequestsPerUser(),
        requireNonNull(validatedRegistration.inviteTtl()),
        maxConcurrency,
        validatedCreate.maxConcurrency(),
        validatedInvites.maxConcurrency(),
        validatedInspect.maxConcurrency(),
        validatedRequests.maxConcurrency());
  }

  /**
   * Bound {@code tayt.studios.registration.*} policy properties.
   *
   * @param mode configured registration mode ({@code ADMIN_ONLY}, {@code INVITE_ONLY}, {@code
   *     ADMIN_APPROVAL}, or {@code SELF_SERVE})
   * @param maxOwnedStudiosPerUser positive per-User Studio ownership limit
   * @param maxOpenRequestsPerUser positive per-User open Studio request cap in {@code
   *     ADMIN_APPROVAL}
   * @param inviteTtl Studio invite validity duration bounded between {@code 1m} and {@code 90d}
   */
  @Immutable
  public record Registration(
      @DefaultValue("ADMIN_ONLY") String mode,
      @DefaultValue("3") int maxOwnedStudiosPerUser,
      @DefaultValue("1") int maxOpenRequestsPerUser,
      @DefaultValue("7d") @Nullable Duration inviteTtl) {
    /** Rejects explicit {@code null} or empty YAML durations before settings projection. */
    public Registration {
      checkArgument(inviteTtl != null, "tayt.studios.registration.invite-ttl must not be null");
    }
  }

  /**
   * Bound {@code tayt.studios.create.*} Studio creation bulkhead properties.
   *
   * @param maxConcurrency positive concurrency limit strictly below {@code
   *     tayt.auth.admin.max-concurrency}
   */
  @Immutable
  public record Create(@DefaultValue("1") int maxConcurrency) {}

  /**
   * Bound {@code tayt.studios.invites.*} Studio invite bulkhead properties.
   *
   * @param maxConcurrency positive concurrency limit for Instance Admin invite management strictly
   *     below {@code tayt.auth.admin.max-concurrency}
   * @param inspect nested {@code tayt.studios.invites.inspect.*} user-facing inspection bulkhead
   *     settings
   */
  @Immutable
  public record Invites(
      @DefaultValue("1") int maxConcurrency, @DefaultValue @Nullable Inspect inspect) {
    /** Rejects explicit {@code null} nested {@code inspect} blocks from YAML binding. */
    public Invites {
      checkArgument(inspect != null, "tayt.studios.invites.inspect must not be null");
    }

    /**
     * Bound {@code tayt.studios.invites.inspect.*} user-facing invite inspection bulkhead
     * properties.
     *
     * @param maxConcurrency positive concurrency limit strictly below {@code
     *     tayt.auth.admin.max-concurrency}
     */
    @Immutable
    public record Inspect(@DefaultValue("1") int maxConcurrency) {}
  }

  /**
   * Bound {@code tayt.studios.requests.*} Studio approval request bulkhead properties.
   *
   * @param maxConcurrency positive concurrency limit strictly below {@code
   *     tayt.auth.admin.max-concurrency}
   */
  @Immutable
  public record Requests(@DefaultValue("1") int maxConcurrency) {}
}
