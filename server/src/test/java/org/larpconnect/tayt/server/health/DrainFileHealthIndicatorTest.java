package org.larpconnect.tayt.server.health;

import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.health.contributor.Status;

final class DrainFileHealthIndicatorTest {
  @Test
  void evaluateDrainState_fileAbsent_returnsUpWithNoDetails() {
    var indicator = DrainFileHealthIndicator.create(Path.of("unused-drain-file"));

    var health = indicator.evaluateDrainState(false);

    assertThat(health.getStatus()).isEqualTo(Status.UP);
    assertThat(health.getDetails()).isEmpty();
  }

  @Test
  void evaluateDrainState_filePresent_returnsOutOfServiceWithNoDetails() {
    var indicator = DrainFileHealthIndicator.create(Path.of("unused-drain-file"));

    var health = indicator.evaluateDrainState(true);

    assertThat(health.getStatus()).isEqualTo(Status.OUT_OF_SERVICE);
    assertThat(health.getDetails()).isEmpty();
  }

  @Test
  void health_drainFileAbsent_returnsUp(@TempDir Path tempDir) {
    var indicator = DrainFileHealthIndicator.create(tempDir.resolve("tayt-drain"));

    var health = indicator.health(false);

    assertThat(indicator.health().getStatus()).isEqualTo(Status.UP);
    assertThat(requireNonNull(health).getStatus()).isEqualTo(Status.UP);
  }

  @Test
  void health_drainFilePresent_returnsOutOfService(@TempDir Path tempDir) throws IOException {
    var drainFile = tempDir.resolve("tayt-drain");
    Files.createFile(drainFile);
    var indicator = DrainFileHealthIndicator.create(drainFile);

    var health = indicator.health(false);

    assertThat(indicator.health().getStatus()).isEqualTo(Status.OUT_OF_SERVICE);
    assertThat(requireNonNull(health).getStatus()).isEqualTo(Status.OUT_OF_SERVICE);
  }

  @Test
  void health_drainFileRemovedAfterCreation_recoversToUp(@TempDir Path tempDir) throws IOException {
    var drainFile = tempDir.resolve("tayt-drain");
    Files.createFile(drainFile);
    var indicator = DrainFileHealthIndicator.create(drainFile);
    Files.delete(drainFile);

    var health = indicator.health();

    assertThat(health.getStatus()).isEqualTo(Status.UP);
  }
}
