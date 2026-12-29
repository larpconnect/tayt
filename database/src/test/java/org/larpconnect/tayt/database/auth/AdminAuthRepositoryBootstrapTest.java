package org.larpconnect.tayt.database.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableMap;
import java.sql.ResultSet;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.larpconnect.tayt.common.crypto.TokenDigests;
import org.larpconnect.tayt.common.id.EntityId;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.UserId;
import org.larpconnect.tayt.common.id.UuidGenerator;
import org.larpconnect.tayt.database.tx.AdminTransactionRunner;
import org.larpconnect.tayt.database.tx.RecordingJdbcClient;
import org.larpconnect.tayt.database.tx.RecordingTransactionManager;
import org.larpconnect.tayt.database.tx.StubResultSets;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.support.TransactionTemplate;

final class AdminAuthRepositoryBootstrapTest {
  private static final EntityId GOOGLE_PROVIDER_ID =
      EntityId.parse("01a2aa7f-5000-7000-8000-000000000001");
  private static final UserId EXISTING_USER_ID =
      UserId.parse("01960b6a-7e20-7c10-8000-000000000010");
  private static final PublicUserId EXISTING_PUBLIC_USER_ID =
      PublicUserId.parse("550e8400-e29b-41d4-a716-446655440010");
  private static final UserId NEW_USER_ID = UserId.parse("01960b6a-7e20-7c10-8000-000000000011");
  private static final PublicUserId NEW_PUBLIC_USER_ID =
      PublicUserId.parse("550e8400-e29b-41d4-a716-446655440000");
  private static final EntityId NEW_EMAIL_ID =
      EntityId.parse("01960b6a-7e20-7c10-8000-000000000012");
  private static final EntityId NEW_IDENTITY_ID =
      EntityId.parse("01960b6a-7e20-7c10-8000-000000000013");
  private static final Instant CREATED_AT = Instant.parse("2026-12-25T15:00:00Z");
  private static final Instant SESSION_EXPIRES_AT = Instant.parse("2027-01-01T15:00:00Z");
  private static final OffsetDateTime CREATED_AT_UTC =
      OffsetDateTime.ofInstant(CREATED_AT, ZoneOffset.UTC);
  private static final SessionFactorGrant AUTH_CODE_FACTOR =
      new SessionFactorGrant("FACTOR_AUTHORIZATION_CODE", CREATED_AT);

  private RecordingTransactionManager txManager = new RecordingTransactionManager();
  private RecordingJdbcClient jdbcClient = new RecordingJdbcClient(txManager);

  @BeforeEach
  void setUp() {
    txManager = new RecordingTransactionManager();
    jdbcClient = new RecordingJdbcClient(txManager);
  }

