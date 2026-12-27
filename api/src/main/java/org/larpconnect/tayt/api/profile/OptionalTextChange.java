package org.larpconnect.tayt.api.profile;

import com.google.errorprone.annotations.Immutable;

/**
 * Three-state mutation intent for an optional {@code 1:0..1} Profile text attribute ({@code
 * pronouns} or {@code background}) after AIP-161 {@code updateMask} resolution.
 */
@Immutable
public sealed interface OptionalTextChange
    permits OptionalTextChange.Unchanged, OptionalTextChange.Set, OptionalTextChange.Clear {

  /** Leave the existing attribute untouched. */
  @Immutable
  record Unchanged() implements OptionalTextChange {}

  /**
   * Persist the validated, trimmed attribute value (inserting or updating its {@code 1:0..1} row).
   *
   * @param value validated non-blank attribute value
   */
  @Immutable
  record Set(String value) implements OptionalTextChange {
    /** Ensures {@code value} is non-blank. */
    public Set {
      if (value.isBlank()) {
        throw new IllegalArgumentException("OptionalTextChange.Set value must be non-blank");
      }
    }
  }

  /** Clear the attribute by deleting its {@code 1:0..1} row if present. */
  @Immutable
  record Clear() implements OptionalTextChange {}
}
