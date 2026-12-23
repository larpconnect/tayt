package org.larpconnect.tayt.database.health;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.health.contributor.Status;

final class DatabaseHealthIndicatorTest {
  @Test
  void evaluateProbeResult_available_returnsUpWithNoDetails() {
    var indicator = DatabaseHealthIndicator.create(() -> true);

    var health = indicator.evaluateProbeResult(true);

    assertThat(health.getStatus()).isEqualTo(Status.UP);
    assertThat(health.getDetails()).isEmpty();
  }

  @Test
  void evaluateProbeResult_unavailable_returnsDownWithNoDetails() {
    var indicator = DatabaseHealthIndicator.create(() -> false);

    var health = indicator.evaluateProbeResult(false);

    assertThat(health.getStatus()).isEqualTo(Status.DOWN);
    assertThat(health.getDetails()).isEmpty();
  }

  @Test
  void health_probeAvailable_returnsUpWithNoDetails() {
    var indicator = DatabaseHealthIndicator.create(() -> true);

    var health = indicator.health();

    assertThat(health.getStatus()).isEqualTo(Status.UP);
    assertThat(health.getDetails()).isEmpty();
  }

  @Test
  void health_probeUnavailable_returnsDownWithNoDetails() {
    var indicator = DatabaseHealthIndicator.create(() -> false);

    var health = indicator.health();

    assertThat(health.getStatus()).isEqualTo(Status.DOWN);
    assertThat(health.getDetails()).isEmpty();
  }
}
