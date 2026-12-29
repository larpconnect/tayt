package org.larpconnect.tayt.database.user;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.larpconnect.tayt.common.text.ControlCharacters;
import org.larpconnect.tayt.common.text.MultilineText;

/** Pure validation, text normalization, and continuation-routing helpers for userland profiles. */
final class UserDatabaseSupport {
  static final int MAX_DISPLAY_NAME_LENGTH = 200;
  static final int MAX_PRONOUNS_LENGTH = 100;
  static final int MAX_BACKGROUND_LENGTH = 2000;

  private UserDatabaseSupport() {}

  static Optional<String> normalizeOptionalReadText(String fieldName, Optional<String> value) {
    return value.map(raw -> requireNonBlankStripped(fieldName, raw));
  }

  static String requireNonBlankStripped(String fieldName, String value) {
    var stripped = value.strip();
    if (stripped.isEmpty()) {
      throw new IllegalArgumentException(fieldName + " must not be blank");
    }
    return stripped;
  }

  static String normalizeSingleLine(String fieldName, String value, int maxLength) {
    if (ControlCharacters.containsControlChar(value)) {
      throw new IllegalArgumentException(fieldName + " must not contain control characters");
    }
    var stripped = requireNonBlankStripped(fieldName, value);
    if (stripped.length() > maxLength) {
      throw new IllegalArgumentException(
          fieldName + " must be at most " + maxLength + " characters");
    }
    return stripped;
  }

  static String normalizeMultiline(String fieldName, String value, int maxLength) {
    return MultilineText.normalizeOptional(value, maxLength)
        .orElseThrow(() -> new IllegalArgumentException(fieldName + " must not be blank"));
  }

  static Optional<String> normalizeOptionalDisplayName(Optional<String> displayName) {
    return displayName.map(raw -> normalizeSingleLine("displayName", raw, MAX_DISPLAY_NAME_LENGTH));
  }

  static OptionalTextMutation normalizeOptionalSingleLineMutation(
      String fieldName, OptionalTextMutation mutation, int maxLength) {
    return switch (mutation) {
      case OptionalTextMutation.Unchanged unchanged -> unchanged;
      case OptionalTextMutation.Clear clear -> clear;
      case OptionalTextMutation.Set(var raw) ->
          new OptionalTextMutation.Set(normalizeSingleLine(fieldName, raw, maxLength));
    };
  }

  static OptionalTextMutation normalizeOptionalMultilineMutation(
      String fieldName, OptionalTextMutation mutation, int maxLength) {
    return switch (mutation) {
      case OptionalTextMutation.Unchanged unchanged -> unchanged;
      case OptionalTextMutation.Clear clear -> clear;
      case OptionalTextMutation.Set(var raw) ->
          new OptionalTextMutation.Set(normalizeMultiline(fieldName, raw, maxLength));
    };
  }

  static int requirePositiveSortOrder(int sortOrder) {
    if (sortOrder <= 0) {
      throw new IllegalArgumentException("sortOrder must be positive: " + sortOrder);
    }
    return sortOrder;
  }

  static int requireNonNegativeCount(String fieldName, int value) {
    if (value < 0) {
      throw new IllegalArgumentException(fieldName + " must not be negative: " + value);
    }
    return value;
  }

  static OffsetDateTime toUtcOffsetDateTime(Instant instant) {
    return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
  }

  static <T> Optional<T> routeProfileUpdate(
      ProfileUpdateCommand command,
      Supplier<Optional<T>> onNoOp,
      Function<String, Optional<T>> onDisplayNameUpdate,
      Supplier<Optional<T>> onTouchOnly) {
    if (command.isNoOp()) {
      return onNoOp.get();
    }
    if (command.displayName().isPresent()) {
      return onDisplayNameUpdate.apply(command.displayName().orElseThrow());
    }
    return onTouchOnly.get();
  }

  static <T> Optional<T> routeProfileRowUpdated(int updatedRows, Supplier<Optional<T>> onUpdated) {
    if (updatedRows > 0) {
      return onUpdated.get();
    }
    return Optional.empty();
  }

  static void dispatchOptionalTextMutation(
      OptionalTextMutation mutation, Consumer<String> onSet, Runnable onClear) {
    Runnable action =
        switch (mutation) {
          case OptionalTextMutation.Unchanged ignored -> () -> {};
          case OptionalTextMutation.Set(var value) -> () -> onSet.accept(value);
          case OptionalTextMutation.Clear ignored -> onClear;
        };
    action.run();
  }

  static Optional<OnboardingCompletionRecord> routeCompletedOnboarding(
      Optional<Instant> completedAt,
      Function<Instant, Optional<OnboardingCompletionRecord>> onCompleted) {
    if (completedAt.isEmpty()) {
      return Optional.empty();
    }
    return onCompleted.apply(completedAt.orElseThrow());
  }

  static Optional<OnboardingCompletionRecord> combineOnboardingCompletion(
      Optional<UserProfileRecord> profile, Instant completeTime) {
    if (profile.isEmpty()) {
      return Optional.empty();
    }
    return Optional.of(new OnboardingCompletionRecord(profile.orElseThrow(), completeTime));
  }
}
