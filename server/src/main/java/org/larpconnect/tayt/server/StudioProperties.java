package org.larpconnect.tayt.server;

import static java.util.Objects.requireNonNull;

import com.google.errorprone.annotations.Immutable;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.server.config.StudioRegistrationSettings;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Bound {@code tayt.studios.*} Studio registration and concurrency properties projected into {@link
 * StudioRegistrationSettings}.
 *
 * @param registration nested {@code tayt.studios.registration.*} mode and ownership quota settings
 * @param maxConcurrency positive concurrency limit for authenticated Studio reads
 * @param create nested {@code tayt.studios.create.*} creation bulkhead settings
 */
@Immutable
@ConfigurationProperties(prefix = "tayt.studios", ignoreUnknownFields = false)
public record StudioProperties(
    @DefaultValue @Nullable Registration registration,
    @DefaultValue("3") int maxConcurrency,
    @DefaultValue @Nullable Create create) {
  /** Rejects explicit {@code null} nested blocks from YAML binding before projection. */
  public StudioProperties {
    // Spring Boot YAML binding or direct callers can pass null (e.g. `registration: null` or
    // `create: null`); fail cleanly with IllegalArgumentException instead of NPE.
    if (registration == null) {
      throw new IllegalArgumentException("tayt.studios.registration must not be null");
    }
    if (create == null) {
      throw new IllegalArgumentException("tayt.studios.create must not be null");
    }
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
    return new StudioRegistrationSettings(
        StudioRegistrationSettings.parseMode(validatedRegistration.mode()),
        validatedRegistration.maxOwnedStudiosPerUser(),
        maxConcurrency,
        validatedCreate.maxConcurrency());
  }

  /**
   * Bound {@code tayt.studios.registration.*} policy properties.
   *
   * @param mode configured registration mode ({@code ADMIN_ONLY} or {@code SELF_SERVE})
   * @param maxOwnedStudiosPerUser positive per-User Studio ownership limit in {@code SELF_SERVE}
   */
  @Immutable
  public record Registration(
      @DefaultValue("ADMIN_ONLY") String mode, @DefaultValue("3") int maxOwnedStudiosPerUser) {}

  /**
   * Bound {@code tayt.studios.create.*} Studio creation bulkhead properties.
   *
   * @param maxConcurrency positive concurrency limit strictly below {@code
   *     tayt.auth.admin.max-concurrency}
   */
  @Immutable
  public record Create(@DefaultValue("2") int maxConcurrency) {}
}
