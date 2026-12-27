package org.larpconnect.tayt.database.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableMap;
import java.sql.ResultSet;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.tx.AdminTransactionRunner;
import org.larpconnect.tayt.database.tx.RecordingJdbcClient;
import org.larpconnect.tayt.database.tx.RecordingTransactionManager;
import org.larpconnect.tayt.database.tx.StubResultSets;
import org.larpconnect.tayt.database.user.OnboardingCompletionRecord;
import org.larpconnect.tayt.database.user.OptionalTextMutation;
import org.larpconnect.tayt.database.user.ProfileUpdateCommand;
import org.larpconnect.tayt.database.user.UserProfileRecord;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.support.TransactionTemplate;

final class AdminAuthRepositoryOnboardingTest {
  private static final UserId USER_ID = UserId.parse("01960b6a-7e20-7c10-8000-000000000010");
  private static final PublicUserId PUBLIC_USER_ID =
      PublicUserId.parse("550e8400-e29b-41d4-a716-446655440000");
  private static final Instant FIRST_TIME = Instant.parse("2026-12-26T15:00:00Z");
  private static final Instant RETRY_TIME = Instant.parse("2026-12-26T16:00:00Z");
  private static final OffsetDateTime FIRST_TIME_UTC =
      OffsetDateTime.ofInstant(FIRST_TIME, ZoneOffset.UTC);
  private static final OffsetDateTime RETRY_TIME_UTC =
      OffsetDateTime.ofInstant(RETRY_TIME, ZoneOffset.UTC);

  private RecordingTransactionManager txManager = new RecordingTransactionManager();
  private RecordingJdbcClient jdbcClient = new RecordingJdbcClient(txManager);

  @BeforeEach
  void setUp() {
    txManager = new RecordingTransactionManager();
    jdbcClient = new RecordingJdbcClient(txManager);
  }

