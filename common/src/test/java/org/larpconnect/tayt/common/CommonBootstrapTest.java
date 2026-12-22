package org.larpconnect.tayt.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

final class CommonBootstrapTest {
  @Test
  void moduleMarkersReturnsExpectedImmutableTokens() {
    var bootstrap = CommonBootstrap.create();

    assertThat(bootstrap.moduleMarkers()).containsExactly("tayt", "common");
  }

  @Test
  void logBootstrapCompletesWithoutError() {
    var bootstrap = CommonBootstrap.create();

    bootstrap.logBootstrap("common");

    assertThat(bootstrap.moduleMarkers()).isNotEmpty();
  }
}
