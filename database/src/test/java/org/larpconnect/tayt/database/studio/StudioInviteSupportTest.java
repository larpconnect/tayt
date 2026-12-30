package org.larpconnect.tayt.database.studio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableList;
import java.time.Instant;
import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioInviteId;
import org.larpconnect.tayt.common.id.UserId;

final class StudioInviteSupportTest {
  private static final StudioInviteId INVITE_ID_1 =
      StudioInviteId.parse("01960b6a-7e20-7c10-8000-000000000071");
  private static final StudioInviteId INVITE_ID_2 =
      StudioInviteId.parse("01960b6a-7e20-7c10-8000-000000000072");
  private static final UserId ADMIN_USER_ID = UserId.parse("01960b6a-7e20-7c10-8000-000000000073");
  private static final PublicStudioId STUDIO_PUBLIC_ID =
      PublicStudioId.parse("550e8400-e29b-41d4-a716-446655440071");
  private static final StudioAlias STUDIO_ALIAS = StudioAlias.parse("emerald-troupe");
  private static final Instant CREATED_AT = Instant.parse("2026-12-28T15:30:00.123456Z");
  private static final Instant EXPIRES_AT = Instant.parse("2027-01-04T15:30:00.123456Z");
  private static final String VALID_DIGEST =
      TokenDigests.sha256Base64Url("studio-invite-raw-token-example");

  @Test
  void createStudioInviteCommand_validInputs_normalizesAndRedactsToString() {
    var maxLabel = "a".repeat(StudioInviteDatabaseSupport.MAX_LABEL_LENGTH);
    var withAttributes =
        new CreateStudioInviteCommand(
            INVITE_ID_1,
            VALID_DIGEST,
            ADMIN_USER_ID,
            Optional.of("  Founder@Example.ORG  "),
            Optional.of("  " + maxLabel + "  "),
            CREATED_AT,
            EXPIRES_AT);
    var blankLabel =
        new CreateStudioInviteCommand(
            INVITE_ID_2,
            VALID_DIGEST,
            ADMIN_USER_ID,
            Optional.empty(),
            Optional.of("    "),
            CREATED_AT,
            EXPIRES_AT);

    assertThat(withAttributes.restrictedEmail()).contains("founder@example.org");
    assertThat(withAttributes.label()).contains(maxLabel);
    assertThat(withAttributes.tokenHashBytes())
        .isEqualTo(TokenDigests.decodeBase64Url(VALID_DIGEST));
    assertThat(withAttributes.toString())
        .contains("tokenHashBase64Url=[REDACTED]")
        .contains("restrictedEmail=Optional[[REDACTED]]")
        .contains("label=Optional[[REDACTED]]")
        .doesNotContain(VALID_DIGEST)
        .doesNotContain("founder@example.org")
        .doesNotContain(maxLabel);
    assertThat(blankLabel.restrictedEmail()).isEmpty();
    assertThat(blankLabel.label()).isEmpty();
    assertThat(blankLabel.toString())
        .contains("tokenHashBase64Url=[REDACTED]")
        .contains("restrictedEmail=Optional.empty")
        .contains("label=Optional.empty")
        .doesNotContain(VALID_DIGEST);
  }

  @Test
  void studioInviteRecord_toString_redactsEmailAndLabelPii() {
    var recordWithPii =
        new StudioInviteRecord(
            INVITE_ID_1,
            StudioInviteState.ACTIVE,
            CREATED_AT,
            EXPIRES_AT,
            Optional.of("Director@Example.ORG"),
            Optional.of("Confidential Spring Cohort"),
            Optional.empty(),
            Optional.empty(),
            Optional.empty(),
            Optional.empty());
    var recordWithoutPii = activeRecord(INVITE_ID_2, CREATED_AT);

    assertThat(recordWithPii.toString())
        .contains("restrictedEmail=Optional[[REDACTED]]")
        .contains("label=Optional[[REDACTED]]")
        .doesNotContain("director@example.org")
        .doesNotContain("Confidential Spring Cohort");
    assertThat(recordWithoutPii.toString())
        .contains("restrictedEmail=Optional.empty")
        .contains("label=Optional.empty");
  }

