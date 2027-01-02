package org.larpconnect.tayt.server.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import java.time.Duration;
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
    assertThat(defaults.maxOpenRequestsPerUser()).isEqualTo(1);
    assertThat(defaults.inviteTtl()).isEqualTo(Duration.ofDays(7));
    assertThat(defaults.maxConcurrency()).isEqualTo(3);
    assertThat(defaults.createMaxConcurrency()).isEqualTo(1);
    assertThat(defaults.invitesMaxConcurrency()).isEqualTo(1);
    assertThat(defaults.inviteInspectMaxConcurrency()).isEqualTo(1);
    assertThat(defaults.requestsMaxConcurrency()).isEqualTo(1);

    var selfServe =
        new StudioRegistrationSettings(
            StudioRegistrationMode.SELF_SERVE, 5, 2, Duration.ofMinutes(1), 2, 1, 1, 2, 1);
    assertThat(selfServe.mode()).isEqualTo(StudioRegistrationMode.SELF_SERVE);
    assertThat(selfServe.maxOpenRequestsPerUser()).isEqualTo(2);
    assertThat(selfServe.inviteTtl()).isEqualTo(Duration.ofMinutes(1));
    assertThat(selfServe.createMaxConcurrency()).isEqualTo(1);
    assertThat(selfServe.invitesMaxConcurrency()).isEqualTo(1);
    assertThat(selfServe.inviteInspectMaxConcurrency()).isEqualTo(2);
    assertThat(selfServe.requestsMaxConcurrency()).isEqualTo(1);

    var adminApproval =
        new StudioRegistrationSettings(
            StudioRegistrationMode.ADMIN_APPROVAL, 3, 2, Duration.ofDays(90), 3, 1, 1, 1, 2);
    assertThat(adminApproval.mode()).isEqualTo(StudioRegistrationMode.ADMIN_APPROVAL);
    assertThat(adminApproval.maxOpenRequestsPerUser()).isEqualTo(2);
    assertThat(adminApproval.requestsMaxConcurrency()).isEqualTo(2);

    assertThat(StudioRegistrationSettings.parseMode("\u2003ADMIN_ONLY\u2003"))
        .isEqualTo(StudioRegistrationMode.ADMIN_ONLY);
    assertThat(StudioRegistrationSettings.parseMode("\u2003INVITE_ONLY\u2003"))
        .isEqualTo(StudioRegistrationMode.INVITE_ONLY);
    assertThat(StudioRegistrationSettings.parseMode("\u2003ADMIN_APPROVAL\u2003"))
        .isEqualTo(StudioRegistrationMode.ADMIN_APPROVAL);
    assertThat(StudioRegistrationSettings.parseMode("SELF_SERVE"))
        .isEqualTo(StudioRegistrationMode.SELF_SERVE);
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "",
        "  ",
        "UNKNOWN_MODE",
        "admin_approval",
        "self_serve",
        "invite_only",
        "ADMIN\nONLY"
      })
  void studioRegistrationSettings_invalidModes_failClosed(String invalidMode) {
    assertThatThrownBy(() -> StudioRegistrationSettings.parseMode(invalidMode))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("tayt.studios.registration.mode");
  }

  @Test
  void studioRegistrationSettings_invalidQuotaOrInviteTtl_failClosed() {
    var defaultTtl = StudioRegistrationSettings.DEFAULT_INVITE_TTL;
    assertThatThrownBy(() ->
            new StudioRegistrationSettings(
                StudioRegistrationMode.ADMIN_ONLY, 0, 1, defaultTtl, 3, 1, 1, 1, 1))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("max-owned-studios-per-user");
    assertThatThrownBy(() ->
            new StudioRegistrationSettings(
                StudioRegistrationMode.SELF_SERVE, -2, 1, defaultTtl, 3, 1, 1, 1, 1))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            new StudioRegistrationSettings(
                StudioRegistrationMode.ADMIN_APPROVAL, 3, 0, defaultTtl, 3, 1, 1, 1, 1))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("max-open-requests-per-user");
    assertThatThrownBy(() ->
            new StudioRegistrationSettings(
                StudioRegistrationMode.ADMIN_APPROVAL, 3, -1, defaultTtl, 3, 1, 1, 1, 1))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("max-open-requests-per-user");
    assertThatThrownBy(() ->
            new StudioRegistrationSettings(
                StudioRegistrationMode.INVITE_ONLY, 3, 1, Duration.ofSeconds(59), 3, 1, 1, 1, 1))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("tayt.studios.registration.invite-ttl");
    assertThatThrownBy(() ->
            new StudioRegistrationSettings(
                StudioRegistrationMode.INVITE_ONLY, 3, 1, Duration.ZERO, 3, 1, 1, 1, 1))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("tayt.studios.registration.invite-ttl");
    assertThatThrownBy(() ->
            new StudioRegistrationSettings(
                StudioRegistrationMode.INVITE_ONLY,
                3,
                1,
                Duration.ofDays(90).plusSeconds(1),
                3,
                1,
                1,
                1,
                1))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("tayt.studios.registration.invite-ttl");
  }

  @Test
  void studioRegistrationSettings_invalidConcurrencyBounds_failClosed() {
    var defaultTtl = StudioRegistrationSettings.DEFAULT_INVITE_TTL;
    assertThatThrownBy(() ->
            new StudioRegistrationSettings(
                StudioRegistrationMode.SELF_SERVE, 3, 1, defaultTtl, 0, 1, 1, 1, 1))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("tayt.studios.max-concurrency");
    assertThatThrownBy(() ->
            new StudioRegistrationSettings(
                StudioRegistrationMode.SELF_SERVE, 3, 1, defaultTtl, 3, 0, 1, 1, 1))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("tayt.studios.create.max-concurrency");
    assertThatThrownBy(() ->
            new StudioRegistrationSettings(
                StudioRegistrationMode.INVITE_ONLY, 3, 1, defaultTtl, 3, 1, 0, 1, 1))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("tayt.studios.invites.max-concurrency");
    assertThatThrownBy(() ->
            new StudioRegistrationSettings(
                StudioRegistrationMode.INVITE_ONLY, 3, 1, defaultTtl, 3, 1, 1, 0, 1))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("tayt.studios.invites.inspect.max-concurrency");
    assertThatThrownBy(() ->
            new StudioRegistrationSettings(
                StudioRegistrationMode.ADMIN_APPROVAL, 3, 1, defaultTtl, 3, 1, 1, 1, 0))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("tayt.studios.requests.max-concurrency");
  }
}
