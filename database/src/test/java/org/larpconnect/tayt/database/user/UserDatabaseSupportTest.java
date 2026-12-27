package org.larpconnect.tayt.database.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.id.EntityId;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.UserId;

final class UserDatabaseSupportTest {
  private static final UserId USER_ID = UserId.parse("01960b6a-7e20-7c10-8000-000000000020");
  private static final PublicUserId PUBLIC_USER_ID =
      PublicUserId.parse("550e8400-e29b-41d4-a716-446655440001");
  private static final EntityId PRESET_ID = EntityId.parse("01a2afa5-ac00-7000-8000-000000000001");
  private static final Instant UPDATE_TIME = Instant.parse("2026-12-26T12:00:00Z");

  @Test
  void optionalTextMutation_setRejectsBlankAndAcceptsContent() {
    assertThat(new OptionalTextMutation.Set("she/they").value()).isEqualTo("she/they");
    assertThatThrownBy(() -> new OptionalTextMutation.Set("   \n\t "))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("blank");
  }

  @Test
  void profileUpdateCommand_validInputs_normalizesAndDetectsNoOp() {
    var noOp =
        new ProfileUpdateCommand(
            Optional.empty(),
            new OptionalTextMutation.Unchanged(),
            new OptionalTextMutation.Unchanged());
    assertThat(noOp.isNoOp()).isTrue();

    var onlyDisplayName =
        new ProfileUpdateCommand(
            Optional.of("  Alice Vane  "),
            new OptionalTextMutation.Unchanged(),
            new OptionalTextMutation.Unchanged());
    assertThat(onlyDisplayName.isNoOp()).isFalse();
    assertThat(onlyDisplayName.displayName()).contains("Alice Vane");

    var onlyPronouns =
        new ProfileUpdateCommand(
            Optional.empty(),
            new OptionalTextMutation.Set("  she/they  "),
            new OptionalTextMutation.Unchanged());
    assertThat(onlyPronouns.isNoOp()).isFalse();
    assertThat(onlyPronouns.pronouns()).isEqualTo(new OptionalTextMutation.Set("she/they"));

    var onlyBackground =
        new ProfileUpdateCommand(
            Optional.empty(),
            new OptionalTextMutation.Unchanged(),
            new OptionalTextMutation.Set("  Parlor larp.\r\nHappy to NPC.\r\n  "));
    assertThat(onlyBackground.isNoOp()).isFalse();
    assertThat(onlyBackground.background())
        .isEqualTo(new OptionalTextMutation.Set("Parlor larp.\nHappy to NPC."));

    var cleared =
        new ProfileUpdateCommand(
            Optional.empty(), new OptionalTextMutation.Clear(), new OptionalTextMutation.Clear());
    assertThat(cleared.isNoOp()).isFalse();
    assertThat(cleared.pronouns()).isEqualTo(new OptionalTextMutation.Clear());
    assertThat(cleared.background()).isEqualTo(new OptionalTextMutation.Clear());
  }

