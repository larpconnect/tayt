package org.larpconnect.tayt.migration;

import org.jspecify.annotations.Nullable;

/** Looks up environment variable values by name. */
@FunctionalInterface
interface EnvironmentLookup {
  @Nullable String get(String name);
}
