package org.larpconnect.tayt.database.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableMap;
import java.sql.ResultSet;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.database.tx.RecordingJdbcClient;
import org.larpconnect.tayt.database.tx.RecordingTransactionManager;
import org.larpconnect.tayt.database.tx.StubResultSets;
import org.larpconnect.tayt.database.tx.UserRlsTransactionRunner;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.support.TransactionTemplate;

final class UserAccountRepositoryTest {
  private static final UserId USER_ID = UserId.parse("01960b6a-7e20-7c10-8000-000000000020");
  private static final PublicUserId PUBLIC_USER_ID =
      PublicUserId.parse("550e8400-e29b-41d4-a716-446655440001");
  private static final Instant UPDATED_AT = Instant.parse("2026-12-26T15:30:00Z");
  private static final OffsetDateTime UPDATED_AT_UTC =
      OffsetDateTime.ofInstant(UPDATED_AT, ZoneOffset.UTC);

  private RecordingTransactionManager txManager = new RecordingTransactionManager();
  private RecordingJdbcClient jdbcClient = new RecordingJdbcClient(txManager);

  @BeforeEach
  void setUp() {
    txManager = new RecordingTransactionManager();
    jdbcClient = new RecordingJdbcClient(txManager);
  }

  @Test
  void userAccountSnapshot_validAndBlankInputs_normalizesOrThrows() {
    var snapshot =
        new UserAccountSnapshot(
            USER_ID, PUBLIC_USER_ID, "  Grace Hopper ", "  Grace@Example.COM ", true, true, 2, 1);

    assertThat(snapshot.displayName()).isEqualTo("Grace Hopper");
    assertThat(snapshot.primaryEmail()).isEqualTo("grace@example.com");
    assertThat(snapshot.onboardingCompleted()).isTrue();
    assertThat(snapshot.instanceAdmin()).isTrue();
    assertThat(snapshot.ownedStudioCount()).isEqualTo(2);
    assertThat(snapshot.openRequestCount()).isEqualTo(1);

    assertThatThrownBy(() ->
            new UserAccountSnapshot(
                USER_ID, PUBLIC_USER_ID, "   ", "grace@example.com", false, false, 0, 0))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("displayName");
    assertThatThrownBy(() ->
            new UserAccountSnapshot(
                USER_ID, PUBLIC_USER_ID, "Grace Hopper", " \t ", false, false, 0, 0))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("primaryEmail");
    assertThatThrownBy(() ->
            new UserAccountSnapshot(
                USER_ID, PUBLIC_USER_ID, "Grace Hopper", "grace@example.com", true, false, -1, 0))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("ownedStudioCount");
    assertThatThrownBy(() ->
            new UserAccountSnapshot(
                USER_ID, PUBLIC_USER_ID, "Grace Hopper", "grace@example.com", true, false, 0, -1))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("openRequestCount");
  }

  @Test
  void userAccountSnapshot_unicodeWhitespace_stripsOrRejectsBlank() {
    var snapshot =
        new UserAccountSnapshot(
            USER_ID,
            PUBLIC_USER_ID,
            "\u2003Grace Hopper\u3000", // EM SPACE and IDEOGRAPHIC SPACE
            "\u3000Grace@Example.COM\u2003", // IDEOGRAPHIC SPACE and EM SPACE
            true,
            false,
            0,
            0);

    assertThat(snapshot.displayName()).isEqualTo("Grace Hopper");
    assertThat(snapshot.primaryEmail()).isEqualTo("grace@example.com");
    assertThatThrownBy(() ->
            new UserAccountSnapshot(
                USER_ID,
                PUBLIC_USER_ID,
                "\u2003\u3000", // EM SPACE and IDEOGRAPHIC SPACE
                "grace@example.com",
                false,
                false,
                0,
                0))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("displayName");
    assertThatThrownBy(() ->
            new UserAccountSnapshot(
                USER_ID,
                PUBLIC_USER_ID,
                "Grace Hopper",
                "\u2003\u3000", // EM SPACE and IDEOGRAPHIC SPACE
                false,
                false,
                0,
                0))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("primaryEmail");
  }

