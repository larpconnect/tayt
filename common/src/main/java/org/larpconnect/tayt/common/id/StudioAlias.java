package org.larpconnect.tayt.common.id;

import static com.google.common.base.Preconditions.checkArgument;

import com.google.common.collect.ImmutableSet;
import com.google.errorprone.annotations.Immutable;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Validated, non-UUID lowercase kebab-case public alias for a Studio ({@code
 * tayt_user.studios.alias}).
 *
 * <p>Every {@code StudioAlias} is strictly disjoint from RFC 9562 UUIDs: it must be {@code 3..63}
 * characters long, start with an ASCII lowercase letter ({@code [a-z]}), match {@code
 * ^[a-z][a-z0-9]*(?:-[a-z0-9]+)*$}, exclude reserved route tokens, and never match {@code
 * 8-4-4-4-12} or {@code 32}-character lowercase hexadecimal UUID shapes.
 *
 * @param value validated Studio alias string
 */
@Immutable
public record StudioAlias(String value) {
  /** Minimum permitted length of a {@link StudioAlias}. */
  public static final int MIN_LENGTH = 3;

  /** Maximum permitted length of a {@link StudioAlias}. */
  public static final int MAX_LENGTH = 63;

  /** Reserved application route tokens forbidden as {@link StudioAlias} values. */
  public static final ImmutableSet<String> RESERVED_TOKENS =
      ImmutableSet.of(
          "admin",
          "api",
          "auth",
          "healthz",
          "login",
          "logout",
          "me",
          "new",
          "pronoun-presets",
          "pronounpresets",
          "session",
          "studio-invites",
          "studio-requests",
          "studios",
          "users",
          "well-known");

  // Mathematically equivalent to ^[a-z][a-z0-9]*(?:-[a-z0-9]+)*$ with zero nested quantifiers so
  // FindSecBugs REDOS analysis verifies linear-time matching without suppressions.
  private static final Pattern KEBAB_ALIAS_PATTERN = Pattern.compile("^[a-z](?:-?[a-z0-9])*$");
  private static final Pattern HYPHENATED_UUID_SHAPE =
      Pattern.compile("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$");
  private static final Pattern COMPACT_UUID_SHAPE = Pattern.compile("^[0-9a-f]{32}$");

  /** Validates all {@link StudioAlias} length, syntax, reserved-token, and non-UUID invariants. */
  public StudioAlias {
    throwIfInvalid(validationError(value));
  }

  /** Returns {@code true} if {@code raw} satisfies all {@link StudioAlias} invariants. */
  public static boolean isValid(String raw) {
    return validationError(raw).isEmpty();
  }

  /**
   * Parses {@code raw} into a validated {@link StudioAlias}.
   *
   * @throws IllegalArgumentException if {@code raw} violates any {@link StudioAlias} invariant
   */
  public static StudioAlias parse(String raw) {
    return new StudioAlias(raw);
  }

  /**
   * Attempts to parse {@code raw} into a {@link StudioAlias}, returning {@link Optional#empty()}
   * when {@code raw} is invalid.
   */
  public static Optional<StudioAlias> tryParse(String raw) {
    try {
      return Optional.of(parse(raw));
    } catch (IllegalArgumentException ignored) {
      // Invalid alias syntax is expected on tryParse; return empty without validating twice.
      return Optional.empty();
    }
  }

  private static Optional<String> validationError(String value) {
    if (value.length() < MIN_LENGTH || value.length() > MAX_LENGTH) {
      return Optional.of(
          "Studio alias length must be between " + MIN_LENGTH + " and " + MAX_LENGTH + " chars");
    }
    if (!KEBAB_ALIAS_PATTERN.matcher(value).matches()) {
      return Optional.of(
          "Studio alias must start with [a-z] and contain only lowercase kebab-case segments");
    }
    if (RESERVED_TOKENS.contains(value)) {
      return Optional.of("Studio alias must not be a reserved route token");
    }
    if (HYPHENATED_UUID_SHAPE.matcher(value).matches()
        || COMPACT_UUID_SHAPE.matcher(value).matches()) {
      return Optional.of("Studio alias must not match a UUID shape");
    }
    return Optional.empty();
  }

  private static void throwIfInvalid(Optional<String> error) {
    checkArgument(error.isEmpty(), "%s", error.orElse(""));
  }
}
