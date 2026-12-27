package org.larpconnect.tayt.api.profile;

import com.google.common.base.Splitter;
import com.google.common.collect.ImmutableSet;
import java.net.URI;
import java.util.Optional;
import java.util.function.BiFunction;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.text.ControlCharacters;
import org.larpconnect.tayt.common.text.MultilineText;

/**
 * Pure Logic Operation validating AIP-122 user targets, AIP-161 {@code updateMask} expressions, and
 * Profile field bounds, exposing continuation-passing routers so {@link ProfileController} remains
 * a logic-free Integration (CC = 1).
 */
final class ProfileInputValidator {
  private static final String INVALID_USER_DETAIL =
      "User path parameter must be 'me' or a valid RFC 9562 UUIDv4.";
  private static final String INVALID_MASK_DETAIL =
      "updateMask must be empty, '*', or a comma-separated list of displayName, pronouns, or"
          + " background.";
  private static final String DISPLAY_NAME_REQUIRED_DETAIL =
      "displayName must be non-blank (1..200 characters) without control characters.";
  private static final String PRONOUNS_INVALID_DETAIL =
      "pronouns must be at most 100 characters without control characters.";
  private static final String BACKGROUND_INVALID_DETAIL =
      "background must be at most 2000 characters without disallowed control characters.";

  private static final Splitter MASK_SPLITTER = Splitter.on(',');
  private static final ImmutableSet<ProfileField> ALL_FIELDS =
      ImmutableSet.of(ProfileField.DISPLAY_NAME, ProfileField.PRONOUNS, ProfileField.BACKGROUND);

  private ProfileInputValidator() {}

  static ProfileInputValidator create() {
    return new ProfileInputValidator();
  }

  <T> T routeTarget(
      String rawUser, Function<UserResourceTarget, T> onValid, Function<String, T> onInvalid) {
    var target = parseTarget(rawUser);
    if (target.isEmpty()) {
      return onInvalid.apply(INVALID_USER_DETAIL);
    }
    return onValid.apply(target.orElseThrow());
  }

  <T> T routePatch(
      String rawUser,
      @Nullable String rawUpdateMask,
      ProfileUpdateRequest body,
      BiFunction<UserResourceTarget, ProfileMutation, T> onValid,
      BiFunction<String, URI, T> onInvalid) {
    var target = parseTarget(rawUser);
    if (target.isEmpty()) {
      return onInvalid.apply(
          INVALID_USER_DETAIL, ProfileValidationSupport.PROFILE_FALLBACK_INSTANCE);
    }
    var outcome = parseMutation(body, rawUpdateMask, false);
    return dispatchMutation(
        target.orElseThrow(),
        outcome,
        ProfileValidationSupport.safeProfileInstance(rawUser),
        onValid,
        onInvalid);
  }

  <T> T routeOnboarding(
      String rawUser,
      CompleteOnboardingRequest body,
      BiFunction<UserResourceTarget, ProfileMutation, T> onValid,
      BiFunction<String, URI, T> onInvalid) {
    var target = parseTarget(rawUser);
    if (target.isEmpty()) {
      return onInvalid.apply(
          INVALID_USER_DETAIL, ProfileValidationSupport.ONBOARDING_FALLBACK_INSTANCE);
    }
    var outcome = parseMutation(body.profile(), body.updateMask(), true);
    return dispatchMutation(
        target.orElseThrow(),
        outcome,
        ProfileValidationSupport.safeOnboardingInstance(rawUser),
        onValid,
        onInvalid);
  }

  static Optional<UserResourceTarget> parseTarget(String rawUser) {
    if ("me".equals(rawUser)) {
      return Optional.of(new UserResourceTarget.Me());
    }
    if (ProfileValidationSupport.isCanonicalUuidV4(rawUser)) {
      return Optional.of(new UserResourceTarget.ByPublicId(PublicUserId.parse(rawUser)));
    }
    return Optional.empty();
  }

  private static <T> T dispatchMutation(
      UserResourceTarget target,
      ValidationOutcome<ProfileMutation> outcome,
      URI instance,
      BiFunction<UserResourceTarget, ProfileMutation, T> onValid,
      BiFunction<String, URI, T> onInvalid) {
    return switch (outcome) {
      case ValidationOutcome.Valid<ProfileMutation>(var mutation) ->
          onValid.apply(target, mutation);
      case ValidationOutcome.Invalid<ProfileMutation>(var detail) ->
          onInvalid.apply(detail, instance);
    };
  }

