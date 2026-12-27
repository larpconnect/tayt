package org.larpconnect.tayt.database.user;

import com.google.errorprone.annotations.Immutable;

/**
 * Three-state mutation model for optional {@code 1:0..1} user profile text attributes ({@code
 * pronouns} and {@code background}).
 */
@Immutable
public sealed interface OptionalTextMutation
    permits OptionalTextMutation.Unchanged, OptionalTextMutation.Set, OptionalTextMutation.Clear {

  /** Leaves the optional attribute untouched in persistence. */
  @Immutable
  record Unchanged() implements OptionalTextMutation {}

  /**
   * Inserts or updates the optional attribute's {@code 1:0..1} projection row with a non-blank
   * value.
   *
   * @param value non-blank attribute value
   */
  @Immutable
  record Set(String value) implements OptionalTextMutation {
    /** Rejects blank text values so {@code 1:0..1} projections never store blank strings. */
    public Set {
      if (value.strip().isEmpty()) {
        throw new IllegalArgumentException("Optional text value must not be blank");
      }
    }
  }

  /** Clears the optional attribute by deleting its {@code 1:0..1} projection row. */
  @Immutable
  record Clear() implements OptionalTextMutation {}
}
