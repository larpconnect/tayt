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
import org.springframework.dao.DuplicateKeyException;
import org.springframework.transaction.support.TransactionTemplate;

final class AdminAuthRepositoryTest {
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
  private static final String CALLBACK_URI = "http://localhost:8080/api/auth/callback/google";
  private static final Instant CREATED_AT = Instant.parse("2026-12-25T15:00:00Z");
  private static final Instant EXPIRES_AT = Instant.parse("2026-12-25T15:10:00Z");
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
  void resolveEnabledProviderForIssuer_unavailableMatchUnboundOrMismatch_returnsExpected() {
    jdbcClient
        .enqueueEmptyQuery()
        .enqueueQueryRow(googleProviderRow())
        .enqueueQueryRow(googleProviderRow())
        .enqueueUpdate(1)
        .enqueueQueryRow(googleProviderRow())
        .enqueueUpdate(0)
        .enqueueQueryRow(googleProviderRow());
    var repository = createRepository(fixedUuidGenerator());

    assertThat(repository.resolveEnabledProviderForIssuer("unknown", "http://oidc-stub:8080"))
        .isEqualTo(new OauthProviderResolution.Unavailable());
    assertThat(repository.resolveEnabledProviderForIssuer("google", "https://accounts.google.com"))
        .isEqualTo(
            new OauthProviderResolution.Resolved(
                new OauthProviderRecord(
                    GOOGLE_PROVIDER_ID, "google", "https://accounts.google.com", "Google", true)));
    assertThat(repository.resolveEnabledProviderForIssuer("google", "  http://oidc-stub:8080  "))
        .isEqualTo(
            new OauthProviderResolution.Resolved(
                new OauthProviderRecord(
                    GOOGLE_PROVIDER_ID, "google", "http://oidc-stub:8080", "Google", true)));
    assertThat(repository.resolveEnabledProviderForIssuer("google", "https://evil.example"))
        .isEqualTo(
            new OauthProviderResolution.IssuerMismatch(
                "https://accounts.google.com", "https://evil.example"));

    var unboundUpdate = jdbcClient.executedStatements().get(3);
    assertThat(unboundUpdate.sql())
        .contains("NOT EXISTS")
        .contains("tayt_admin.oauth_identities")
        .contains("tayt_admin.oauth_authorization_requests");
    assertThat(txManager.commitCount()).isEqualTo(4);
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void resolveEnabledProviderForIssuer_updateMissRereadEmpty_returnsUnavailable() {
    jdbcClient.enqueueQueryRow(googleProviderRow()).enqueueUpdate(0).enqueueEmptyQuery();
    var repository = createRepository(fixedUuidGenerator());

    var resolution = repository.resolveEnabledProviderForIssuer("google", "http://oidc-stub:8080");

    assertThat(resolution).isEqualTo(new OauthProviderResolution.Unavailable());
    assertThat(jdbcClient.executedStatements()).hasSize(3);
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void resolveEnabledProviderForIssuer_updateMissRereadMatchingIssuer_returnsResolved() {
    jdbcClient
        .enqueueQueryRow(googleProviderRow())
        .enqueueUpdate(0)
        .enqueueQueryRow(googleProviderRow("http://oidc-stub:8080"));
    var repository = createRepository(fixedUuidGenerator());

    var resolution = repository.resolveEnabledProviderForIssuer("google", "http://oidc-stub:8080");

    assertThat(resolution)
        .isEqualTo(
            new OauthProviderResolution.Resolved(
                new OauthProviderRecord(
                    GOOGLE_PROVIDER_ID, "google", "http://oidc-stub:8080", "Google", true)));
    assertThat(jdbcClient.executedStatements()).hasSize(3);
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void resolveEnabledProviderForIssuer_updateMissRereadDifferentIssuer_returnsIssuerMismatch() {
    jdbcClient
        .enqueueQueryRow(googleProviderRow())
        .enqueueUpdate(0)
        .enqueueQueryRow(googleProviderRow("https://concurrent-winner.example"));
    var repository = createRepository(fixedUuidGenerator());

    var resolution = repository.resolveEnabledProviderForIssuer("google", "http://oidc-stub:8080");

    assertThat(resolution)
        .isEqualTo(
            new OauthProviderResolution.IssuerMismatch(
                "https://concurrent-winner.example", "http://oidc-stub:8080"));
    assertThat(jdbcClient.executedStatements()).hasSize(3);
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void authorizationRequestLifecycle_saveAndConsume_insertsWithoutPruneAndDeletesAtomically() {
    jdbcClient.enqueueUpdate(1).enqueueQueryRow(sampleAuthRequestRow()).enqueueEmptyQuery();
    var repository = createRepository(fixedUuidGenerator());

    repository.saveAuthorizationRequest(
        stateHash(),
        browserBindingHash(),
        GOOGLE_PROVIDER_ID,
        " nonce-1 ",
        " verifier-1 ",
        " " + CALLBACK_URI + " ",
        CREATED_AT,
        EXPIRES_AT);
    var consumed =
        repository.consumeAuthorizationRequest(
            stateHash(), browserBindingHash(), CREATED_AT.plusSeconds(30));
    var replayed =
        repository.consumeAuthorizationRequest(
            stateHash(), browserBindingHash(), CREATED_AT.plusSeconds(31));

    assertThat(consumed)
        .contains(
            new OauthAuthorizationRequestRecord(
                GOOGLE_PROVIDER_ID, "nonce-1", "verifier-1", CALLBACK_URI, EXPIRES_AT));
    assertThat(replayed).isEmpty();
    var statements = jdbcClient.executedStatements();
    assertThat(statements).hasSize(3);
    assertThat(statements.get(0).sql())
        .contains("INSERT INTO tayt_admin.oauth_authorization_requests")
        .doesNotContain("DELETE");
    assertThat(statements.get(1).sql()).contains("RETURNING provider_id, nonce");
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void pruneExpiredMethods_validAndInvalidBatchSizes_usesSkipLockedBatchOrThrows() {
    jdbcClient.enqueueUpdate(7).enqueueUpdate(12);
    var repository = createRepository(fixedUuidGenerator());

    assertThat(repository.pruneExpiredAuthorizationRequests(CREATED_AT, 500)).isEqualTo(7);
    assertThat(repository.pruneExpiredSessions(CREATED_AT, 250)).isEqualTo(12);
    assertThatThrownBy(() -> repository.pruneExpiredAuthorizationRequests(CREATED_AT, 0))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(() -> repository.pruneExpiredSessions(CREATED_AT, -1))
        .isInstanceOf(IllegalArgumentException.class);

    var statements = jdbcClient.executedStatements();
    assertThat(statements).hasSize(2);
    assertThat(statements.get(0).sql())
        .contains("DELETE FROM tayt_admin.oauth_authorization_requests")
        .contains("WHERE state_hash IN")
        .contains("LIMIT :batchSize")
        .contains("FOR UPDATE SKIP LOCKED")
        .doesNotContain("ctid");
    assertThat(statements.get(0).namedParams()).containsEntry("batchSize", 500);
    assertThat(statements.get(1).sql())
        .contains("DELETE FROM tayt_admin.user_sessions")
        .contains("WHERE token_hash IN")
        .contains("LIMIT :batchSize")
        .contains("FOR UPDATE SKIP LOCKED")
        .doesNotContain("ctid");
    assertThat(statements.get(1).namedParams()).containsEntry("batchSize", 250);
  }

  @Test
  void authorizationRequestOperations_invalidBrowserBindingHash_rejectsBeforeTransaction() {
    var repository = createRepository(fixedUuidGenerator());

    assertThatThrownBy(() ->
            repository.saveAuthorizationRequest(
                stateHash(),
                new byte[16],
                GOOGLE_PROVIDER_ID,
                "nonce-1",
                "verifier-1",
                CALLBACK_URI,
                CREATED_AT,
                EXPIRES_AT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("browserBindingHash");
    assertThatThrownBy(
            () -> repository.consumeAuthorizationRequest(stateHash(), new byte[31], CREATED_AT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("browserBindingHash");
    assertThat(txManager.beginCount()).isZero();
  }

  @Test
  void provisionOrResolve_returningUser_createsSessionAndFactorsAtomically() {
    jdbcClient
        .enqueueQueryRow(identityIdsRow(EXISTING_USER_ID.value(), EXISTING_PUBLIC_USER_ID.value()))
        .enqueueUpdate(1)
        .enqueueUpdate(1);
    var repository = createRepository(fixedUuidGenerator());

    var outcome = repository.provisionOrResolveOidcUserAndCreateSession(sampleProvisionRequest());

    assertThat(outcome)
        .isEqualTo(
            new OidcProvisionOutcome.Provisioned(EXISTING_USER_ID, EXISTING_PUBLIC_USER_ID, false));
    var statements = jdbcClient.executedStatements();
    assertThat(statements).hasSize(3);
    assertThat(statements.get(0).sql())
        .contains("FROM tayt_admin.oauth_identities")
        .contains("JOIN tayt_user.users");
    assertSessionInsert(statements.get(1), EXISTING_USER_ID);
    assertSessionFactorInsert(statements.get(2), AUTH_CODE_FACTOR);
    assertThat(txManager.commitCount()).isEqualTo(1);
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void provisionOrResolve_existingEmailWithUnseenSubject_returnsEmailAlreadyRegistered() {
    jdbcClient.enqueueEmptyQuery().enqueueScalar(1);
    var repository = createRepository(fixedUuidGenerator());

    var outcome = repository.provisionOrResolveOidcUserAndCreateSession(sampleProvisionRequest());

    assertThat(outcome).isEqualTo(new OidcProvisionOutcome.EmailAlreadyRegistered());
    var statements = jdbcClient.executedStatements();
    assertThat(statements).hasSize(2);
    assertThat(statements.get(0).sql()).contains("FROM tayt_admin.oauth_identities");
    assertThat(statements.get(1).sql()).contains("FROM tayt_user.user_emails");
    assertThat(statements.get(1).namedParams()).containsEntry("email", "ada@example.com");
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void provisionOrResolve_brandNewUser_insertsAllEightTablesAtomically() {
    jdbcClient.enqueueEmptyQuery().enqueueEmptyQuery();
    for (int i = 0; i < 8; i++) {
      jdbcClient.enqueueUpdate(1);
    }
    var repository = createRepository(newUserUuidGenerator());

    var outcome = repository.provisionOrResolveOidcUserAndCreateSession(sampleProvisionRequest());

    assertThat(outcome)
        .isEqualTo(new OidcProvisionOutcome.Provisioned(NEW_USER_ID, NEW_PUBLIC_USER_ID, false));
    var statements = jdbcClient.executedStatements();
    assertThat(statements).hasSize(10);
    assertThat(statements.get(2).sql()).contains("INSERT INTO tayt_user.users");
    assertThat(statements.get(7).sql()).contains("INSERT INTO tayt_admin.oauth_identities");
    assertSessionInsert(statements.get(8), NEW_USER_ID);
    assertSessionFactorInsert(statements.get(9), AUTH_CODE_FACTOR);
    assertThat(statements).allSatisfy(stmt -> assertThat(stmt.transactionActive()).isTrue());
    assertThat(txManager.commitCount()).isEqualTo(1);
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void provisionOrResolve_duplicateKeyRace_rollsBackAndRetriesOnce() {
    jdbcClient
        .enqueueEmptyQuery()
        .enqueueEmptyQuery()
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueFailure(new DuplicateKeyException("concurrent email insert"))
        .enqueueQueryRow(identityIdsRow(EXISTING_USER_ID.value(), EXISTING_PUBLIC_USER_ID.value()))
        .enqueueUpdate(1)
        .enqueueUpdate(1);
    var repository = createRepository(newUserUuidGenerator());

    var outcome = repository.provisionOrResolveOidcUserAndCreateSession(sampleProvisionRequest());

    assertThat(outcome)
        .isEqualTo(
            new OidcProvisionOutcome.Provisioned(EXISTING_USER_ID, EXISTING_PUBLIC_USER_ID, false));
    assertThat(txManager.beginCount()).isEqualTo(2);
    assertThat(txManager.rollbackCount()).isEqualTo(1);
    assertThat(txManager.commitCount()).isEqualTo(1);
    assertSessionInsert(jdbcClient.executedStatements().get(6), EXISTING_USER_ID);
    assertSessionFactorInsert(jdbcClient.executedStatements().get(7), AUTH_CODE_FACTOR);
  }

  @Test
  void provisionOrResolve_secondDuplicateKeyAndNonDuplicate_propagateProperly() {
    jdbcClient
        .enqueueEmptyQuery()
        .enqueueEmptyQuery()
        .enqueueFailure(new DuplicateKeyException("first race"))
        .enqueueQueryRow(identityIdsRow(EXISTING_USER_ID.value(), EXISTING_PUBLIC_USER_ID.value()))
        .enqueueFailure(new DuplicateKeyException("second conflict"))
        .enqueueEmptyQuery()
        .enqueueEmptyQuery()
        .enqueueFailure(new DataIntegrityViolationException("check constraint violation"));
    var repository = createRepository(newUserUuidGenerator());
    var secondRepository = createRepository(newUserUuidGenerator());

    assertThatThrownBy(
            () -> repository.provisionOrResolveOidcUserAndCreateSession(sampleProvisionRequest()))
        .isInstanceOf(DuplicateKeyException.class)
        .hasMessage("second conflict");
    assertThatThrownBy(() ->
            secondRepository.provisionOrResolveOidcUserAndCreateSession(sampleProvisionRequest()))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessage("check constraint violation");
  }

  @Test
  void deleteSession_presentAndAbsent_returnsTrueOrFalse() {
    jdbcClient.enqueueUpdate(1).enqueueUpdate(0);
    var repository = createRepository(fixedUuidGenerator());

    assertThat(repository.deleteSession(sessionHash())).isTrue();
    assertThat(repository.deleteSession(sessionHash())).isFalse();
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  private static void assertSessionInsert(
      RecordingJdbcClient.ExecutedStatement insertStmt, UserId expectedUserId) {
    assertThat(insertStmt.sql()).contains("INSERT INTO tayt_admin.user_sessions");
    assertThat(insertStmt.namedParams())
        .containsEntry("userId", expectedUserId.value())
        .containsEntry("createdAt", CREATED_AT_UTC)
        .containsEntry("expiresAt", OffsetDateTime.ofInstant(SESSION_EXPIRES_AT, ZoneOffset.UTC));
    assertThat((byte[]) insertStmt.namedParams().get("tokenHash")).isEqualTo(sessionHash());
  }

  private static void assertSessionFactorInsert(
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

  private static byte[] stateHash() {
    return TokenDigests.sha256("opaque-state-token");
  }

  private static byte[] browserBindingHash() {
    return TokenDigests.sha256("opaque-browser-binding-cookie");
  }

  private static byte[] sessionHash() {
    return TokenDigests.sha256("opaque-session-token");
  }

  private static ResultSet googleProviderRow() {
    return googleProviderRow("https://accounts.google.com");
  }

  private static ResultSet googleProviderRow(String issuerUri) {
    return StubResultSets.fromMap(
        ImmutableMap.of(
            "id",
            GOOGLE_PROVIDER_ID.value(),
            "provider_key",
            "google",
            "issuer_uri",
            issuerUri,
            "display_name",
            "Google",
            "enabled",
            true));
  }

  private static ResultSet sampleAuthRequestRow() {
    return StubResultSets.fromMap(
        ImmutableMap.of(
            "provider_id",
            GOOGLE_PROVIDER_ID.value(),
            "nonce",
            "nonce-1",
            "pkce_code_verifier",
            "verifier-1",
            "redirect_uri",
            CALLBACK_URI,
            "expires_at",
            OffsetDateTime.ofInstant(EXPIRES_AT, ZoneOffset.UTC)));
  }

  private static ResultSet identityIdsRow(UUID userId, UUID publicId) {
    return StubResultSets.fromMap(ImmutableMap.of("user_id", userId, "public_id", publicId));
  }

  private static UuidGenerator newUserUuidGenerator() {
    return new QueuedUuidGenerator(
        List.of(NEW_USER_ID.value(), NEW_EMAIL_ID.value(), NEW_IDENTITY_ID.value()),
        List.of(NEW_PUBLIC_USER_ID.value()));
  }

  private static UuidGenerator fixedUuidGenerator(UUID... v7Ids) {
    return new QueuedUuidGenerator(List.of(v7Ids), List.of());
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
