package org.larpconnect.tayt.server;

import com.google.common.collect.ImmutableList;
import org.larpconnect.tayt.common.CommonBootstrap;

/** Non-functional bootstrap entry point for the Tayt server application. */
public final class ServerApplication {
  private final CommonBootstrap commonBootstrap = CommonBootstrap.create();

  private ServerApplication() {}

  /** Creates a new bootstrap application instance. */
  static ServerApplication create() {
    return new ServerApplication();
  }

  /**
   * Application entry point for bootstrap verification.
   *
   * @param args command-line arguments (unused in bootstrap foundation)
   */
  public static void main(String[] args) {
    create().bootstrap();
  }

  ImmutableList<String> bootstrap() {
    commonBootstrap.logBootstrap("server");
    return commonBootstrap.moduleMarkers();
  }
}
