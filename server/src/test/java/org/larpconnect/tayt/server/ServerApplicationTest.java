package org.larpconnect.tayt.server;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

final class ServerApplicationTest {
  @Test
  void bootstrapDelegatesToCommonBootstrap() {
    var application = ServerApplication.create();

    assertThat(application.bootstrap()).containsExactly("tayt", "common");
  }

  @Test
  void mainExecutesWithoutError() {
    ServerApplication.main(new String[0]);

    assertThat(ServerApplication.create().bootstrap()).isNotEmpty();
  }
}