  @Test
  void createStudioInviteCommand_invalidDigestEmailLabelOrTimestamps_throws() {
    assertInvalidDigests();
    assertWhitespacePaddedDigestsRejected();
    assertInvalidEmailsAndLabels();
    assertThatThrownBy(
            () -> createCommand(VALID_DIGEST, Optional.empty(), Optional.empty(), CREATED_AT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("expireTime");
    assertThatThrownBy(() ->
            createCommand(
                VALID_DIGEST, Optional.empty(), Optional.empty(), CREATED_AT.minusSeconds(1)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("expireTime");
  }

  private static void assertWhitespacePaddedDigestsRejected() {
    var padded =
        ImmutableList.of(
            " " + VALID_DIGEST,
            VALID_DIGEST + " ",
            "  " + VALID_DIGEST + "  ",
            "\u2003" + VALID_DIGEST,
            VALID_DIGEST + "\u3000");
    for (var digest : padded) {
      assertThatThrownBy(
              () -> createCommand(digest, Optional.empty(), Optional.empty(), EXPIRES_AT))
          .isInstanceOf(IllegalArgumentException.class);
    }
  }

  private static void assertInvalidDigests() {
    assertThatThrownBy(() -> createCommand("   ", Optional.empty(), Optional.empty(), EXPIRES_AT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("blank");
    assertThatThrownBy(() ->
            createCommand(
                TokenDigests.encodeBase64Url(new byte[16]),
                Optional.empty(),
                Optional.empty(),
                EXPIRES_AT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("32 bytes");
    assertThatThrownBy(() ->
            createCommand(
                TokenDigests.encodeBase64Url(new byte[31]),
                Optional.empty(),
                Optional.empty(),
                EXPIRES_AT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("32 bytes");
    assertThatThrownBy(() ->
            createCommand(
                TokenDigests.encodeBase64Url(new byte[33]),
                Optional.empty(),
                Optional.empty(),
                EXPIRES_AT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("32 bytes");
    assertThatThrownBy(
            () -> createCommand(VALID_DIGEST + "=", Optional.empty(), Optional.empty(), EXPIRES_AT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("canonical");
    assertThatThrownBy(
            () -> createCommand("not!valid!base64", Optional.empty(), Optional.empty(), EXPIRES_AT))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            createCommand(VALID_DIGEST + "\n", Optional.empty(), Optional.empty(), EXPIRES_AT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("control characters");
  }

  private static void assertInvalidEmailsAndLabels() {
    assertThatThrownBy(
            () -> createCommand(VALID_DIGEST, Optional.of("  "), Optional.empty(), EXPIRES_AT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("restrictedEmail");
    assertThatThrownBy(() ->
            createCommand(VALID_DIGEST, Optional.of("no-at-symbol"), Optional.empty(), EXPIRES_AT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("restrictedEmail");
    assertThatThrownBy(() ->
            createCommand(VALID_DIGEST, Optional.of("@example.org"), Optional.empty(), EXPIRES_AT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("restrictedEmail");
    assertThatThrownBy(() ->
            createCommand(
                VALID_DIGEST,
                Optional.of("a@example.org\u00A0"), // NBSP
                Optional.empty(),
                EXPIRES_AT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("restrictedEmail");
    assertThatThrownBy(() ->
            createCommand(
                VALID_DIGEST,
                Optional.of("a@example.org\u202E"), // RLO
                Optional.empty(),
                EXPIRES_AT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("control characters");
    assertThatThrownBy(() ->
            createCommand(
                VALID_DIGEST,
                Optional.empty(),
                Optional.of("a".repeat(StudioInviteDatabaseSupport.MAX_LABEL_LENGTH + 1)),
                EXPIRES_AT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("255");
    assertThatThrownBy(() ->
            createCommand(VALID_DIGEST, Optional.empty(), Optional.of("Line1\nLine2"), EXPIRES_AT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("control characters");
    assertThatThrownBy(() ->
            createCommand(
                VALID_DIGEST,
                Optional.empty(),
                Optional.of("Bidi\u202Elabel"), // RLO
                EXPIRES_AT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("control characters");
  }

  @Test
  void statePrecedenceRecordLifecycleAndStructuralZeroLeakage_enforceAllInvariants() {
    assertThat(StudioInviteDatabaseSupport.computeState(true, true, CREATED_AT, EXPIRES_AT))
        .isEqualTo(StudioInviteState.REDEEMED);
    assertThat(StudioInviteDatabaseSupport.computeState(false, true, CREATED_AT, EXPIRES_AT))
        .isEqualTo(StudioInviteState.REVOKED);
    assertThat(StudioInviteDatabaseSupport.computeState(false, false, EXPIRES_AT, EXPIRES_AT))
        .isEqualTo(StudioInviteState.EXPIRED);
    assertThat(
            StudioInviteDatabaseSupport.computeState(
                false, false, EXPIRES_AT, EXPIRES_AT.plusNanos(1)))
        .isEqualTo(StudioInviteState.EXPIRED);
    assertThat(
            StudioInviteDatabaseSupport.computeState(
                false, false, EXPIRES_AT, EXPIRES_AT.minusNanos(1)))
        .isEqualTo(StudioInviteState.ACTIVE);

    assertInvalidLifecycleCombinations();
    assertZeroLeakageStructures();
  }

  private static void assertInvalidLifecycleCombinations() {
    var ts = CREATED_AT.plusSeconds(60);
    assertInvalidRedeemedLifecycle(ts);
    assertInvalidRevokedAndOpenLifecycle(ts);
    assertThatThrownBy(() -> new StudioInvitePageResult.Page(ImmutableList.of(), Optional.of("  ")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("nextPageToken");
    assertThatThrownBy(
            () -> StudioInviteDatabaseSupport.requireRevokedInvite(INVITE_ID_1, Optional.empty()))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining(INVITE_ID_1.toString());
  }

  private static void assertInvalidRedeemedLifecycle(Instant ts) {
    assertThatThrownBy(() ->
            recordWith(
                StudioInviteState.REDEEMED,
                Optional.empty(),
                Optional.empty(),
                Optional.of(STUDIO_PUBLIC_ID),
                Optional.of(STUDIO_ALIAS)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("redeemTime");
    assertThatThrownBy(() ->
            recordWith(
                StudioInviteState.REDEEMED,
                Optional.of(ts),
                Optional.empty(),
                Optional.empty(),
                Optional.of(STUDIO_ALIAS)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("redeemedStudioPublicId");
    assertThatThrownBy(() ->
            recordWith(
                StudioInviteState.REDEEMED,
                Optional.of(ts),
                Optional.empty(),
                Optional.of(STUDIO_PUBLIC_ID),
                Optional.empty()))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("redeemedStudioAlias");
    assertThatThrownBy(() ->
            recordWith(
                StudioInviteState.REDEEMED,
                Optional.of(ts),
                Optional.of(ts),
                Optional.of(STUDIO_PUBLIC_ID),
                Optional.of(STUDIO_ALIAS)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("revokeTime");
  }

  private static void assertInvalidRevokedAndOpenLifecycle(Instant ts) {
    assertThatThrownBy(() ->
            recordWith(
                StudioInviteState.REVOKED,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty()))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("revokeTime");
    assertThatThrownBy(() ->
            recordWith(
                StudioInviteState.REVOKED,
                Optional.of(ts),
                Optional.of(ts),
                Optional.empty(),
                Optional.empty()))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("redeemTime");
    assertThatThrownBy(() ->
            recordWith(
                StudioInviteState.ACTIVE,
                Optional.empty(),
                Optional.of(ts),
                Optional.empty(),
                Optional.empty()))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("revokeTime");
    assertThatThrownBy(() ->
            recordWith(
                StudioInviteState.EXPIRED,
                Optional.of(ts),
                Optional.empty(),
                Optional.empty(),
                Optional.empty()))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("redeemTime");
    assertTimestampOrderingParity();
  }

  private static void assertTimestampOrderingParity() {
    var beforeCreate = CREATED_AT.minusSeconds(1);
    assertThatThrownBy(() ->
            recordWith(
                StudioInviteState.REDEEMED,
                Optional.of(beforeCreate),
                Optional.empty(),
                Optional.of(STUDIO_PUBLIC_ID),
                Optional.of(STUDIO_ALIAS)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("redeemTime");
    assertThatThrownBy(() ->
            recordWith(
                StudioInviteState.REVOKED,
                Optional.empty(),
                Optional.of(beforeCreate),
                Optional.empty(),
                Optional.empty()))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("revokeTime");

    var clamped = StudioInviteDatabaseSupport.clampNotBefore(CREATED_AT, beforeCreate);
    assertThat(clamped).isEqualTo(CREATED_AT);
    assertThat(StudioInviteDatabaseSupport.clampNotBefore(CREATED_AT, CREATED_AT.plusSeconds(5)))
        .isEqualTo(CREATED_AT.plusSeconds(5));
    var redeemed =
        recordWith(
            StudioInviteState.REDEEMED,
            Optional.of(clamped),
            Optional.empty(),
            Optional.of(STUDIO_PUBLIC_ID),
            Optional.of(STUDIO_ALIAS));
    var revoked =
        recordWith(
            StudioInviteState.REVOKED,
            Optional.empty(),
            Optional.of(clamped),
            Optional.empty(),
            Optional.empty());
    assertThat(redeemed.redeemTime()).contains(CREATED_AT);
    assertThat(revoked.revokeTime()).contains(CREATED_AT);
  }

  private static StudioInviteRecord recordWith(
      StudioInviteState state,
      Optional<Instant> redeemTime,
      Optional<Instant> revokeTime,
      Optional<PublicStudioId> studioPublicId,
      Optional<StudioAlias> studioAlias) {
    return new StudioInviteRecord(
        INVITE_ID_1,
        state,
        CREATED_AT,
        EXPIRES_AT,
        Optional.empty(),
        Optional.empty(),
        redeemTime,
        revokeTime,
        studioPublicId,
        studioAlias);
  }

  private static void assertZeroLeakageStructures() {
    var recordComponentNames =
        Arrays.stream(StudioInviteRecord.class.getRecordComponents())
            .map(c -> c.getName().toLowerCase(Locale.ROOT))
            .toList();
    assertThat(recordComponentNames)
        .noneMatch(name -> name.contains("token") || name.contains("hash") || name.contains("sha"));

    var permittedInspectTypes = InspectStudioInviteOutcome.class.getPermittedSubclasses();
    assertThat(permittedInspectTypes).hasSize(6);
    for (var permitted : permittedInspectTypes) {
      if (permitted.equals(InspectStudioInviteOutcome.Usable.class)) {
        assertThat(permitted.getRecordComponents())
            .extracting(c -> c.getName())
            .containsExactly("expireTime");
      } else {
        assertThat(permitted.getRecordComponents()).isEmpty();
      }
    }
    assertThat(UUID.fromString(INVITE_ID_1.value().toString()).version()).isEqualTo(7);
  }

  private static CreateStudioInviteCommand createCommand(
      String digest, Optional<String> email, Optional<String> label, Instant expireTime) {
    return new CreateStudioInviteCommand(
        INVITE_ID_1, digest, ADMIN_USER_ID, email, label, CREATED_AT, expireTime);
  }

  private static StudioInviteRecord activeRecord(StudioInviteId id, Instant createdAt) {
    return new StudioInviteRecord(
        id,
        StudioInviteState.ACTIVE,
        createdAt,
        EXPIRES_AT,
        Optional.empty(),
        Optional.empty(),
        Optional.empty(),
        Optional.empty(),
        Optional.empty(),
        Optional.empty());
  }
}
