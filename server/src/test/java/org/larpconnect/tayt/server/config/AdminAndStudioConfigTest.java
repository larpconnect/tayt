package org.larpconnect.tayt.server.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.larpconnect.tayt.api.auth.StudioRegistrationMode;

final class AdminAndStudioConfigTest {
  @Test
  void adminBootstrapSettings_emptyAndNormalizedEmails_deduplicateAndMatchCaseInsensitively() {
    var empty = AdminBootstrapSettings.empty();
    assertThat(empty.isEmpty()).isTrue();
    assertThat(empty.matchesEmail("ops@example.org")).isFalse();

    var settings =
        AdminBootstrapSettings.fromRawEmails(
            ImmutableList.of("  OPS@Example.ORG ", "ops@example.org", "founder@tayt.dev"));
    assertThat(settings.isEmpty()).isFalse();
    assertThat(settings.bootstrapEmails())
        .containsExactlyInAnyOrder("ops@example.org", "founder@tayt.dev");
    assertThat(settings.matchesEmail("OPS@example.org")).isTrue();
    assertThat(settings.matchesEmail(" founder@tayt.dev ")).isTrue();
    assertThat(settings.matchesEmail("other@example.org")).isFalse();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "   ",
        "no-at-sign.org",
        "@example.org",
        "a@@example.org",
        "a@b@example.org",
        "a@localhost",
        "a@.example.org",
        "a@example.org.",
        "a@bad..example.org",
        "a b@example.org",
        "a\u00A0b@example.org",
        "ops\u00A0@example.org",
        "ops\n@example.org",
        "ops\u0000@example.org",
        "ops\u202E@example.org"
      })
  void adminBootstrapSettings_invalidRawEmails_throwIllegalArgumentException(String invalidEmail) {
    assertThatThrownBy(() -> AdminBootstrapSettings.fromRawEmails(ImmutableList.of(invalidEmail)))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void adminBootstrapSettings_unicodeWhitespaceAroundValidEmail_stripsAndMatchesNormalizedEmail() {
    var settings =
        AdminBootstrapSettings.fromRawEmails(ImmutableList.of("\u2003OPS@Example.ORG\u3000"));
    assertThat(settings.bootstrapEmails()).containsExactly("ops@example.org");
    assertThat(settings.matchesEmail("\u2003ops@example.org\u2003")).isTrue();
  }

  @Test
  void adminBootstrapSettings_overlongAndNonNormalizedDirectInputs_throwIllegalArgumentException() {
    var overlong = "a".repeat(245) + "@example.org";
    assertThatThrownBy(() -> AdminBootstrapSettings.fromRawEmails(ImmutableList.of(overlong)))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new AdminBootstrapSettings(ImmutableSet.of("UPPER@example.org")))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> new AdminBootstrapSettings(ImmutableSet.of("not-an-email")))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void studioRegistrationSettings_validModesAndDefaults_exposeExpectedPolicyAndFlags() {
    var defaults = StudioRegistrationSettings.defaults();
    assertThat(defaults.mode()).isEqualTo(StudioRegistrationMode.ADMIN_ONLY);
    assertThat(defaults.maxOwnedStudiosPerUser()).isEqualTo(3);
    assertThat(defaults.maxConcurrency()).isEqualTo(3);
    assertThat(defaults.createMaxConcurrency()).isEqualTo(2);
    assertThat(defaults.allowSelfServe()).isFalse();

    var selfServe = new StudioRegistrationSettings(StudioRegistrationMode.SELF_SERVE, 5, 2, 1);
    assertThat(selfServe.allowSelfServe()).isTrue();
    assertThat(selfServe.createMaxConcurrency()).isEqualTo(1);
    assertThat(StudioRegistrationSettings.parseMode("\u2003ADMIN_ONLY\u2003"))
        .isEqualTo(StudioRegistrationMode.ADMIN_ONLY);
    assertThat(StudioRegistrationSettings.parseMode("SELF_SERVE"))
        .isEqualTo(StudioRegistrationMode.SELF_SERVE);
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "  ", "INVITE_ONLY", "ADMIN_APPROVAL", "self_serve", "ADMIN\nONLY"})
  void studioRegistrationSettings_invalidOrUnimplementedModes_failClosed(String invalidMode) {
    assertThatThrownBy(() -> StudioRegistrationSettings.parseMode(invalidMode))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("tayt.studios.registration.mode");
  }

  @Test
  void studioRegistrationSettings_nonPositiveQuotaOrConcurrency_failClosed() {
    assertThatThrownBy(
            () -> new StudioRegistrationSettings(StudioRegistrationMode.ADMIN_ONLY, 0, 3, 2))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("max-owned-studios-per-user");
    assertThatThrownBy(
            () -> new StudioRegistrationSettings(StudioRegistrationMode.SELF_SERVE, -2, 3, 2))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () -> new StudioRegistrationSettings(StudioRegistrationMode.SELF_SERVE, 3, 0, 2))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("tayt.studios.max-concurrency");
    assertThatThrownBy(
            () -> new StudioRegistrationSettings(StudioRegistrationMode.SELF_SERVE, 3, 3, 0))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("tayt.studios.create.max-concurrency");
  }
}