  @Test
  void profileUpdateCommand_invalidInputs_rejectsBlankControlCharsAndExcessLength() {
    var unchanged = new OptionalTextMutation.Unchanged();
    assertThatThrownBy(() -> new ProfileUpdateCommand(Optional.of("   "), unchanged, unchanged))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("displayName");
    assertThatThrownBy(
            () -> new ProfileUpdateCommand(Optional.of("Alice\nVane"), unchanged, unchanged))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("control characters");
    assertThatThrownBy(
            () -> new ProfileUpdateCommand(Optional.of("a".repeat(201)), unchanged, unchanged))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("200");

    assertThatThrownBy(() ->
            new ProfileUpdateCommand(
                Optional.empty(), new OptionalTextMutation.Set("she\nthey"), unchanged))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("pronouns");
    assertThatThrownBy(() ->
            new ProfileUpdateCommand(
                Optional.empty(), new OptionalTextMutation.Set("p".repeat(101)), unchanged))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("100");

    assertThatThrownBy(() ->
            new ProfileUpdateCommand(
                Optional.empty(), unchanged, new OptionalTextMutation.Set("bio\u0000text")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new ProfileUpdateCommand(
                Optional.empty(), unchanged, new OptionalTextMutation.Set("b".repeat(2001))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("2000");

    var maxBounds =
        new ProfileUpdateCommand(
            Optional.of("a".repeat(200)),
            new OptionalTextMutation.Set("p".repeat(100)),
            new OptionalTextMutation.Set("b".repeat(2000)));
    assertThat(maxBounds.displayName()).contains("a".repeat(200));
    assertThat(maxBounds.pronouns()).isEqualTo(new OptionalTextMutation.Set("p".repeat(100)));
    assertThat(maxBounds.background()).isEqualTo(new OptionalTextMutation.Set("b".repeat(2000)));
  }

  @Test
  void userProfileRecord_validAndBlankInputs_normalizesOrThrows() {
    var record =
        new UserProfileRecord(
            USER_ID,
            PUBLIC_USER_ID,
            "  Rowan Vale  ",
            Optional.of("  xe/xem/xyr  "),
            Optional.of("  Line 1\nLine 2  "),
            UPDATE_TIME);
    assertThat(record.displayName()).isEqualTo("Rowan Vale");
    assertThat(record.pronouns()).contains("xe/xem/xyr");
    assertThat(record.background()).contains("Line 1\nLine 2");

    var minimal =
        new UserProfileRecord(
            USER_ID, PUBLIC_USER_ID, "Rowan Vale", Optional.empty(), Optional.empty(), UPDATE_TIME);
    assertThat(minimal.pronouns()).isEmpty();
    assertThat(minimal.background()).isEmpty();

    assertThatThrownBy(() ->
            new UserProfileRecord(
                USER_ID, PUBLIC_USER_ID, "   ", Optional.empty(), Optional.empty(), UPDATE_TIME))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("displayName");
    assertThatThrownBy(() ->
            new UserProfileRecord(
                USER_ID,
                PUBLIC_USER_ID,
                "Rowan Vale",
                Optional.of("   "),
                Optional.empty(),
                UPDATE_TIME))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("pronouns");
    assertThatThrownBy(() ->
            new UserProfileRecord(
                USER_ID,
                PUBLIC_USER_ID,
                "Rowan Vale",
                Optional.empty(),
                Optional.of("  \n  "),
                UPDATE_TIME))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("background");
  }

  @Test
  void pronounPresetRecord_validAndInvalidInputs_normalizesOrThrows() {
    var preset = new PronounPresetRecord(PRESET_ID, "  they/them  ", 3);
    assertThat(preset.label()).isEqualTo("they/them");
    assertThat(preset.sortOrder()).isEqualTo(3);

    assertThatThrownBy(() -> new PronounPresetRecord(PRESET_ID, "   ", 1))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("label");
    assertThatThrownBy(() -> new PronounPresetRecord(PRESET_ID, "he\nhim", 1))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("control characters");
    assertThatThrownBy(() -> new PronounPresetRecord(PRESET_ID, "x".repeat(101), 1))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("100");
    assertThatThrownBy(() -> new PronounPresetRecord(PRESET_ID, "he/him", 0))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("sortOrder");
    assertThatThrownBy(() -> new PronounPresetRecord(PRESET_ID, "he/him", -2))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("sortOrder");
  }

  @Test
  void routeProfileUpdate_allBranches_dispatchesExpectedContinuation() {
    var noOp =
        new ProfileUpdateCommand(
            Optional.empty(),
            new OptionalTextMutation.Unchanged(),
            new OptionalTextMutation.Unchanged());
    var withDisplayName =
        new ProfileUpdateCommand(
            Optional.of("Alice"),
            new OptionalTextMutation.Unchanged(),
            new OptionalTextMutation.Unchanged());
    var touchOnly =
        new ProfileUpdateCommand(
            Optional.empty(),
            new OptionalTextMutation.Clear(),
            new OptionalTextMutation.Unchanged());

    assertThat(
            UserDatabaseSupport.routeProfileUpdate(
                noOp,
                () -> Optional.of("noop"),
                name -> Optional.of("name:" + name),
                () -> Optional.of("touch")))
        .contains("noop");
    assertThat(
            UserDatabaseSupport.routeProfileUpdate(
                withDisplayName,
                () -> Optional.of("noop"),
                name -> Optional.of("name:" + name),
                () -> Optional.of("touch")))
        .contains("name:Alice");
    assertThat(
            UserDatabaseSupport.routeProfileUpdate(
                touchOnly,
                () -> Optional.of("noop"),
                name -> Optional.of("name:" + name),
                () -> Optional.of("touch")))
        .contains("touch");
    assertThat(UserDatabaseSupport.routeProfileRowUpdated(1, () -> Optional.of("ok")))
        .contains("ok");
    assertThat(UserDatabaseSupport.routeProfileRowUpdated(0, () -> Optional.of("ok"))).isEmpty();
  }

  @Test
  void dispatchAndNormalizationHelpers_allBranches_behaveAsSpecified() {
    assertThat(UserDatabaseSupport.toUtcOffsetDateTime(UPDATE_TIME))
        .isEqualTo(OffsetDateTime.ofInstant(UPDATE_TIME, ZoneOffset.UTC));
    assertThatThrownBy(() -> UserDatabaseSupport.normalizeMultiline("background", "  \n  ", 2000))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("background");

    var setValue = new AtomicReference<String>();
    var clearCount = new AtomicInteger();
    UserDatabaseSupport.dispatchOptionalTextMutation(
        new OptionalTextMutation.Unchanged(), setValue::set, clearCount::incrementAndGet);
    assertThat(setValue.get()).isNull();
    assertThat(clearCount.get()).isZero();

    UserDatabaseSupport.dispatchOptionalTextMutation(
        new OptionalTextMutation.Set("she/her"), setValue::set, clearCount::incrementAndGet);
    assertThat(setValue.get()).isEqualTo("she/her");
    assertThat(clearCount.get()).isZero();

    UserDatabaseSupport.dispatchOptionalTextMutation(
        new OptionalTextMutation.Clear(), setValue::set, clearCount::incrementAndGet);
    assertThat(clearCount.get()).isEqualTo(1);
  }

  @Test
  void stripNormalization_unicodeWhitespace_stripsLeadingAndTrailingWhitespace() {
    var record =
        new UserProfileRecord(
            USER_ID,
            PUBLIC_USER_ID,
            "\u2003Rowan Vale\u3000", // EM SPACE and IDEOGRAPHIC SPACE
            Optional.of("\u2003xe/xem/xyr\u3000"), // EM SPACE and IDEOGRAPHIC SPACE
            Optional.of("\u2003Line 1\nLine 2\u3000"), // EM SPACE and IDEOGRAPHIC SPACE
            UPDATE_TIME);
    var command =
        new ProfileUpdateCommand(
            Optional.of("\u3000Alice Vane\u2003"), // IDEOGRAPHIC SPACE and EM SPACE
            new OptionalTextMutation.Set("\u2003she/they\u3000"), // EM SPACE and IDEOGRAPHIC SPACE
            new OptionalTextMutation.Set("\u3000Bio\u2003")); // IDEOGRAPHIC SPACE and EM SPACE
    var preset =
        new PronounPresetRecord(
            PRESET_ID, "\u2003they/them\u3000", 1); // EM SPACE and IDEOGRAPHIC SPACE

    assertThat(record.displayName()).isEqualTo("Rowan Vale");
    assertThat(record.pronouns()).contains("xe/xem/xyr");
    assertThat(record.background()).contains("Line 1\nLine 2");
    assertThat(command.displayName()).contains("Alice Vane");
    assertThat(command.pronouns()).isEqualTo(new OptionalTextMutation.Set("she/they"));
    assertThat(command.background()).isEqualTo(new OptionalTextMutation.Set("Bio"));
    assertThat(preset.label()).isEqualTo("they/them");
  }

  @Test
  void stripNormalization_unicodeWhitespaceOnly_rejectsBlankInputs() {
    var unicodeBlank = "\u2003\u3000"; // EM SPACE and IDEOGRAPHIC SPACE
    var unchanged = new OptionalTextMutation.Unchanged();

    assertThatThrownBy(
            () -> new ProfileUpdateCommand(Optional.of(unicodeBlank), unchanged, unchanged))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("displayName");
    assertThatThrownBy(() -> new OptionalTextMutation.Set(unicodeBlank))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("blank");
    assertThatThrownBy(() ->
            new UserProfileRecord(
                USER_ID,
                PUBLIC_USER_ID,
                unicodeBlank,
                Optional.empty(),
                Optional.empty(),
                UPDATE_TIME))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("displayName");
    assertThatThrownBy(() ->
            new UserProfileRecord(
                USER_ID,
                PUBLIC_USER_ID,
                "Rowan Vale",
                Optional.of(unicodeBlank),
                Optional.empty(),
                UPDATE_TIME))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("pronouns");
  }

  @Test
  void completedOnboardingHelpers_presentAndEmpty_routeAndCombineWithoutIo() {
    var profile =
        new UserProfileRecord(
            USER_ID, PUBLIC_USER_ID, "Rowan Vale", Optional.empty(), Optional.empty(), UPDATE_TIME);
    var completedAt = UPDATE_TIME.minusSeconds(300);

    assertThat(
            UserDatabaseSupport.routeCompletedOnboarding(
                Optional.empty(), ts -> Optional.of(new OnboardingCompletionRecord(profile, ts))))
        .isEmpty();
    assertThat(
            UserDatabaseSupport.routeCompletedOnboarding(
                Optional.of(completedAt),
                ts -> Optional.of(new OnboardingCompletionRecord(profile, ts))))
        .contains(new OnboardingCompletionRecord(profile, completedAt));
    assertThat(UserDatabaseSupport.combineOnboardingCompletion(Optional.of(profile), completedAt))
        .contains(new OnboardingCompletionRecord(profile, completedAt));
    assertThat(UserDatabaseSupport.combineOnboardingCompletion(Optional.empty(), completedAt))
        .isEmpty();
  }
}