  @Test
  void findAccountById_authenticatedUser_setsLocalUserIdAndProjectsStudioAndOpenRequestCounts() {
    jdbcClient
        .enqueueScalar(USER_ID.value().toString())
        .enqueueQueryRow(
            accountRow(
                USER_ID.value(),
                PUBLIC_USER_ID.value(),
                "Grace Hopper",
                "grace@example.com",
                true,
                true,
                2,
                0))
        .enqueueScalar(USER_ID.value().toString())
        .enqueueQueryRow(
            accountRow(
                USER_ID.value(),
                PUBLIC_USER_ID.value(),
                "Grace Hopper",
                "grace@example.com",
                true,
                false,
                1,
                1))
        .enqueueScalar(USER_ID.value().toString())
        .enqueueEmptyQuery();
    var repository = createRepository();

    var onboardedAdmin = repository.findAccountById(USER_ID);
    var regularWithOpenRequest = repository.findAccountById(USER_ID);
    var missing = repository.findAccountById(USER_ID);

    assertThat(onboardedAdmin)
        .contains(
            new UserAccountSnapshot(
                USER_ID, PUBLIC_USER_ID, "Grace Hopper", "grace@example.com", true, true, 2, 0));
    assertThat(regularWithOpenRequest)
        .contains(
            new UserAccountSnapshot(
                USER_ID, PUBLIC_USER_ID, "Grace Hopper", "grace@example.com", true, false, 1, 1));
    assertThat(missing).isEmpty();
    assertThat(txManager.beginCount()).isEqualTo(3);
    assertThat(txManager.commitCount()).isEqualTo(3);
    assertThat(txManager.rollbackCount()).isZero();
    assertAccountQueryStatements();
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  private void assertAccountQueryStatements() {
    var statements = jdbcClient.executedStatements();
    assertThat(statements).hasSize(6);
    assertThat(statements).allSatisfy(stmt -> assertThat(stmt.transactionActive()).isTrue());

    var setConfigStmt = statements.get(0);
    assertThat(setConfigStmt.sql()).isEqualTo("SELECT set_config('tayt.current_user_id', ?, true)");
    assertThat(setConfigStmt.positionalParams()).containsExactly(USER_ID.value().toString());

    var selectStmt = statements.get(1);
    assertThat(selectStmt.sql())
        .contains("FROM tayt_user.users u")
        .contains("JOIN tayt_user.user_profiles p ON p.user_id = u.id")
        .contains("JOIN tayt_user.user_primary_emails pe ON pe.user_id = u.id")
        .contains("JOIN tayt_user.user_emails e ON e.id = pe.user_email_id AND e.user_id = u.id")
        .contains("JOIN tayt_user.user_email_verifications v ON v.user_email_id = e.id")
        .contains("LEFT JOIN tayt_admin.user_onboarding_completions c ON c.user_id = u.id")
        .contains("LEFT JOIN tayt_admin.instance_admins ia ON ia.user_id = u.id")
        .contains("(c.completed_at IS NOT NULL) AS onboarding_completed")
        .contains("(ia.user_id IS NOT NULL) AS instance_admin")
        .contains("FROM tayt_user.studio_admins sa")
        .contains("AS owned_studio_count")
        .contains("FROM tayt_admin.studio_request_open_aliases oa")
        .contains("JOIN tayt_admin.studio_requests sr ON sr.id = oa.request_id")
        .contains("WHERE sr.requested_by_user_id = u.id")
        .contains("AS open_request_count")
        .contains("WHERE u.id = :userId");
    assertThat(selectStmt.namedParams()).containsEntry("userId", USER_ID.value());
  }

  @Test
  void findAccountById_queryFailure_rollsBackRlsTransaction() {
    jdbcClient
        .enqueueScalar(USER_ID.value().toString())
        .enqueueFailure(new DataAccessResourceFailureException("db timeout"));
    var repository = createRepository();

    assertThatThrownBy(() -> repository.findAccountById(USER_ID))
        .isInstanceOf(DataAccessResourceFailureException.class)
        .hasMessage("db timeout");

    assertThat(txManager.beginCount()).isEqualTo(1);
    assertThat(txManager.commitCount()).isZero();
    assertThat(txManager.rollbackCount()).isEqualTo(1);
  }

  @Test
  void findProfileById_fullMinimalAndMissing_readsUnderRls() {
    jdbcClient
        .enqueueScalar(USER_ID.value().toString())
        .enqueueQueryRow(profileRow("Grace Hopper", "she/her", "Parlor & Nordic larp.", UPDATED_AT))
        .enqueueScalar(USER_ID.value().toString())
        .enqueueQueryRow(profileRow("Grace Hopper", null, null, UPDATED_AT))
        .enqueueScalar(USER_ID.value().toString())
        .enqueueEmptyQuery();
    var repository = createRepository();

    var full = repository.findProfileById(USER_ID);
    var minimal = repository.findProfileById(USER_ID);
    var missing = repository.findProfileById(USER_ID);

    assertThat(full)
        .contains(
            new UserProfileRecord(
                USER_ID,
                PUBLIC_USER_ID,
                "Grace Hopper",
                Optional.of("she/her"),
                Optional.of("Parlor & Nordic larp."),
                UPDATED_AT));
    assertThat(minimal)
        .contains(
            new UserProfileRecord(
                USER_ID,
                PUBLIC_USER_ID,
                "Grace Hopper",
                Optional.empty(),
                Optional.empty(),
                UPDATED_AT));
    assertThat(missing).isEmpty();

    var selectStmt = jdbcClient.executedStatements().get(1);
    assertThat(selectStmt.sql())
        .contains("FROM tayt_user.users u")
        .contains("JOIN tayt_user.user_profiles p ON p.user_id = u.id")
        .contains("LEFT JOIN tayt_user.user_profile_pronouns pr ON pr.user_id = u.id")
        .contains("LEFT JOIN tayt_user.user_profile_backgrounds bg ON bg.user_id = u.id")
        .contains("GREATEST(")
        .contains("AS update_time")
        .contains("WHERE u.id = :userId");
    assertThat(selectStmt.namedParams()).containsEntry("userId", USER_ID.value());
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void updateProfile_allFieldsSet_updatesDisplayNameUpsertsProjectionsAndRereadsInOneRlsTx() {
    jdbcClient
        .enqueueScalar(USER_ID.value().toString())
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueQueryRow(profileRow("Rowan Vale", "xe/xem/xyr", "Line 1\nLine 2", UPDATED_AT));
    var repository = createRepository();
    var command =
        new ProfileUpdateCommand(
            Optional.of("  Rowan Vale "),
            new OptionalTextMutation.Set(" xe/xem/xyr "),
            new OptionalTextMutation.Set("Line 1\r\nLine 2"));

    var updated = repository.updateProfile(USER_ID, command, UPDATED_AT);

    assertThat(updated)
        .contains(
            new UserProfileRecord(
                USER_ID,
                PUBLIC_USER_ID,
                "Rowan Vale",
                Optional.of("xe/xem/xyr"),
                Optional.of("Line 1\nLine 2"),
                UPDATED_AT));
    assertThat(txManager.beginCount()).isEqualTo(1);
    assertThat(txManager.commitCount()).isEqualTo(1);
    assertThat(txManager.rollbackCount()).isZero();
    assertAllFieldsUpdateStatements();
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  private void assertAllFieldsUpdateStatements() {
    var statements = jdbcClient.executedStatements();
    assertThat(statements).hasSize(5);
    assertThat(statements).allSatisfy(stmt -> assertThat(stmt.transactionActive()).isTrue());
    assertThat(statements.get(1).sql())
        .contains("UPDATE tayt_user.user_profiles")
        .contains("SET display_name = :displayName, updated_at = :updatedAt");
    assertThat(statements.get(1).namedParams())
        .containsEntry("userId", USER_ID.value())
        .containsEntry("displayName", "Rowan Vale")
        .containsEntry("updatedAt", UPDATED_AT_UTC);
    assertThat(statements.get(2).sql())
        .contains("INSERT INTO tayt_user.user_profile_pronouns")
        .contains("ON CONFLICT (user_id) DO UPDATE");
    assertThat(statements.get(2).namedParams())
        .containsEntry("pronouns", "xe/xem/xyr")
        .containsEntry("updatedAt", UPDATED_AT_UTC);
    assertThat(statements.get(3).sql())
        .contains("INSERT INTO tayt_user.user_profile_backgrounds")
        .contains("ON CONFLICT (user_id) DO UPDATE");
    assertThat(statements.get(3).namedParams())
        .containsEntry("background", "Line 1\nLine 2")
        .containsEntry("updatedAt", UPDATED_AT_UTC);
    assertThat(statements.get(4).sql()).contains("FROM tayt_user.users u");
  }

  @Test
  void updateProfile_clearOptionalFieldsWithoutDisplayName_touchesProfileAndDeletesRows() {
    jdbcClient
        .enqueueScalar(USER_ID.value().toString())
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueQueryRow(profileRow("Alice Vane", null, null, UPDATED_AT));
    var repository = createRepository();
    var command =
        new ProfileUpdateCommand(
            Optional.empty(), new OptionalTextMutation.Clear(), new OptionalTextMutation.Clear());

    var updated = repository.updateProfile(USER_ID, command, UPDATED_AT);

    assertThat(updated)
        .contains(
            new UserProfileRecord(
                USER_ID,
                PUBLIC_USER_ID,
                "Alice Vane",
                Optional.empty(),
                Optional.empty(),
                UPDATED_AT));
    var statements = jdbcClient.executedStatements();
    assertThat(statements).hasSize(5);
    assertThat(statements.get(1).sql())
        .contains("UPDATE tayt_user.user_profiles")
        .contains("SET updated_at = :updatedAt")
        .doesNotContain("display_name");
    assertThat(statements.get(2).sql()).contains("DELETE FROM tayt_user.user_profile_pronouns");
    assertThat(statements.get(3).sql()).contains("DELETE FROM tayt_user.user_profile_backgrounds");
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void updateProfile_noOpCommand_rereadsExistingProfileWithoutWrites() {
    jdbcClient
        .enqueueScalar(USER_ID.value().toString())
        .enqueueQueryRow(profileRow("Alice Vane", "she/they", null, UPDATED_AT));
    var repository = createRepository();
    var command =
        new ProfileUpdateCommand(
            Optional.empty(),
            new OptionalTextMutation.Unchanged(),
            new OptionalTextMutation.Unchanged());

    var result = repository.updateProfile(USER_ID, command, UPDATED_AT.plusSeconds(60));

    assertThat(result)
        .contains(
            new UserProfileRecord(
                USER_ID,
                PUBLIC_USER_ID,
                "Alice Vane",
                Optional.of("she/they"),
                Optional.empty(),
                UPDATED_AT));
    assertThat(jdbcClient.executedStatements()).hasSize(2);
    assertThat(jdbcClient.executedStatements().get(1).sql()).contains("FROM tayt_user.users u");
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void updateProfile_missingUserProfile_returnsEmptyWithoutWritingOptionalTables() {
    jdbcClient
        .enqueueScalar(USER_ID.value().toString())
        .enqueueUpdate(0)
        .enqueueScalar(USER_ID.value().toString())
        .enqueueUpdate(0);
    var repository = createRepository();
    var withDisplayName =
        new ProfileUpdateCommand(
            Optional.of("Ghost"),
            new OptionalTextMutation.Set("they/them"),
            new OptionalTextMutation.Set("Bio"));
    var pronounsOnly =
        new ProfileUpdateCommand(
            Optional.empty(),
            new OptionalTextMutation.Set("they/them"),
            new OptionalTextMutation.Unchanged());

    assertThat(repository.updateProfile(USER_ID, withDisplayName, UPDATED_AT)).isEmpty();
    assertThat(repository.updateProfile(USER_ID, pronounsOnly, UPDATED_AT)).isEmpty();
    assertThat(jdbcClient.executedStatements()).hasSize(4);
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void updateProfile_projectionWriteFailure_rollsBackRlsTransaction() {
    jdbcClient
        .enqueueScalar(USER_ID.value().toString())
        .enqueueUpdate(1)
        .enqueueFailure(new DataAccessResourceFailureException("pronouns write failed"));
    var repository = createRepository();
    var command =
        new ProfileUpdateCommand(
            Optional.of("Alice Vane"),
            new OptionalTextMutation.Set("they/them"),
            new OptionalTextMutation.Unchanged());

    assertThatThrownBy(() -> repository.updateProfile(USER_ID, command, UPDATED_AT))
        .isInstanceOf(DataAccessResourceFailureException.class)
        .hasMessage("pronouns write failed");
    assertThat(txManager.beginCount()).isEqualTo(1);
    assertThat(txManager.commitCount()).isZero();
    assertThat(txManager.rollbackCount()).isEqualTo(1);
  }

  private UserAccountRepository createRepository() {
    var rlsRunner = UserRlsTransactionRunner.create(new TransactionTemplate(txManager), jdbcClient);
    return UserAccountRepository.create(jdbcClient, rlsRunner);
  }

  private static ResultSet accountRow(
      UUID id,
      UUID publicId,
      String displayName,
      String email,
      boolean onboardingCompleted,
      boolean instanceAdmin,
      int ownedStudioCount,
      int openRequestCount) {
    return StubResultSets.fromMap(
        ImmutableMap.of(
            "id", id,
            "public_id", publicId,
            "display_name", displayName,
            "email", email,
            "onboarding_completed", onboardingCompleted,
            "instance_admin", instanceAdmin,
            "owned_studio_count", ownedStudioCount,
            "open_request_count", openRequestCount));
  }

  private static ResultSet profileRow(
      String displayName,
      @Nullable String pronouns,
      @Nullable String background,
      Instant updateTime) {
    var columns = new HashMap<String, Object>();
    columns.put("id", USER_ID.value());
    columns.put("public_id", PUBLIC_USER_ID.value());
    columns.put("display_name", displayName);
    if (pronouns != null) {
      columns.put("pronouns", pronouns);
    }
    if (background != null) {
      columns.put("background", background);
    }
    columns.put("update_time", OffsetDateTime.ofInstant(updateTime, ZoneOffset.UTC));
    return StubResultSets.fromMap(columns);
  }
}
