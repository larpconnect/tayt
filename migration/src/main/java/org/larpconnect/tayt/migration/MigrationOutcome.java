package org.larpconnect.tayt.migration;

import com.google.errorprone.annotations.Immutable;

/** Outcome of executing Flyway database migrations. */
@Immutable
sealed interface MigrationOutcome permits MigrationOutcome.Succeeded, MigrationOutcome.Failed {

  /** Migrations completed cleanly or were already up to date. */
  @Immutable
  record Succeeded(int migrationsExecuted, String targetSchemaVersion)
      implements MigrationOutcome {}

  /** Migration execution failed with a non-secret diagnostic message. */
  @Immutable
  record Failed(String reason) implements MigrationOutcome {}
}
