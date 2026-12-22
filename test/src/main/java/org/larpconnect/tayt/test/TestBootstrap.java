package org.larpconnect.tayt.test;

/** Non-functional bootstrap smoke stub for the test support module. */
public final class TestBootstrap {
  private static final String MODULE_NAME = "test";

  private TestBootstrap() {}

  /** Creates a new bootstrap smoke instance. */
  public static TestBootstrap create() {
    return new TestBootstrap();
  }

  /** Returns the module marker identifier. */
  public String moduleName() {
    return MODULE_NAME;
  }
}
