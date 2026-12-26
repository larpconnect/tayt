package org.larpconnect.tayt.test;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

final class TestBootstrapTest {
  @Test
  void moduleName_defaultInstance_returnsTestIdentifier() {
    var bootstrap = TestBootstrap.create();

    assertThat(bootstrap.moduleName()).isEqualTo("test");
  }
}
