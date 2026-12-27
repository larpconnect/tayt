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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.transaction.support.TransactionTemplate;

final class AdminAuthRepositorySessionFactorsTest {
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
  void provisionOrResolve_factorInsertFailure_rollsBackEntireRegistrationTransaction() {
    jdbcClient.enqueueEmptyQuery().enqueueEmptyQuery();
    for (int i = 0; i < 7; i++) {
      jdbcClient.enqueueUpdate(1);
    }
    jdbcClient.enqueueFailure(new DataIntegrityViolationException("factor check failed"));
    var repository = createRepository(newUserUuidGenerator());

    assertThatThrownBy(
            () -> repository.provisionOrResolveOidcUserAndCreateSession(sampleProvisionRequest()))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessage("factor check failed");
    assertThat(txManager.beginCount()).isEqualTo(1);
    assertThat(txManager.rollbackCount()).isEqualTo(1);
    assertThat(txManager.commitCount()).isZero();
  }

  @Test
  void createSession_validAndFailingFactorInsert_commitsOrRollsBackAtomically() {
    var passkeyFactor = new SessionFactorGrant("FACTOR_WEBAUTHN", CREATED_AT.plusSeconds(10));
    jdbcClient
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueFailure(new DataIntegrityViolationException("factor insert failed"));
    var repository = createRepository(emptyUuidGenerator());

    repository.createSession(
        sessionHash(),
        EXISTING_USER_ID,
        CREATED_AT,
        SESSION_EXPIRES_AT,
        ImmutableList.of(AUTH_CODE_FACTOR, passkeyFactor));

    assertThat(txManager.commitCount()).isEqualTo(1);
    var statements = jdbcClient.executedStatements();
    assertThat(statements).hasSize(3);
    assertThat(statements.get(0).sql()).contains("INSERT INTO tayt_admin.user_sessions");
    assertFactorInsert(statements.get(1), AUTH_CODE_FACTOR);
    assertFactorInsert(statements.get(2), passkeyFactor);

    assertThatThrownBy(() ->
            repository.createSession(
                sessionHash(),
                EXISTING_USER_ID,
                CREATED_AT,
                SESSION_EXPIRES_AT,
                ImmutableList.of(AUTH_CODE_FACTOR)))
        .isInstanceOf(DataIntegrityViolationException.class);
    assertThat(txManager.rollbackCount()).isEqualTo(1);
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void createSession_invalidInputs_rejectsBeforeOpeningTransaction() {
    var repository = createRepository(emptyUuidGenerator());

    assertThatThrownBy(() ->
            repository.createSession(
                new byte[16],
                EXISTING_USER_ID,
                CREATED_AT,
                SESSION_EXPIRES_AT,
                ImmutableList.of(AUTH_CODE_FACTOR)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("tokenHash");
    assertThatThrownBy(() ->
            repository.createSession(
                sessionHash(),
                EXISTING_USER_ID,
                CREATED_AT,
                CREATED_AT,
                ImmutableList.of(AUTH_CODE_FACTOR)))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("strictly after");
    assertThatThrownBy(() ->
            repository.createSession(
                sessionHash(),
                EXISTING_USER_ID,
                CREATED_AT,
                SESSION_EXPIRES_AT,
                ImmutableList.of(
                    AUTH_CODE_FACTOR,
                    new SessionFactorGrant(
                        "FACTOR_AUTHORIZATION_CODE", CREATED_AT.plusSeconds(5)))))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("duplicate");
    assertThat(txManager.beginCount()).isZero();
  }

  @Test
  void findActiveSession_withAndWithoutFactors_returnsPublicIdFactorsOrEmpty() {
    var passkeyFactor = new SessionFactorGrant("FACTOR_WEBAUTHN", CREATED_AT.plusSeconds(30));
    jdbcClient
        .enqueueQueryRows(
            List.of(
                joinedSessionRow(
                    EXISTING_USER_ID.value(),
                    EXISTING_PUBLIC_USER_ID.value(),
                    AUTH_CODE_FACTOR.factor(),
                    AUTH_CODE_FACTOR.issuedAt()),
                joinedSessionRow(
                    EXISTING_USER_ID.value(),
                    EXISTING_PUBLIC_USER_ID.value(),
                    passkeyFactor.factor(),
                    passkeyFactor.issuedAt())))
        .enqueueQueryRow(sessionRow(EXISTING_USER_ID.value(), EXISTING_PUBLIC_USER_ID.value()))
        .enqueueEmptyQuery();
    var repository = createRepository(emptyUuidGenerator());

    assertThat(repository.findActiveSession(sessionHash(), CREATED_AT.plusSeconds(60)))
        .contains(
            new UserSessionRecord(
                EXISTING_USER_ID,
                EXISTING_PUBLIC_USER_ID,
                CREATED_AT,
                SESSION_EXPIRES_AT,
                ImmutableList.of(AUTH_CODE_FACTOR, passkeyFactor)));
    assertThat(repository.findActiveSession(sessionHash(), CREATED_AT.plusSeconds(61)))
        .contains(
            new UserSessionRecord(
                EXISTING_USER_ID,
                EXISTING_PUBLIC_USER_ID,
                CREATED_AT,
                SESSION_EXPIRES_AT,
                ImmutableList.of()));
    assertThat(repository.findActiveSession(sessionHash(), SESSION_EXPIRES_AT.plusSeconds(1)))
        .isEmpty();

    var statements = jdbcClient.executedStatements();
    assertThat(statements).hasSize(3);
    assertThat(statements.get(0).sql())
        .contains("FROM tayt_admin.user_sessions")
        .contains("JOIN tayt_user.users")
        .contains("LEFT JOIN tayt_admin.user_session_factors");
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  private static void assertFactorInsert(
      RecordingJdbcClient.ExecutedStatement insertStmt, SessionFactorGrant expectedFactor) {
    assertThat(insertStmt.sql()).contains("INSERT INTO tayt_admin.user_session_factors");
    assertThat(insertStmt.namedParams())
        .containsEntry("factor", expectedFactor.factor())
        .containsEntry(
            "issuedAt", OffsetDateTime.ofInstant(expectedFactor.issuedAt(), ZoneOffset.UTC));
    assertThat((byte[]) insertStmt.namedParams().get("tokenHash")).isEqualTo(sessionHash());
  }

  private AdminAuthRepository createRepository(UuidGenerator uuidGenerator) {
    var txRunner = AdminTransactionRunner.create(new TransactionTemplate(txManager));
    return AdminAuthRepository.create(jdbcClient, txRunner, uuidGenerator);
  }

  private static OidcProvisionRequest sampleProvisionRequest() {
    return OidcProvisionRequest.create(
        GOOGLE_PROVIDER_ID,
        "google-sub-123",
        "Ada@Example.com",
        "Ada Lovelace",
        sessionHash(),
        CREATED_AT,
        SESSION_EXPIRES_AT,
        ImmutableList.of(AUTH_CODE_FACTOR));
  }

  private static byte[] sessionHash() {
    return TokenDigests.sha256("opaque-session-token");
  }

  private static ResultSet sessionRow(UUID userId, UUID publicId) {
    return StubResultSets.fromMap(
        ImmutableMap.of(
            "user_id",
            userId,
            "public_id",
            publicId,
            "created_at",
            OffsetDateTime.ofInstant(CREATED_AT, ZoneOffset.UTC),
            "expires_at",
            OffsetDateTime.ofInstant(SESSION_EXPIRES_AT, ZoneOffset.UTC)));
  }

  private static ResultSet joinedSessionRow(
      UUID userId, UUID publicId, String factor, Instant issuedAt) {
    return StubResultSets.fromMap(
        ImmutableMap.of(
            "user_id",
            userId,
            "public_id",
            publicId,
            "created_at",
            OffsetDateTime.ofInstant(CREATED_AT, ZoneOffset.UTC),
            "expires_at",
            OffsetDateTime.ofInstant(SESSION_EXPIRES_AT, ZoneOffset.UTC),
            "factor",
            factor,
            "issued_at",
            OffsetDateTime.ofInstant(issuedAt, ZoneOffset.UTC)));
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
