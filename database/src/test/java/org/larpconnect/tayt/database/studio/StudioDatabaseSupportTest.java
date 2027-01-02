package org.larpconnect.tayt.database.studio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableList;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.PublicStudioId;
import org.larpconnect.tayt.common.id.StudioAlias;
import org.larpconnect.tayt.common.id.StudioId;
import org.larpconnect.tayt.common.id.UserId;
import org.postgresql.util.PSQLException;
import org.postgresql.util.PSQLState;
import org.postgresql.util.ServerErrorMessage;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;

final class StudioDatabaseSupportTest {
  private static final UserId ACTOR_ID = UserId.parse("01960b6a-7e20-7c10-8000-000000000050");
  private static final StudioId STUDIO_ID = StudioId.parse("01960b6a-7e20-7c10-8000-000000000051");
  private static final PublicStudioId PUBLIC_ID =
      PublicStudioId.parse("550e8400-e29b-41d4-a716-446655440051");
  private static final StudioAlias ALIAS = StudioAlias.parse("emerald-troupe");
  private static final Instant NOW = Instant.parse("2026-12-28T12:00:00Z");

  @Test
  void studioRecordAndCommand_validAndInvalidFields_normalizeOrThrow() {
    var command =
        new CreateStudioCommand(
            ACTOR_ID,
            STUDIO_ID,
            PUBLIC_ID,
            "  Emerald Troupe ",
            ALIAS,
            Optional.of("  Line 1\r\nLine 2  "),
            Optional.of("  Owner@Example.ORG "),
            Optional.empty(),
            StudioCreationMode.SELF_SERVE,
            3,
            NOW);
    var blankDescCommand =
        new CreateStudioCommand(
            ACTOR_ID,
            STUDIO_ID,
            PUBLIC_ID,
            "Emerald Troupe",
            ALIAS,
            Optional.of("   \r\n  "),
            Optional.empty(),
            Optional.empty(),
            StudioCreationMode.ADMIN_ONLY,
            1,
            NOW);

    assertThat(command.displayName()).isEqualTo("Emerald Troupe");
    assertThat(command.description()).contains("Line 1\nLine 2");
    assertThat(command.ownerEmail()).contains("owner@example.org");
    assertThat(command.inviteTokenHashBase64Url()).isEmpty();
    assertThat(command.registrationMode()).isEqualTo(StudioCreationMode.SELF_SERVE);
    assertThat(command.toString())
        .contains("inviteTokenHashBase64Url=Optional.empty")
        .contains("registrationMode=SELF_SERVE");
    assertThat(blankDescCommand.description()).isEmpty();

    assertInvalidCommandDisplayNamesAndCounts();
    assertInvalidRecordTimestampsAndPageValues();
  }

  @Test
  void createStudioCommand_inviteTokenDigest_validatesMutualExclusionAndRedactsToString() {
    var validDigest = TokenDigests.sha256Base64Url("raw-studio-invite-secret");
    var invitedCommand =
        commandWith("Emerald Troupe", Optional.empty(), Optional.of(validDigest), 3);

    assertThat(invitedCommand.inviteTokenHashBase64Url()).contains(validDigest);
    assertThat(invitedCommand.toString())
        .contains("inviteTokenHashBase64Url=Optional[[REDACTED]]")
        .doesNotContain(validDigest);

    assertThatThrownBy(() ->
            commandWith(
                "Emerald Troupe", Optional.of("owner@example.org"), Optional.of(validDigest), 3))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("must not both be present");
    assertThatThrownBy(() -> commandWith("Emerald Troupe", Optional.empty(), Optional.of("   "), 3))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("inviteTokenHashBase64Url");
    assertThatThrownBy(() ->
            commandWith("Emerald Troupe", Optional.empty(), Optional.of(validDigest + "="), 3))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("canonical");
    assertThatThrownBy(() ->
            commandWith(
                "Emerald Troupe",
                Optional.empty(),
                Optional.of(TokenDigests.encodeBase64Url(new byte[31])),
                3))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("32 bytes");
    assertThatThrownBy(() ->
            commandWith("Emerald Troupe", Optional.empty(), Optional.of(validDigest + "\n"), 3))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("control characters");
    assertWhitespacePaddedInviteDigestsRejected(validDigest);
  }

