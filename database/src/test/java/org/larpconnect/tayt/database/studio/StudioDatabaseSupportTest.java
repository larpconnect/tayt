package org.larpconnect.tayt.database.studio;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableList;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;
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
            true,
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
            false,
            1,
            NOW);

    assertThat(command.displayName()).isEqualTo("Emerald Troupe");
    assertThat(command.description()).contains("Line 1\nLine 2");
    assertThat(command.ownerEmail()).contains("owner@example.org");
    assertThat(blankDescCommand.description()).isEmpty();

    assertInvalidCommandDisplayNamesAndCounts();
    assertInvalidRecordTimestampsAndPageValues();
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
    return new CreateStudioCommand(
        ACTOR_ID,
        STUDIO_ID,
        PUBLIC_ID,
        displayName,
        ALIAS,
        Optional.empty(),
        ownerEmail,
        true,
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
  void isAliasDuplicateConflict_postgresServerErrorMessages_matchesOnlyAliasConstraint() {
    var pgAliasConstraint =
        new DataIntegrityViolationException(
            "wrapper", new PSQLException(new ServerErrorMessage("C23505\0nstudios_alias_key\0")));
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
                "duplicate key value violates unique constraint \"studios_alias_key\"",
                PSQLState.UNIQUE_VIOLATION));
    var pgWithoutServerErrorUnknown =
        new DataIntegrityViolationException(
            "wrapper", new PSQLException("duplicate key value", PSQLState.UNIQUE_VIOLATION));

    assertThat(StudioDatabaseSupport.isAliasDuplicateConflict(pgAliasConstraint)).isTrue();
    assertThat(StudioDatabaseSupport.isAliasDuplicateConflict(pgWithoutServerErrorMatching))
        .isTrue();
    assertThat(StudioDatabaseSupport.isAliasDuplicateConflict(pgPkeyConstraint)).isFalse();
    assertThat(StudioDatabaseSupport.isAliasDuplicateConflict(pgMissingConstraint)).isFalse();
    assertThat(StudioDatabaseSupport.isAliasDuplicateConflict(pgWithoutServerErrorUnknown))
        .isFalse();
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
  }
}