  @Test
  void provisionOrResolve_newUserWithBootstrapAdminRequested_grantsInstanceAdminAtomicallyInTx2() {
    jdbcClient.enqueueEmptyQuery().enqueueEmptyQuery();
    for (int i = 0; i < 9; i++) {
      jdbcClient.enqueueUpdate(1);
    }
    var repository = createRepository(newUserUuidGenerator());

    var outcome =
        repository.provisionOrResolveOidcUserAndCreateSession(
            bootstrapProvisionRequest("  Founder@Example.ORG  ", true));

    assertThat(outcome)
        .isEqualTo(new OidcProvisionOutcome.Provisioned(NEW_USER_ID, NEW_PUBLIC_USER_ID, true));
    var statements = jdbcClient.executedStatements();
    assertThat(statements).hasSize(11);
    assertThat(statements).allSatisfy(stmt -> assertThat(stmt.transactionActive()).isTrue());
    assertVerifiedEmailAdminGrantStatement(statements.get(10), NEW_USER_ID, "founder@example.org");
    assertThat(txManager.beginCount()).isEqualTo(1);
    assertThat(txManager.commitCount()).isEqualTo(1);
    assertThat(txManager.rollbackCount()).isZero();
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void provisionOrResolve_returningUserVerifiedEmailMatchAndMismatch_reportsGrantAccurately() {
    jdbcClient
        .enqueueQueryRow(identityIdsRow(EXISTING_USER_ID.value(), EXISTING_PUBLIC_USER_ID.value()))
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueQueryRow(identityIdsRow(EXISTING_USER_ID.value(), EXISTING_PUBLIC_USER_ID.value()))
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(0);
    var repository = createRepository(emptyUuidGenerator());

    var matched =
        repository.provisionOrResolveOidcUserAndCreateSession(
            bootstrapProvisionRequest("ops@example.org", true));
    var mismatchedOrUnverified =
        repository.provisionOrResolveOidcUserAndCreateSession(
            bootstrapProvisionRequest("transient-claim@example.org", true));

    assertThat(matched)
        .isEqualTo(
            new OidcProvisionOutcome.Provisioned(EXISTING_USER_ID, EXISTING_PUBLIC_USER_ID, true));
    assertThat(mismatchedOrUnverified)
        .isEqualTo(
            new OidcProvisionOutcome.Provisioned(EXISTING_USER_ID, EXISTING_PUBLIC_USER_ID, false));
    var statements = jdbcClient.executedStatements();
    assertThat(statements).hasSize(8);
    assertVerifiedEmailAdminGrantStatement(statements.get(3), EXISTING_USER_ID, "ops@example.org");
    assertVerifiedEmailAdminGrantStatement(
        statements.get(7), EXISTING_USER_ID, "transient-claim@example.org");
    assertThat(txManager.commitCount()).isEqualTo(2);
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void provisionOrResolve_bootstrapAdminGrantFailure_rollsBackSessionAndUserAtomically() {
    jdbcClient
        .enqueueQueryRow(identityIdsRow(EXISTING_USER_ID.value(), EXISTING_PUBLIC_USER_ID.value()))
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueFailure(new DataAccessResourceFailureException("admin grant failed"));
    var repository = createRepository(emptyUuidGenerator());

    assertThatThrownBy(() ->
            repository.provisionOrResolveOidcUserAndCreateSession(
                bootstrapProvisionRequest("ops@example.org", true)))
        .isInstanceOf(DataAccessResourceFailureException.class)
        .hasMessage("admin grant failed");
    assertThat(txManager.beginCount()).isEqualTo(1);
    assertThat(txManager.commitCount()).isZero();
    assertThat(txManager.rollbackCount()).isEqualTo(1);
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  private static void assertVerifiedEmailAdminGrantStatement(
      RecordingJdbcClient.ExecutedStatement statement,
      UserId expectedUserId,
      String expectedEmail) {
    assertThat(statement.sql())
        .contains("INSERT INTO tayt_admin.instance_admins (user_id, granted_at)")
        .contains("SELECT e.user_id, :grantedAt")
        .contains("FROM tayt_user.user_emails e")
        .contains("JOIN tayt_user.user_email_verifications v ON v.user_email_id = e.id")
        .contains("WHERE e.user_id = :userId")
        .contains("AND e.email = :email")
        .contains("ON CONFLICT (user_id) DO NOTHING");
    assertThat(statement.namedParams())
        .containsEntry("userId", expectedUserId.value())
        .containsEntry("email", expectedEmail)
        .containsEntry("grantedAt", CREATED_AT_UTC);
  }

  private AdminAuthRepository createRepository(UuidGenerator uuidGenerator) {
    var txRunner = AdminTransactionRunner.create(new TransactionTemplate(txManager));
    return AdminAuthRepository.create(jdbcClient, txRunner, uuidGenerator);
  }

  private static OidcProvisionRequest bootstrapProvisionRequest(
      String email, boolean grantInstanceAdminIfVerifiedEmailMatches) {
    return OidcProvisionRequest.create(
        GOOGLE_PROVIDER_ID,
        "google-sub-123",
        email,
        "Ada Lovelace",
        TokenDigests.sha256("opaque-session-token"),
        CREATED_AT,
        SESSION_EXPIRES_AT,
        ImmutableList.of(AUTH_CODE_FACTOR),
        grantInstanceAdminIfVerifiedEmailMatches);
  }

  private static ResultSet identityIdsRow(UUID userId, UUID publicId) {
    return StubResultSets.fromMap(ImmutableMap.of("user_id", userId, "public_id", publicId));
  }

  private static UuidGenerator newUserUuidGenerator() {
    return new QueuedUuidGenerator(
        List.of(NEW_USER_ID.value(), NEW_EMAIL_ID.value(), NEW_IDENTITY_ID.value()),
        List.of(NEW_PUBLIC_USER_ID.value()));
  }

  private static UuidGenerator emptyUuidGenerator() {
    return new QueuedUuidGenerator(List.of(), List.of());
  }

  private static final class QueuedUuidGenerator implements UuidGenerator {
    private final Deque<UUID> v7Queue;
    private final Deque<UUID> v4Queue;

    private QueuedUuidGenerator(List<UUID> v7Ids, List<UUID> v4Ids) {
      this.v7Queue = new ArrayDeque<>(v7Ids);
      this.v4Queue = new ArrayDeque<>(v4Ids);
    }

    @Override
    public UUID nextV7() {
      return v7Queue.removeFirst();
    }

    @Override
    public UUID nextV4() {
      return v4Queue.removeFirst();
    }
  }
}