  @Test
  void completeOnboarding_firstTimeWithAllFields_persistsProfileAndCompletionAtomically() {
    jdbcClient
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueQueryRow(
            profileRow("Rowan Vale", "xe/xem/xyr", "Blackbox.\nHappy to NPC.", FIRST_TIME))
        .enqueueUpdate(1)
        .enqueueQueryRow(completedAtRow(FIRST_TIME));
    var repository = createRepository();
    var command =
        new ProfileUpdateCommand(
            Optional.of("Rowan Vale"),
            new OptionalTextMutation.Set("xe/xem/xyr"),
            new OptionalTextMutation.Set("Blackbox.\r\nHappy to NPC."));

    var result = repository.completeOnboarding(USER_ID, command, FIRST_TIME);

    assertThat(result)
        .contains(
            new OnboardingCompletionRecord(
                new UserProfileRecord(
                    USER_ID,
                    PUBLIC_USER_ID,
                    "Rowan Vale",
                    Optional.of("xe/xem/xyr"),
                    Optional.of("Blackbox.\nHappy to NPC."),
                    FIRST_TIME),
                FIRST_TIME));
    assertThat(txManager.beginCount()).isEqualTo(1);
    assertThat(txManager.commitCount()).isEqualTo(1);
    assertThat(txManager.rollbackCount()).isZero();
    assertFirstTimeStatements();
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  private void assertFirstTimeStatements() {
    var statements = jdbcClient.executedStatements();
    assertThat(statements).hasSize(6);
    assertThat(statements).allSatisfy(stmt -> assertThat(stmt.transactionActive()).isTrue());
    assertThat(statements.get(0).sql())
        .contains("UPDATE tayt_user.user_profiles")
        .contains("SET display_name = :displayName, updated_at = :updatedAt");
    assertThat(statements.get(1).sql())
        .contains("INSERT INTO tayt_user.user_profile_pronouns")
        .contains("ON CONFLICT (user_id) DO UPDATE");
    assertThat(statements.get(2).sql())
        .contains("INSERT INTO tayt_user.user_profile_backgrounds")
        .contains("ON CONFLICT (user_id) DO UPDATE");
    assertThat(statements.get(3).sql())
        .contains("FROM tayt_user.users u")
        .contains("LEFT JOIN tayt_user.user_profile_pronouns pr")
        .contains("LEFT JOIN tayt_user.user_profile_backgrounds bg");
    assertThat(statements.get(4).sql())
        .contains("INSERT INTO tayt_admin.user_onboarding_completions (user_id, completed_at)")
        .contains("ON CONFLICT (user_id) DO NOTHING");
    assertThat(statements.get(4).namedParams())
        .containsEntry("userId", USER_ID.value())
        .containsEntry("completedAt", FIRST_TIME_UTC);
    assertThat(statements.get(5).sql())
        .contains("SELECT completed_at")
        .contains("FROM tayt_admin.user_onboarding_completions");
  }

  @Test
  void completeOnboarding_idempotentRetryClearingOptionalFields_preservesOriginalCompleteTime() {
    jdbcClient
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueQueryRow(profileRow("Alice Vane", null, null, RETRY_TIME))
        .enqueueUpdate(0)
        .enqueueQueryRow(completedAtRow(FIRST_TIME));
    var repository = createRepository();
    var command =
        new ProfileUpdateCommand(
            Optional.empty(), new OptionalTextMutation.Clear(), new OptionalTextMutation.Clear());

    var result = repository.completeOnboarding(USER_ID, command, RETRY_TIME);

    assertThat(result)
        .contains(
            new OnboardingCompletionRecord(
                new UserProfileRecord(
                    USER_ID,
                    PUBLIC_USER_ID,
                    "Alice Vane",
                    Optional.empty(),
                    Optional.empty(),
                    RETRY_TIME),
                FIRST_TIME));
    var statements = jdbcClient.executedStatements();
    assertThat(statements).hasSize(6);
    assertThat(statements.get(0).sql())
        .contains("UPDATE tayt_user.user_profiles")
        .contains("SET updated_at = :updatedAt")
        .doesNotContain("display_name");
    assertThat(statements.get(0).namedParams()).containsEntry("updatedAt", RETRY_TIME_UTC);
    assertThat(statements.get(1).sql()).contains("DELETE FROM tayt_user.user_profile_pronouns");
    assertThat(statements.get(2).sql()).contains("DELETE FROM tayt_user.user_profile_backgrounds");
    assertThat(statements.get(3).sql()).contains("FROM tayt_user.users u");
    assertThat(statements.get(4).namedParams()).containsEntry("completedAt", RETRY_TIME_UTC);
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void completeOnboarding_noOpCommandWithExistingProfile_recordsCompletionWithoutProfileWrites() {
    jdbcClient
        .enqueueQueryRow(profileRow("Alice Vane", "she/her", null, FIRST_TIME))
        .enqueueUpdate(1)
        .enqueueQueryRow(completedAtRow(FIRST_TIME));
    var repository = createRepository();
    var noOp =
        new ProfileUpdateCommand(
            Optional.empty(),
            new OptionalTextMutation.Unchanged(),
            new OptionalTextMutation.Unchanged());

    var completed = repository.completeOnboarding(USER_ID, noOp, FIRST_TIME);

    assertThat(completed)
        .contains(
            new OnboardingCompletionRecord(
                new UserProfileRecord(
                    USER_ID,
                    PUBLIC_USER_ID,
                    "Alice Vane",
                    Optional.of("she/her"),
                    Optional.empty(),
                    FIRST_TIME),
                FIRST_TIME));
    var statements = jdbcClient.executedStatements();
    assertThat(statements).hasSize(3);
    assertThat(statements.get(0).sql()).contains("FROM tayt_user.users u");
    assertThat(statements.get(1).sql())
        .contains("INSERT INTO tayt_admin.user_onboarding_completions (user_id, completed_at)");
    assertThat(statements.get(2).sql())
        .contains("SELECT completed_at")
        .contains("FROM tayt_admin.user_onboarding_completions");
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void completeOnboarding_noOpCommandWithMissingProfile_returnsEmptyWithoutInsertingCompletion() {
    jdbcClient.enqueueEmptyQuery();
    var repository = createRepository();
    var noOp =
        new ProfileUpdateCommand(
            Optional.empty(),
            new OptionalTextMutation.Unchanged(),
            new OptionalTextMutation.Unchanged());

    var missing = repository.completeOnboarding(USER_ID, noOp, FIRST_TIME);

    assertThat(missing).isEmpty();
    var statements = jdbcClient.executedStatements();
    assertThat(statements).hasSize(1);
    assertThat(statements.get(0).sql()).contains("FROM tayt_user.users u");
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void completeOnboarding_displayNameUpdateMissingProfile_returnsEmptyWithoutInsertingCompletion() {
    jdbcClient.enqueueUpdate(0);
    var repository = createRepository();
    var withDisplayName =
        new ProfileUpdateCommand(
            Optional.of("Ghost"),
            new OptionalTextMutation.Unchanged(),
            new OptionalTextMutation.Unchanged());

    var result = repository.completeOnboarding(USER_ID, withDisplayName, FIRST_TIME);

    assertThat(result).isEmpty();
    assertThat(jdbcClient.executedStatements()).hasSize(1);
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void completeOnboarding_touchOnlyMissingProfile_returnsEmptyWithoutInsertingCompletion() {
    jdbcClient.enqueueUpdate(0);
    var repository = createRepository();
    var touchOnly =
        new ProfileUpdateCommand(
            Optional.empty(),
            new OptionalTextMutation.Set("any"),
            new OptionalTextMutation.Unchanged());

    var result = repository.completeOnboarding(USER_ID, touchOnly, FIRST_TIME);

    assertThat(result).isEmpty();
    assertThat(jdbcClient.executedStatements()).hasSize(1);
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void completeOnboarding_completionInsertFailure_rollsBackProfileWritesAtomically() {
    jdbcClient
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueQueryRow(profileRow("Alice Vane", "she/they", null, FIRST_TIME))
        .enqueueFailure(new DataAccessResourceFailureException("onboarding insert failed"));
    var repository = createRepository();
    var command =
        new ProfileUpdateCommand(
            Optional.of("Alice Vane"),
            new OptionalTextMutation.Set("she/they"),
            new OptionalTextMutation.Unchanged());

    assertThatThrownBy(() -> repository.completeOnboarding(USER_ID, command, FIRST_TIME))
        .isInstanceOf(DataAccessResourceFailureException.class)
        .hasMessage("onboarding insert failed");

    assertThat(txManager.beginCount()).isEqualTo(1);
    assertThat(txManager.commitCount()).isZero();
    assertThat(txManager.rollbackCount()).isEqualTo(1);
    assertThat(jdbcClient.executedStatements()).hasSize(4);
  }

  private AdminAuthRepository createRepository() {
    var txRunner = AdminTransactionRunner.create(new TransactionTemplate(txManager));
    return AdminAuthRepository.create(jdbcClient, txRunner, UuidGenerator.system());
  }

  private static ResultSet completedAtRow(Instant completedAt) {
    return StubResultSets.fromMap(
        ImmutableMap.of("completed_at", OffsetDateTime.ofInstant(completedAt, ZoneOffset.UTC)));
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
