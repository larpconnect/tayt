package org.larpconnect.tayt.server.health;

import com.google.errorprone.annotations.Immutable;
import java.nio.file.Files;
import java.nio.file.Path;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;

/**
 * Immutable, thread-safe {@link HealthIndicator} that reports {@code OUT_OF_SERVICE} while a
 * configured drain sentinel file exists and {@code UP} when it is absent.
 */
@Immutable
public final class DrainFileHealthIndicator implements HealthIndicator {
  private final Path drainFile;

  private DrainFileHealthIndicator(Path drainFile) {
    this.drainFile = drainFile;
  }

  /**
   * Creates a new {@link DrainFileHealthIndicator} watching the given drain file path.
   *
   * @param drainFile filesystem path of the drain sentinel file
   * @return configured {@link DrainFileHealthIndicator}
   */
  public static DrainFileHealthIndicator create(Path drainFile) {
    return new DrainFileHealthIndicator(drainFile);
  }

  @Override
  public Health health() {
    var drainFilePresent = isDrainFilePresent();
    return evaluateDrainState(drainFilePresent);
  }

  private boolean isDrainFilePresent() {
    return Files.exists(drainFile);
  }

  Health evaluateDrainState(boolean drainFilePresent) {
    return drainFilePresent ? Health.outOfService().build() : Health.up().build();
  }
}
