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

final class UserAccountRepositoryOnboardingTest {
  private static final UserId USER_ID = UserId.parse("01960b6a-7e20-7c10-8000-000000000021");
  private static final PublicUserId PUBLIC_USER_ID =
      PublicUserId.parse("550e8400-e29b-41d4-a716-446655440002");
  private static final Instant COMPLETED_AT = Instant.parse("2026-12-26T15:00:00Z");
  private static final Instant REPLAY_AT = Instant.parse("2026-12-26T16:30:00Z");
  private static final OffsetDateTime REPLAY_AT_UTC =
      OffsetDateTime.ofInstant(REPLAY_AT, ZoneOffset.UTC);

  private RecordingTransactionManager txManager = new RecordingTransactionManager();
  private RecordingJdbcClient jdbcClient = new RecordingJdbcClient(txManager);

  @BeforeEach
  void setUp() {
    txManager = new RecordingTransactionManager();
    jdbcClient = new RecordingJdbcClient(txManager);
  }

  @Test
  void updateProfileForCompletedOnboarding_notYetCompleted_returnsEmptyWithoutMutatingProfile() {
    jdbcClient.enqueueScalar(USER_ID.value().toString()).enqueueEmptyQuery();
    var repository = createRepository();
    var command =
        new ProfileUpdateCommand(
            Optional.of("Rowan Vale"),
            new OptionalTextMutation.Set("xe/xem/xyr"),
            new OptionalTextMutation.Set("Blackbox larp."));

    var result = repository.updateProfileForCompletedOnboarding(USER_ID, command, REPLAY_AT);

    assertThat(result).isEmpty();
    assertThat(txManager.beginCount()).isEqualTo(1);
    assertThat(txManager.commitCount()).isEqualTo(1);
    assertThat(txManager.rollbackCount()).isZero();
    var statements = jdbcClient.executedStatements();
    assertThat(statements).hasSize(2);
    assertThat(statements).allSatisfy(stmt -> assertThat(stmt.transactionActive()).isTrue());
    assertThat(statements.get(0).sql())
        .isEqualTo("SELECT set_config('tayt.current_user_id', ?, true)");
    assertThat(statements.get(0).positionalParams()).containsExactly(USER_ID.value().toString());
    assertThat(statements.get(1).sql())
        .contains("SELECT completed_at")
        .contains("FROM tayt_admin.user_onboarding_completions")
        .contains("WHERE user_id = :userId");
    assertThat(statements.get(1).namedParams()).containsEntry("userId", USER_ID.value());
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void updateProfileForCompletedOnboarding_alreadyCompletedWithMutations_updatesUnderRls() {
    jdbcClient
        .enqueueScalar(USER_ID.value().toString())
        .enqueueQueryRow(completedAtRow(COMPLETED_AT))
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueQueryRow(profileRow("Rowan Vale", "xe/xem/xyr", "Line 1\nLine 2", REPLAY_AT));
    var repository = createRepository();
    var command =
        new ProfileUpdateCommand(
            Optional.of("Rowan Vale"),
            new OptionalTextMutation.Set("xe/xem/xyr"),
            new OptionalTextMutation.Set("Line 1\r\nLine 2"));

    var result = repository.updateProfileForCompletedOnboarding(USER_ID, command, REPLAY_AT);

    assertThat(result)
        .contains(
            new OnboardingCompletionRecord(
                new UserProfileRecord(
                    USER_ID,
                    PUBLIC_USER_ID,
                    "Rowan Vale",
                    Optional.of("xe/xem/xyr"),
                    Optional.of("Line 1\nLine 2"),
                    REPLAY_AT),
                COMPLETED_AT));
    assertThat(txManager.beginCount()).isEqualTo(1);
    assertThat(txManager.commitCount()).isEqualTo(1);
    assertThat(txManager.rollbackCount()).isZero();
    assertCompletedMutationStatements();
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  private void assertCompletedMutationStatements() {
    var statements = jdbcClient.executedStatements();
    assertThat(statements).hasSize(6);
    assertThat(statements).allSatisfy(stmt -> assertThat(stmt.transactionActive()).isTrue());
    assertThat(statements.get(0).sql())
        .isEqualTo("SELECT set_config('tayt.current_user_id', ?, true)");
    assertThat(statements.get(1).sql())
        .contains("SELECT completed_at")
        .contains("FROM tayt_admin.user_onboarding_completions");
    assertThat(statements.get(2).sql())
        .contains("UPDATE tayt_user.user_profiles")
        .contains("SET display_name = :displayName, updated_at = :updatedAt");
    assertThat(statements.get(2).namedParams()).containsEntry("updatedAt", REPLAY_AT_UTC);
    assertThat(statements.get(3).sql())
        .contains("INSERT INTO tayt_user.user_profile_pronouns")
        .contains("ON CONFLICT (user_id) DO UPDATE");
    assertThat(statements.get(4).sql())
        .contains("INSERT INTO tayt_user.user_profile_backgrounds")
        .contains("ON CONFLICT (user_id) DO UPDATE");
    assertThat(statements.get(5).sql()).contains("FROM tayt_user.users u");
  }

  @Test
  void updateProfileForCompletedOnboarding_alreadyCompletedNoOp_rereadsWithoutProfileWrites() {
    jdbcClient
        .enqueueScalar(USER_ID.value().toString())
        .enqueueQueryRow(completedAtRow(COMPLETED_AT))
        .enqueueQueryRow(profileRow("Alice Vane", "she/her", null, COMPLETED_AT));
    var repository = createRepository();
    var noOp =
        new ProfileUpdateCommand(
            Optional.empty(),
            new OptionalTextMutation.Unchanged(),
            new OptionalTextMutation.Unchanged());

    var result = repository.updateProfileForCompletedOnboarding(USER_ID, noOp, REPLAY_AT);

    assertThat(result)
        .contains(
            new OnboardingCompletionRecord(
                new UserProfileRecord(
                    USER_ID,
                    PUBLIC_USER_ID,
                    "Alice Vane",
                    Optional.of("she/her"),
                    Optional.empty(),
                    COMPLETED_AT),
                COMPLETED_AT));
    var statements = jdbcClient.executedStatements();
    assertThat(statements).hasSize(3);
    assertThat(statements.get(1).sql())
        .contains("SELECT completed_at")
        .contains("FROM tayt_admin.user_onboarding_completions");
    assertThat(statements.get(2).sql()).contains("FROM tayt_user.users u");
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void updateProfileForCompletedOnboarding_alreadyCompletedMissingProfile_returnsEmpty() {
    jdbcClient
        .enqueueScalar(USER_ID.value().toString())
        .enqueueQueryRow(completedAtRow(COMPLETED_AT))
        .enqueueUpdate(0);
    var repository = createRepository();
    var command =
        new ProfileUpdateCommand(
            Optional.of("Ghost"),
            new OptionalTextMutation.Unchanged(),
            new OptionalTextMutation.Unchanged());

    var result = repository.updateProfileForCompletedOnboarding(USER_ID, command, REPLAY_AT);

    assertThat(result).isEmpty();
    assertThat(jdbcClient.executedStatements()).hasSize(3);
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void updateProfileForCompletedOnboarding_projectionWriteFailure_rollsBackRlsTransaction() {
    jdbcClient
        .enqueueScalar(USER_ID.value().toString())
        .enqueueQueryRow(completedAtRow(COMPLETED_AT))
        .enqueueUpdate(1)
        .enqueueFailure(new DataAccessResourceFailureException("pronouns write failed"));
    var repository = createRepository();
    var command =
        new ProfileUpdateCommand(
            Optional.of("Alice Vane"),
            new OptionalTextMutation.Set("she/they"),
            new OptionalTextMutation.Unchanged());

    assertThatThrownBy(
            () -> repository.updateProfileForCompletedOnboarding(USER_ID, command, REPLAY_AT))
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
