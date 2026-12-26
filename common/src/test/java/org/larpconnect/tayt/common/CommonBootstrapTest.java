package org.larpconnect.tayt.common;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

final class CommonBootstrapTest {
  @Test
  void moduleMarkers_defaultInstance_returnsExpectedImmutableTokens() {
    var bootstrap = CommonBootstrap.create();

    assertThat(bootstrap.moduleMarkers()).containsExactly("tayt", "common");
  }

  @Test
  void logBootstrap_validComponentName_completesWithoutError() {
    var bootstrap = CommonBootstrap.create();

    bootstrap.logBootstrap("common");

    assertThat(bootstrap.moduleMarkers()).isNotEmpty();
  }
}