  private static void assertWhitespacePaddedInviteDigestsRejected(String validDigest) {
    assertThatThrownBy(() ->
            commandWith("Emerald Troupe", Optional.empty(), Optional.of(" " + validDigest), 3))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            commandWith("Emerald Troupe", Optional.empty(), Optional.of(validDigest + " "), 3))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            commandWith(
                "Emerald Troupe",
                Optional.empty(),
                Optional.of("\u2003" + validDigest), // EM SPACE
                3))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() ->
            commandWith(
                "Emerald Troupe",
                Optional.empty(),
                Optional.of(validDigest + "\u3000"), // IDEOGRAPHIC SPACE
                3))
        .isInstanceOf(IllegalArgumentException.class);
  }

  private static void assertInvalidCommandDisplayNamesAndCounts() {
    assertThatThrownBy(() -> commandWith("   ", Optional.empty(), 3))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("displayName");
    assertThatThrownBy(() -> commandWith("Bad\nName", Optional.empty(), 3))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("control characters");
    assertThatThrownBy(() ->
            commandWith(
                "a".repeat(StudioDatabaseSupport.MAX_DISPLAY_NAME_LENGTH + 1), Optional.empty(), 3))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("120");
    assertThatThrownBy(() -> commandWith("Emerald", Optional.of("  "), 3))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("ownerEmail");
    assertThatThrownBy(() -> commandWith("Emerald", Optional.of("not-an-email"), 3))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("ownerEmail");
    assertThatThrownBy(() -> commandWith("Emerald", Optional.of("owner@example.org\u00A0"), 3))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("ownerEmail");
    assertThatThrownBy(() -> commandWith("Emerald", Optional.empty(), 0))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("maxOwnedStudiosPerUser");
  }

  private static CreateStudioCommand commandWith(
      String displayName, Optional<String> ownerEmail, int maxOwnedStudiosPerUser) {
    return commandWith(displayName, ownerEmail, Optional.empty(), maxOwnedStudiosPerUser);
  }

  private static CreateStudioCommand commandWith(
      String displayName,
      Optional<String> ownerEmail,
      Optional<String> inviteTokenHashBase64Url,
      int maxOwnedStudiosPerUser) {
    return new CreateStudioCommand(
        ACTOR_ID,
        STUDIO_ID,
        PUBLIC_ID,
        displayName,
        ALIAS,
        Optional.empty(),
        ownerEmail,
        inviteTokenHashBase64Url,
        StudioCreationMode.SELF_SERVE,
        maxOwnedStudiosPerUser,
        NOW);
  }

  private static void assertInvalidRecordTimestampsAndPageValues() {
    assertThatThrownBy(() ->
            new StudioRecord(
                STUDIO_ID,
                PUBLIC_ID,
                ALIAS,
                "Emerald",
                Optional.empty(),
                true,
                NOW,
                NOW.minusSeconds(1)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("updateTime");
    assertThatThrownBy(() -> new CreateStudioOutcome.QuotaExceeded(-1, 3))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("ownedStudioCount");
    assertThatThrownBy(() -> new CreateStudioOutcome.QuotaExceeded(1, 0))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("maxOwnedStudiosPerUser");
    assertThatThrownBy(() -> new StudioPageResult.Page(ImmutableList.of(), Optional.of("  ")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("nextPageToken");
    assertThatThrownBy(() -> new StudioPageResult.Page(ImmutableList.of(), Optional.of("tok\n")))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("nextPageToken");
    assertThatThrownBy(() -> StudioDatabaseSupport.requireValidPageSize(0))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("pageSize");
    assertThatThrownBy(() ->
            StudioDatabaseSupport.requireValidPageSize(StudioDatabaseSupport.MAX_PAGE_SIZE + 1))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("pageSize");
  }

  @Test
  void isAliasDuplicateConflict_postgresServerErrorMessages_matchesOnlyAliasConstraints() {
    var pgAliasConstraint =
        new DataIntegrityViolationException(
            "wrapper", new PSQLException(new ServerErrorMessage("C23505\0nstudios_alias_key\0")));
    var pgReservedConstraint =
        new DataIntegrityViolationException(
            "wrapper",
            new PSQLException(new ServerErrorMessage("C23505\0nreserved_studio_aliases_pkey\0")));
    var pgOpenAliasConstraint =
        new DataIntegrityViolationException(
            "wrapper",
            new PSQLException(
                new ServerErrorMessage("C23505\0nstudio_request_open_aliases_alias_key\0")));
    var pgPkeyConstraint =
        new DuplicateKeyException(
            "mentions studios_alias_key in wrapper but structured constraint is studios_pkey",
            new PSQLException(new ServerErrorMessage("C23505\0nstudios_pkey\0")));
    var pgMissingConstraint =
        new DuplicateKeyException(
            "mentions studios_alias_key in wrapper but structured constraint is null",
            new PSQLException(new ServerErrorMessage("C23505\0Mduplicate key\0")));
    var pgWithoutServerErrorMatching =
        new DataIntegrityViolationException(
            "wrapper",
            new PSQLException(
                "duplicate key value violates unique constraint \"reserved_studio_aliases_pkey\"",
                PSQLState.UNIQUE_VIOLATION));
    var pgWithoutServerErrorUnknown =
        new DataIntegrityViolationException(
            "wrapper", new PSQLException("duplicate key value", PSQLState.UNIQUE_VIOLATION));

    assertThat(StudioDatabaseSupport.isAliasDuplicateConflict(pgAliasConstraint)).isTrue();
    assertThat(StudioDatabaseSupport.isAliasDuplicateConflict(pgReservedConstraint)).isTrue();
    assertThat(StudioDatabaseSupport.isAliasDuplicateConflict(pgOpenAliasConstraint)).isTrue();
    assertThat(StudioDatabaseSupport.isAliasDuplicateConflict(pgWithoutServerErrorMatching))
        .isTrue();
    assertThat(StudioDatabaseSupport.isAliasDuplicateConflict(pgPkeyConstraint)).isFalse();
    assertThat(StudioDatabaseSupport.isAliasDuplicateConflict(pgMissingConstraint)).isFalse();
    assertThat(StudioDatabaseSupport.isAliasDuplicateConflict(pgWithoutServerErrorUnknown))
        .isFalse();
    assertThat(StudioDatabaseSupport.isReservedAliasDuplicateConflict(pgReservedConstraint))
        .isTrue();
    assertThat(StudioDatabaseSupport.isReservedAliasDuplicateConflict(pgMissingConstraint))
        .isTrue();
    assertThat(StudioDatabaseSupport.isReservedAliasDuplicateConflict(pgPkeyConstraint)).isFalse();
  }

  @Test
  void isAliasDuplicateConflict_uniqueAndNonAliasViolations_classifiesAccurately() {
    var aliasDuplicate =
        new DuplicateKeyException(
            "duplicate key value violates unique constraint \"studios_alias_key\"");
    var genericDuplicate = new DuplicateKeyException("duplicate");
    var sqlState23505Alias =
        new DataIntegrityViolationException(
            "constraint failure",
            new SQLException("duplicate key violates studios_alias_key", "23505"));
    var sqlState23505Unknown =
        new DataIntegrityViolationException(
            "constraint failure",
            new SQLException("duplicate key violates some_other_unique_key", "23505"));
    var pkeyDuplicate =
        new DuplicateKeyException(
            "duplicate key value violates unique constraint \"studios_pkey\"");
    var publicIdDuplicate =
        new DataIntegrityViolationException(
            "wrapper",
            new SQLException(
                "duplicate key value violates unique constraint \"studios_public_id_key\"",
                "23505"));
    var checkViolation =
        new DataIntegrityViolationException(
            "check failure", new SQLException("studios_alias_key check", "23514"));
    var noMessageDuplicate = new DuplicateKeyException(null);

    assertThat(StudioDatabaseSupport.isAliasDuplicateConflict(aliasDuplicate)).isTrue();
    assertThat(StudioDatabaseSupport.isAliasDuplicateConflict(sqlState23505Alias)).isTrue();
    assertThat(StudioDatabaseSupport.isAliasDuplicateConflict(genericDuplicate)).isFalse();
    assertThat(StudioDatabaseSupport.isAliasDuplicateConflict(noMessageDuplicate)).isFalse();
    assertThat(StudioDatabaseSupport.isAliasDuplicateConflict(sqlState23505Unknown)).isFalse();
    assertThat(StudioDatabaseSupport.isAliasDuplicateConflict(pkeyDuplicate)).isFalse();
    assertThat(StudioDatabaseSupport.isAliasDuplicateConflict(publicIdDuplicate)).isFalse();
    assertThat(StudioDatabaseSupport.isAliasDuplicateConflict(checkViolation)).isFalse();
    assertThat(StudioDatabaseSupport.isReservedAliasDuplicateConflict(genericDuplicate)).isTrue();
    assertThat(StudioDatabaseSupport.isReservedAliasDuplicateConflict(sqlState23505Unknown))
        .isTrue();
    assertThat(StudioDatabaseSupport.isReservedAliasDuplicateConflict(checkViolation)).isFalse();
  }

  @Test
  void studioPageCursor_outOfRangeAndBoundaryInstants_rejectsUnsafeAndAcceptsSafeBounds() {
    var minInstant = Instant.parse("0001-01-01T00:00:00Z");
    var maxInstant = Instant.parse("9999-12-31T23:59:59.999999Z");
    assertThat(StudioPageCursor.decode(StudioPageCursor.encode(minInstant, PUBLIC_ID)))
        .contains(new StudioPageCursor(minInstant, PUBLIC_ID));
    assertThat(StudioPageCursor.decode(StudioPageCursor.encode(maxInstant, PUBLIC_ID)))
        .contains(new StudioPageCursor(maxInstant, PUBLIC_ID));

    var outOfRangeTimestamps =
        ImmutableList.of(
            "+1000000000-12-31T23:59:59Z",
            "+300000-01-01T00:00:00Z",
            "-100000-01-01T00:00:00Z",
            "0000-12-31T23:59:59Z",
            "+10000-01-01T00:00:00Z");
    for (var timestamp : outOfRangeTimestamps) {
      var token = StudioPageCursor.encode(Instant.parse(timestamp), PUBLIC_ID);
      assertThat(StudioPageCursor.decode(token)).as("out-of-range %s", timestamp).isEmpty();
    }
  }

  @Test
  void createStudioOutcome_sealedHierarchy_groupsRejectionsExhaustively() {
    var created =
        new CreateStudioOutcome.Created(
            new StudioRecord(
                STUDIO_ID, PUBLIC_ID, ALIAS, "Emerald", Optional.empty(), true, NOW, NOW),
            Optional.empty());
    var outcomes =
        ImmutableList.<CreateStudioOutcome>of(
            created,
            new CreateStudioOutcome.ActorNotFound(),
            new CreateStudioOutcome.AliasAlreadyExists(),
            new CreateStudioOutcome.OwnerEmailForbidden(),
            new CreateStudioOutcome.OnboardingRequired(),
            new CreateStudioOutcome.RegistrationRestricted(),
            new CreateStudioOutcome.ApprovalRequired(),
            new CreateStudioOutcome.QuotaExceeded(2, 3),
            new CreateStudioOutcome.OwnerEmailNotFound(),
            new CreateStudioOutcome.InviteNotFound(),
            new CreateStudioOutcome.InviteAlreadyRedeemed(),
            new CreateStudioOutcome.InviteRevoked(),
            new CreateStudioOutcome.InviteExpired(),
            new CreateStudioOutcome.InviteEmailMismatch());

    assertThat(CreateStudioOutcome.class.getPermittedSubclasses()).hasSize(5);
    assertThat(CreateStudioOutcome.PolicyRejection.class.getPermittedSubclasses()).hasSize(6);
    assertThat(CreateStudioOutcome.InviteRejection.class.getPermittedSubclasses()).hasSize(5);
    assertThat(outcomes.stream().map(StudioDatabaseSupportTest::classifyCreateOutcome).toList())
        .containsExactly(
            "created",
            "actor_not_found",
            "alias_already_exists",
            "owner_email_forbidden",
            "onboarding_required",
            "registration_restricted",
            "approval_required",
            "quota_exceeded",
            "owner_email_not_found",
            "invite_not_found",
            "invite_already_redeemed",
            "invite_revoked",
            "invite_expired",
            "invite_email_mismatch");
  }

  private static String classifyCreateOutcome(CreateStudioOutcome outcome) {
    return switch (outcome) {
      case CreateStudioOutcome.Created ignored -> "created";
      case CreateStudioOutcome.ActorNotFound ignored -> "actor_not_found";
      case CreateStudioOutcome.AliasAlreadyExists ignored -> "alias_already_exists";
      case CreateStudioOutcome.PolicyRejection rejection -> classifyPolicyRejection(rejection);
      case CreateStudioOutcome.InviteRejection rejection -> classifyInviteRejection(rejection);
    };
  }

  private static String classifyPolicyRejection(CreateStudioOutcome.PolicyRejection rejection) {
    return switch (rejection) {
      case CreateStudioOutcome.OwnerEmailForbidden ignored -> "owner_email_forbidden";
      case CreateStudioOutcome.OnboardingRequired ignored -> "onboarding_required";
      case CreateStudioOutcome.RegistrationRestricted ignored -> "registration_restricted";
      case CreateStudioOutcome.ApprovalRequired ignored -> "approval_required";
      case CreateStudioOutcome.QuotaExceeded ignored -> "quota_exceeded";
      case CreateStudioOutcome.OwnerEmailNotFound ignored -> "owner_email_not_found";
    };
  }

  private static String classifyInviteRejection(CreateStudioOutcome.InviteRejection rejection) {
    return switch (rejection) {
      case CreateStudioOutcome.InviteNotFound ignored -> "invite_not_found";
      case CreateStudioOutcome.InviteAlreadyRedeemed ignored -> "invite_already_redeemed";
      case CreateStudioOutcome.InviteRevoked ignored -> "invite_revoked";
      case CreateStudioOutcome.InviteExpired ignored -> "invite_expired";
      case CreateStudioOutcome.InviteEmailMismatch ignored -> "invite_email_mismatch";
    };
  }
}
