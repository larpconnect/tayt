package org.larpconnect.tayt.api.profile;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Locale;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.id.PublicUserId;

final class ProfileInputValidatorTest {
  private static final String VALID_UUID_V4 = "f47ac10b-58cc-4372-a567-0e02b2c3d479";
  private static final String VALID_UUID_V7 = "01a2afa5-ac00-7000-8000-000000000001";

  private final ProfileInputValidator validator = ProfileInputValidator.create();

  @Test
  void routeTarget_meUuidV4AndInvalidTargets_dispatchesCorrectly() {
    var meTarget =
        validator.routeTarget("me", Optional::of, err -> Optional.<UserResourceTarget>empty());
    var uuidTarget =
        validator.routeTarget(
            VALID_UUID_V4, Optional::of, err -> Optional.<UserResourceTarget>empty());

    assertThat(meTarget).contains(new UserResourceTarget.Me());
    assertThat(uuidTarget)
        .contains(new UserResourceTarget.ByPublicId(PublicUserId.parse(VALID_UUID_V4)));
    assertThat(
            validator.routeTarget(
                VALID_UUID_V4.toUpperCase(Locale.ROOT), Object::toString, err -> "err:" + err))
        .startsWith("err:");
    assertThat(validator.routeTarget(VALID_UUID_V7, Object::toString, err -> "err:" + err))
        .startsWith("err:");
    assertThat(validator.routeTarget("not-a-user", Object::toString, err -> "err:" + err))
        .startsWith("err:");
  }

  @Test
  void routePatch_unmaskedRequests_updatesPopulatedFieldsAndRejectsInvalidValues() {
    var noOp = parsePatch("me", null, new ProfileUpdateRequest(null, "   ", "  \n "));
    assertThat(noOp).isPresent();
    assertThat(noOp.orElseThrow().isNoOp()).isTrue();

    var populated =
        parsePatch(
            VALID_UUID_V4,
            null,
            new ProfileUpdateRequest("  Alice Vane  ", " she/they ", " Line 1\r\nLine 2\rLine 3 "));
    assertThat(populated)
        .contains(
            new ProfileMutation(
                Optional.of("Alice Vane"),
                new OptionalTextChange.Set("she/they"),
                new OptionalTextChange.Set("Line 1\nLine 2\nLine 3")));

    assertThat(patchError("me", null, new ProfileUpdateRequest("  ", null, null)))
        .startsWith("400:");
    assertThat(patchError("me", null, new ProfileUpdateRequest("Bad\nName", null, null)))
        .startsWith("400:");
    assertThat(patchError("me", null, new ProfileUpdateRequest("Bad\u202EName", null, null)))
        .startsWith("400:");
    assertThat(patchError("me", null, new ProfileUpdateRequest("a".repeat(201), null, null)))
        .startsWith("400:");
    assertThat(patchError("me", null, new ProfileUpdateRequest(null, "bad\tpronoun", null)))
        .startsWith("400:");
    assertThat(patchError("me", null, new ProfileUpdateRequest(null, "bad\u202Epronoun", null)))
        .startsWith("400:");
    assertThat(patchError("me", null, new ProfileUpdateRequest(null, "p".repeat(101), null)))
        .startsWith("400:");
    assertThat(patchError("me", null, new ProfileUpdateRequest(null, null, "bad\u0000bio")))
        .startsWith("400:");
    assertThat(patchError("me", null, new ProfileUpdateRequest(null, null, "bad\u202Ebio")))
        .startsWith("400:");
    assertThat(patchError("me", null, new ProfileUpdateRequest(null, null, "b".repeat(2001))))
        .startsWith("400:");
  }

  @Test
  void routePatch_explicitUpdateMask_supportsNoOpPartialClearAndWildcard() {
    var emptyMask = parsePatch("me", "", new ProfileUpdateRequest("Ignored", "Ignored", "Ignored"));
    assertThat(emptyMask).isPresent();
    assertThat(emptyMask.orElseThrow().isNoOp()).isTrue();

    var partialMask =
        parsePatch("me", "pronouns", new ProfileUpdateRequest("", " they/them ", "ignored"));
    assertThat(partialMask)
        .contains(
            new ProfileMutation(
                Optional.empty(),
                new OptionalTextChange.Set("they/them"),
                new OptionalTextChange.Unchanged()));

    var clearNulls =
        parsePatch("me", "pronouns,background", new ProfileUpdateRequest(null, null, null));
    assertThat(clearNulls)
        .contains(
            new ProfileMutation(
                Optional.empty(), new OptionalTextChange.Clear(), new OptionalTextChange.Clear()));

    var clearBlanks =
        parsePatch("me", "pronouns, background", new ProfileUpdateRequest(null, "  ", " \n "));
    assertThat(clearBlanks)
        .contains(
            new ProfileMutation(
                Optional.empty(), new OptionalTextChange.Clear(), new OptionalTextChange.Clear()));

    var wildcard = parsePatch("me", "*", new ProfileUpdateRequest("Rowan", null, "Bio"));
    assertThat(wildcard)
        .contains(
            new ProfileMutation(
                Optional.of("Rowan"),
                new OptionalTextChange.Clear(),
                new OptionalTextChange.Set("Bio")));
  }

