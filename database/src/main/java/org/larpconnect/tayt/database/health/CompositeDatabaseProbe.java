package org.larpconnect.tayt.database.health;

import java.util.function.BooleanSupplier;

/**
 * Composite {@link DatabaseProbe} reporting availability only when both constituent probes report
 * available, short-circuiting the secondary probe when the primary probe is unavailable.
 */
final class CompositeDatabaseProbe implements DatabaseProbe {
  private final DatabaseProbe primaryProbe;
  private final DatabaseProbe secondaryProbe;

  private CompositeDatabaseProbe(DatabaseProbe primaryProbe, DatabaseProbe secondaryProbe) {
    this.primaryProbe = primaryProbe;
    this.secondaryProbe = secondaryProbe;
  }

  static CompositeDatabaseProbe create(DatabaseProbe primaryProbe, DatabaseProbe secondaryProbe) {
    return new CompositeDatabaseProbe(primaryProbe, secondaryProbe);
  }

  @Override
  public boolean isAvailable() {
    var primaryAvailable = primaryProbe.isAvailable();
    return continueIfAvailable(primaryAvailable, secondaryProbe::isAvailable);
  }

  boolean continueIfAvailable(boolean primaryAvailable, BooleanSupplier secondaryCheck) {
    return primaryAvailable && secondaryCheck.getAsBoolean();
  }
}
