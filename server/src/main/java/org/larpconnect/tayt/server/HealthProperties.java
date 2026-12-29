package org.larpconnect.tayt.server;

import com.google.errorprone.annotations.Immutable;
import java.nio.file.Path;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Bound {@code tayt.health.*} operational health properties.
 *
 * @param drainFile non-blank filesystem path of the drain sentinel file
 */
@Immutable
@ConfigurationProperties(prefix = "tayt.health", ignoreUnknownFields = false)
public record HealthProperties(@DefaultValue("/tmp/tayt-drain") String drainFile) {
  /** Trims and validates that {@code drainFile} is non-blank. */
  public HealthProperties {
    var trimmed = drainFile.trim();
    if (trimmed.isEmpty()) {
      throw new IllegalArgumentException("tayt.health.drain-file must not be blank");
    }
    drainFile = trimmed;
  }

  /**
   * Resolves the validated non-blank drain sentinel path.
   *
   * @return filesystem {@link Path} for the drain sentinel file
   */
  public Path drainFilePath() {
    return Path.of(drainFile);
  }
}
