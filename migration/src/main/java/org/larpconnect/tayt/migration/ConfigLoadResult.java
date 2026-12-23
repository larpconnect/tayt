package org.larpconnect.tayt.migration;

import com.google.errorprone.annotations.Immutable;

/** Result of loading and validating {@link MigrationConfig} from the process environment. */
@Immutable
sealed interface ConfigLoadResult permits ConfigLoadResult.Loaded, ConfigLoadResult.Invalid {

  /** Configuration loaded and validated successfully. */
  @Immutable
  record Loaded(MigrationConfig config) implements ConfigLoadResult {}

  /** Configuration failed validation and must fail closed without connecting. */
  @Immutable
  record Invalid(String reason) implements ConfigLoadResult {}
}
