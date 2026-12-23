package org.larpconnect.tayt.api.health;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

final class HealthResponseTest {
  @Test
  void status_upAndDownInstances_exposesExpectedEnumValue() {
    var upResponse = new HealthResponse(HealthStatus.UP);
    var downResponse = new HealthResponse(HealthStatus.DOWN);

    assertThat(upResponse.status()).isEqualTo(HealthStatus.UP);
    assertThat(downResponse.status()).isEqualTo(HealthStatus.DOWN);
  }

  @Test
  void equals_acrossValueEqualityBranches_matchesStatus() {
    var response = new HealthResponse(HealthStatus.UP);
    var sameReference = response;
    var equalCopy = new HealthResponse(HealthStatus.UP);
    var differentStatus = new HealthResponse(HealthStatus.DOWN);

    assertThat(response)
        .isEqualTo(sameReference)
        .isEqualTo(equalCopy)
        .hasSameHashCodeAs(equalCopy)
        .isNotEqualTo(differentStatus)
        .isNotEqualTo(null)
        .isNotEqualTo("UP");
  }

  @Test
  void toString_upAndDownInstances_includesStatusName() {
    assertThat(new HealthResponse(HealthStatus.UP).toString()).contains("UP");
    assertThat(new HealthResponse(HealthStatus.DOWN).toString()).contains("DOWN");
  }

  @Test
  void values_healthStatusEnum_containsUpAndDown() {
    assertThat(HealthStatus.values()).containsExactly(HealthStatus.UP, HealthStatus.DOWN);
    assertThat(HealthStatus.valueOf("UP")).isEqualTo(HealthStatus.UP);
    assertThat(HealthStatus.valueOf("DOWN")).isEqualTo(HealthStatus.DOWN);
  }
}
