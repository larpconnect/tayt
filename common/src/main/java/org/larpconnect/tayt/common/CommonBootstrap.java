package org.larpconnect.tayt.common;

import com.google.common.collect.ImmutableList;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Non-functional bootstrap smoke stub for the common library module. */
public final class CommonBootstrap {
  private final Logger logger = LoggerFactory.getLogger(CommonBootstrap.class);

  private CommonBootstrap() {}

  /** Creates a new bootstrap smoke instance. */
  public static CommonBootstrap create() {
    return new CommonBootstrap();
  }

  /** Returns the module marker tokens using Guava immutable collections. */
  public ImmutableList<String> moduleMarkers() {
    return ImmutableList.of("tayt", "common");
  }

  /** Emits a diagnostic debug entry via SLF4J for the given component. */
  public void logBootstrap(String component) {
    logger.debug("Bootstrap ready for component: {}", component);
  }
}