  private static ValidationOutcome<ProfileMutation> parseMutation(
      ProfileUpdateRequest body,
      @Nullable String rawUpdateMask,
      boolean requireDisplayNameWhenUnmasked) {
    if (rawUpdateMask == null) {
      return buildUnmaskedMutation(body, requireDisplayNameWhenUnmasked);
    }
    if (rawUpdateMask.isEmpty()) {
      return new ValidationOutcome.Valid<>(
          new ProfileMutation(
              Optional.empty(),
              new OptionalTextChange.Unchanged(),
              new OptionalTextChange.Unchanged()));
    }
    return switch (parseExplicitMask(rawUpdateMask)) {
      case ValidationOutcome.Invalid<ImmutableSet<ProfileField>>(var detail) ->
          new ValidationOutcome.Invalid<>(detail);
      case ValidationOutcome.Valid<ImmutableSet<ProfileField>>(var fields) ->
          buildMaskedMutation(body, fields);
    };
  }

  private static ValidationOutcome<ImmutableSet<ProfileField>> parseExplicitMask(
      String rawUpdateMask) {
    if (rawUpdateMask.length() > ProfileValidationSupport.MAX_UPDATE_MASK_LENGTH
        || ControlCharacters.containsControlChar(rawUpdateMask)) {
      return new ValidationOutcome.Invalid<>(INVALID_MASK_DETAIL);
    }
    if ("*".equals(rawUpdateMask.trim())) {
      return new ValidationOutcome.Valid<>(ALL_FIELDS);
    }
    var fields = ImmutableSet.<ProfileField>builder();
    for (var segment : MASK_SPLITTER.split(rawUpdateMask)) {
      var parsed = parseMaskSegment(segment.trim());
      if (parsed.isEmpty()) {
        return new ValidationOutcome.Invalid<>(INVALID_MASK_DETAIL);
      }
      fields.add(parsed.orElseThrow());
    }
    return new ValidationOutcome.Valid<>(fields.build());
  }

  private static Optional<ProfileField> parseMaskSegment(String segment) {
    return switch (segment) {
      case "displayName" -> Optional.of(ProfileField.DISPLAY_NAME);
      case "pronouns" -> Optional.of(ProfileField.PRONOUNS);
      case "background" -> Optional.of(ProfileField.BACKGROUND);
      default -> Optional.empty();
    };
  }

  private static ValidationOutcome<ProfileMutation> buildUnmaskedMutation(
      ProfileUpdateRequest body, boolean requireDisplayName) {
    return switch (validateDisplayName(body.displayName(), requireDisplayName)) {
      case ValidationOutcome.Invalid<Optional<String>>(var detail) ->
          new ValidationOutcome.Invalid<>(detail);
      case ValidationOutcome.Valid<Optional<String>>(var displayName) ->
          resolvePronounsAndBackground(
              displayName, body.pronouns(), true, body.background(), true, false);
    };
  }

  private static ValidationOutcome<ProfileMutation> buildMaskedMutation(
      ProfileUpdateRequest body, ImmutableSet<ProfileField> fields) {
    var displayNameOutcome =
        fields.contains(ProfileField.DISPLAY_NAME)
            ? validateDisplayName(body.displayName(), true)
            : new ValidationOutcome.Valid<>(Optional.<String>empty());
    return switch (displayNameOutcome) {
      case ValidationOutcome.Invalid<Optional<String>>(var detail) ->
          new ValidationOutcome.Invalid<>(detail);
      case ValidationOutcome.Valid<Optional<String>>(var displayName) ->
          resolvePronounsAndBackground(
              displayName,
              body.pronouns(),
              fields.contains(ProfileField.PRONOUNS),
              body.background(),
              fields.contains(ProfileField.BACKGROUND),
              true);
    };
  }

  private static ValidationOutcome<ProfileMutation> resolvePronounsAndBackground(
      Optional<String> displayName,
      @Nullable String rawPronouns,
      boolean includePronouns,
      @Nullable String rawBackground,
      boolean includeBackground,
      boolean clearWhenBlank) {
    var pronounsOutcome =
        includePronouns
            ? validatePronouns(rawPronouns, clearWhenBlank)
            : new ValidationOutcome.Valid<OptionalTextChange>(new OptionalTextChange.Unchanged());
    return switch (pronounsOutcome) {
      case ValidationOutcome.Invalid<OptionalTextChange>(var detail) ->
          new ValidationOutcome.Invalid<>(detail);
      case ValidationOutcome.Valid<OptionalTextChange>(var pronouns) ->
          resolveBackground(
              displayName, pronouns, rawBackground, includeBackground, clearWhenBlank);
    };
  }

