package org.larpconnect.tayt.migration;

import org.flywaydb.core.api.configuration.FluentConfiguration;

/** Supplies a fresh Flyway {@link FluentConfiguration} instance. */
@FunctionalInterface
interface FlywayConfigurationSupplier {
  FluentConfiguration configure();
}