  @Test
  void routePatch_invalidTargetOrMask_returnsBadRequestWithSafeInstance() {
    assertThat(patchError("bad-user", null, new ProfileUpdateRequest("Alice", null, null)))
        .contains("/api/v1/users/profile");
    assertThat(patchError("me", "displayName", new ProfileUpdateRequest(null, null, null)))
        .startsWith("400:");
    assertThat(patchError("me", "unknown", new ProfileUpdateRequest("Alice", null, null)))
        .startsWith("400:");
    assertThat(patchError("me", "   ", new ProfileUpdateRequest("Alice", null, null)))
        .startsWith("400:");
    assertThat(patchError("me", "pronouns,", new ProfileUpdateRequest("Alice", null, null)))
        .startsWith("400:");
    assertThat(patchError("me", "*,pronouns", new ProfileUpdateRequest("Alice", null, null)))
        .startsWith("400:");
    assertThat(patchError("me", "a".repeat(257), new ProfileUpdateRequest("Alice", null, null)))
        .startsWith("400:");
    assertThat(patchError("me", "pronouns\n", new ProfileUpdateRequest("Alice", null, null)))
        .startsWith("400:");
  }

  @Test
  void routeOnboarding_unmaskedAndMaskedRequests_requiresDisplayNameWhenUnmasked() {
    var validMinimal =
        validator.routeOnboarding(
            "me",
            new CompleteOnboardingRequest(new ProfileUpdateRequest("Alice Vane", null, null), null),
            (target, mutation) -> Optional.of(mutation),
            (err, uri) -> Optional.<ProfileMutation>empty());
    assertThat(validMinimal)
        .contains(
            new ProfileMutation(
                Optional.of("Alice Vane"),
                new OptionalTextChange.Unchanged(),
                new OptionalTextChange.Unchanged()));

    var maskedClear =
        validator.routeOnboarding(
            VALID_UUID_V4,
            new CompleteOnboardingRequest(
                new ProfileUpdateRequest("Rowan", "", ""), "displayName,pronouns,background"),
            (target, mutation) -> Optional.of(mutation),
            (err, uri) -> Optional.<ProfileMutation>empty());
    assertThat(maskedClear)
        .contains(
            new ProfileMutation(
                Optional.of("Rowan"),
                new OptionalTextChange.Clear(),
                new OptionalTextChange.Clear()));

    assertThat(
            onboardingError(
                "me",
                new CompleteOnboardingRequest(new ProfileUpdateRequest(null, null, null), null)))
        .contains("/api/v1/users/me:completeOnboarding");
    assertThat(
            onboardingError(
                "bad-user",
                new CompleteOnboardingRequest(new ProfileUpdateRequest("Alice", null, null), null)))
        .contains("/api/v1/users:completeOnboarding");
    assertThat(
            onboardingError(
                "me",
                new CompleteOnboardingRequest(
                    new ProfileUpdateRequest("Alice", null, null), "badMask")))
        .startsWith("400:");
  }

  private Optional<ProfileMutation> parsePatch(
      String rawUser, @Nullable String mask, ProfileUpdateRequest body) {
    return validator.routePatch(
        rawUser,
        mask,
        body,
        (target, mutation) -> Optional.of(mutation),
        (err, uri) -> Optional.<ProfileMutation>empty());
  }

  private String patchError(String rawUser, @Nullable String mask, ProfileUpdateRequest body) {
    return validator.routePatch(
        rawUser,
        mask,
        body,
        (target, mutation) -> "ok",
        (detail, uri) -> "400:" + uri + ":" + detail);
  }

  private String onboardingError(String rawUser, CompleteOnboardingRequest body) {
    return validator.routeOnboarding(
        rawUser, body, (target, mutation) -> "ok", (detail, uri) -> "400:" + uri + ":" + detail);
  }
}