  private static ValidationOutcome<ProfileMutation> resolveBackground(
      Optional<String> displayName,
      OptionalTextChange pronouns,
      @Nullable String rawBackground,
      boolean includeBackground,
      boolean clearWhenBlank) {
    var backgroundOutcome =
        includeBackground
            ? validateBackground(rawBackground, clearWhenBlank)
            : new ValidationOutcome.Valid<OptionalTextChange>(new OptionalTextChange.Unchanged());
    return switch (backgroundOutcome) {
      case ValidationOutcome.Invalid<OptionalTextChange>(var detail) ->
          new ValidationOutcome.Invalid<>(detail);
      case ValidationOutcome.Valid<OptionalTextChange>(var background) ->
          new ValidationOutcome.Valid<>(new ProfileMutation(displayName, pronouns, background));
    };
  }

  private static ValidationOutcome<Optional<String>> validateDisplayName(
      @Nullable String rawDisplayName, boolean required) {
    if (rawDisplayName == null) {
      return required
          ? new ValidationOutcome.Invalid<>(DISPLAY_NAME_REQUIRED_DETAIL)
          : new ValidationOutcome.Valid<>(Optional.empty());
    }
    if (ControlCharacters.containsControlChar(rawDisplayName)) {
      return new ValidationOutcome.Invalid<>(DISPLAY_NAME_REQUIRED_DETAIL);
    }
    var trimmed = rawDisplayName.strip();
    if (trimmed.isEmpty() || trimmed.length() > ProfileValidationSupport.MAX_DISPLAY_NAME_LENGTH) {
      return new ValidationOutcome.Invalid<>(DISPLAY_NAME_REQUIRED_DETAIL);
    }
    return new ValidationOutcome.Valid<>(Optional.of(trimmed));
  }

  private static ValidationOutcome<OptionalTextChange> validatePronouns(
      @Nullable String rawPronouns, boolean clearWhenBlank) {
    if (rawPronouns == null) {
      return new ValidationOutcome.Valid<>(
          clearWhenBlank ? new OptionalTextChange.Clear() : new OptionalTextChange.Unchanged());
    }
    if (ControlCharacters.containsControlChar(rawPronouns)) {
      return new ValidationOutcome.Invalid<>(PRONOUNS_INVALID_DETAIL);
    }
    var trimmed = rawPronouns.strip();
    if (trimmed.isEmpty()) {
      return new ValidationOutcome.Valid<>(
          clearWhenBlank ? new OptionalTextChange.Clear() : new OptionalTextChange.Unchanged());
    }
    if (trimmed.length() > ProfileValidationSupport.MAX_PRONOUNS_LENGTH) {
      return new ValidationOutcome.Invalid<>(PRONOUNS_INVALID_DETAIL);
    }
    return new ValidationOutcome.Valid<>(new OptionalTextChange.Set(trimmed));
  }

  private static ValidationOutcome<OptionalTextChange> validateBackground(
      @Nullable String rawBackground, boolean clearWhenBlank) {
    if (rawBackground == null) {
      return new ValidationOutcome.Valid<>(
          clearWhenBlank ? new OptionalTextChange.Clear() : new OptionalTextChange.Unchanged());
    }
    final Optional<String> normalized;
    try {
      normalized =
          MultilineText.normalizeOptional(
              rawBackground, ProfileValidationSupport.MAX_BACKGROUND_LENGTH);
    } catch (IllegalArgumentException ex) {
      return new ValidationOutcome.Invalid<>(BACKGROUND_INVALID_DETAIL);
    }
    if (normalized.isEmpty()) {
      return new ValidationOutcome.Valid<>(
          clearWhenBlank ? new OptionalTextChange.Clear() : new OptionalTextChange.Unchanged());
    }
    return new ValidationOutcome.Valid<>(new OptionalTextChange.Set(normalized.orElseThrow()));
  }

  private enum ProfileField {
    DISPLAY_NAME,
    PRONOUNS,
    BACKGROUND
  }

  private sealed interface ValidationOutcome<V>
      permits ValidationOutcome.Valid, ValidationOutcome.Invalid {
    record Valid<V>(V value) implements ValidationOutcome<V> {}

    record Invalid<V>(String detail) implements ValidationOutcome<V> {}
  }
}
