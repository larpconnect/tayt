package org.larpconnect.tayt.database.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
  private static final byte[] STATE_HASH = TokenDigests.sha256("opaque-state-token");
  private static final byte[] BROWSER_BINDING_HASH =
      TokenDigests.sha256("opaque-browser-binding-cookie");
  private static final byte[] SESSION_HASH = TokenDigests.sha256("opaque-session-token");

  private RecordingTransactionManager txManager = new RecordingTransactionManager();
  private RecordingJdbcClient jdbcClient = new RecordingJdbcClient(txManager);

  @BeforeEach
  void setUp() {
    txManager = new RecordingTransactionManager();
    jdbcClient = new RecordingJdbcClient(txManager);
  }

  @Test
  void findEnabledProviderByKey_returnsMappedRecordOrEmptyInsideAdminTransaction() {
    jdbcClient.enqueueQueryRow(googleProviderRow()).enqueueEmptyQuery();
    var repository = createRepository(fixedUuidGenerator());

    var found = repository.findEnabledProviderByKey("  Google ");
    var missing = repository.findEnabledProviderByKey("discord");

    assertThat(found)
        .contains(
            new OauthProviderRecord(
                GOOGLE_PROVIDER_ID, "google", "https://accounts.google.com", "Google", true));
    assertThat(missing).isEmpty();
    assertThat(txManager.commitCount()).isEqualTo(2);
    assertThat(jdbcClient.executedStatements())
        .allSatisfy(stmt -> {
          assertThat(stmt.transactionActive()).isTrue();
          assertThat(stmt.sql()).contains("tayt_admin.oauth_providers");
        });
    assertThat(jdbcClient.executedStatements().getFirst().namedParams())
        .containsEntry("providerKey", "google");
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void syncProviderIssuerUri_handlesAbsentUnchangedAndChangedIssuerUris() {
    jdbcClient
        .enqueueEmptyQuery()
        .enqueueQueryRow(googleProviderRow())
        .enqueueQueryRow(googleProviderRow())
        .enqueueUpdate(1);
    var repository = createRepository(fixedUuidGenerator());

    assertThat(repository.syncProviderIssuerUri("unknown", "http://oidc-stub:8080")).isEmpty();
    assertThat(repository.syncProviderIssuerUri("google", "https://accounts.google.com"))
        .contains(
            new OauthProviderRecord(
                GOOGLE_PROVIDER_ID, "google", "https://accounts.google.com", "Google", true));
    assertThat(repository.syncProviderIssuerUri("google", "  http://oidc-stub:8080  "))
        .contains(
            new OauthProviderRecord(
                GOOGLE_PROVIDER_ID, "google", "http://oidc-stub:8080", "Google", true));

    assertThat(txManager.commitCount()).isEqualTo(3);
    assertThat(jdbcClient.executedStatements()).hasSize(4);
    var updateStmt = jdbcClient.executedStatements().get(3);
    assertThat(updateStmt.sql()).contains("UPDATE tayt_admin.oauth_providers");
    assertThat(updateStmt.namedParams())
        .containsEntry("id", GOOGLE_PROVIDER_ID.value())
        .containsEntry("issuerUri", "http://oidc-stub:8080");
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void saveAndConsumeAuthorizationRequest_prunesInsertsAndAtomicallyDeletesWithBrowserBinding() {
    jdbcClient
        .enqueueUpdate(2)
        .enqueueUpdate(1)
        .enqueueQueryRow(sampleAuthRequestRow())
        .enqueueEmptyQuery();
    var repository = createRepository(fixedUuidGenerator());

    repository.saveAuthorizationRequest(
        STATE_HASH,
        BROWSER_BINDING_HASH,
        GOOGLE_PROVIDER_ID,
        " nonce-1 ",
        " verifier-1 ",
        " " + CALLBACK_URI + " ",
        CREATED_AT,
        EXPIRES_AT);
    var consumed =
        repository.consumeAuthorizationRequest(
            STATE_HASH, BROWSER_BINDING_HASH, CREATED_AT.plusSeconds(30));
    var replayed =
        repository.consumeAuthorizationRequest(
            STATE_HASH, BROWSER_BINDING_HASH, CREATED_AT.plusSeconds(31));

    assertThat(consumed)
        .contains(
            new OauthAuthorizationRequestRecord(
                GOOGLE_PROVIDER_ID, "nonce-1", "verifier-1", CALLBACK_URI, EXPIRES_AT));
    assertThat(replayed).isEmpty();
    assertThat(txManager.commitCount()).isEqualTo(3);
    assertAuthRequestStatements(jdbcClient.executedStatements());
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void authorizationRequestOperations_rejectInvalidBrowserBindingHashBeforeTransaction() {
    var repository = createRepository(fixedUuidGenerator());

    assertThatThrownBy(() ->
            repository.saveAuthorizationRequest(
                STATE_HASH,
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
            () -> repository.consumeAuthorizationRequest(STATE_HASH, new byte[31], CREATED_AT))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("browserBindingHash");
    assertThat(txManager.beginCount()).isZero();
  }

  private static void assertAuthRequestStatements(
      List<RecordingJdbcClient.ExecutedStatement> statements) {
    assertThat(statements).hasSize(4);
    assertThat(statements.get(0).sql())
        .contains("DELETE FROM tayt_admin.oauth_authorization_requests");
    assertThat(statements.get(1).sql())
        .contains("INSERT INTO tayt_admin.oauth_authorization_requests")
        .contains("browser_binding_hash");
    assertThat(statements.get(1).namedParams())
        .containsEntry("providerId", GOOGLE_PROVIDER_ID.value())
        .containsEntry("nonce", "nonce-1")
        .containsEntry("pkceCodeVerifier", "verifier-1")
        .containsEntry("redirectUri", CALLBACK_URI)
        .containsEntry("createdAt", CREATED_AT_UTC)
        .containsEntry("expiresAt", OffsetDateTime.ofInstant(EXPIRES_AT, ZoneOffset.UTC));
    assertThat((byte[]) statements.get(1).namedParams().get("stateHash")).isEqualTo(STATE_HASH);
    assertThat((byte[]) statements.get(1).namedParams().get("browserBindingHash"))
        .isEqualTo(BROWSER_BINDING_HASH);
    assertThat(statements.get(2).sql())
        .contains("DELETE FROM tayt_admin.oauth_authorization_requests")
        .contains("state_hash = :stateHash")
        .contains("browser_binding_hash = :browserBindingHash")
        .contains("expires_at > :now")
        .contains("RETURNING provider_id, nonce, pkce_code_verifier, redirect_uri, expires_at");
    assertThat((byte[]) statements.get(2).namedParams().get("browserBindingHash"))
        .isEqualTo(BROWSER_BINDING_HASH);
  }

  @Test
  void provisionOrResolve_returningUser_prunesExpiredSessionsAndCreatesSession() {
    jdbcClient
        .enqueueQueryRow(userIdRow(EXISTING_USER_ID.value()))
        .enqueueUpdate(3)
        .enqueueUpdate(1);
    var repository = createRepository(fixedUuidGenerator());

    var resolvedUserId =
        repository.provisionOrResolveOidcUserAndCreateSession(sampleProvisionRequest());

    assertThat(resolvedUserId).isEqualTo(EXISTING_USER_ID);
    assertThat(txManager.beginCount()).isEqualTo(1);
    assertThat(txManager.commitCount()).isEqualTo(1);
    assertThat(txManager.rollbackCount()).isZero();
    var statements = jdbcClient.executedStatements();
    assertThat(statements).hasSize(3);
    assertThat(statements.get(0).sql()).contains("FROM tayt_admin.oauth_identities");
    assertSessionPruneAndInsert(statements.get(1), statements.get(2), EXISTING_USER_ID);
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void provisionOrResolve_verifiedEmailMatch_linksIdentityAndCreatesSession() {
    jdbcClient
        .enqueueEmptyQuery()
        .enqueueQueryRow(userIdRow(EXISTING_USER_ID.value()))
        .enqueueUpdate(1)
        .enqueueUpdate(0)
        .enqueueUpdate(1);
    var repository = createRepository(fixedUuidGenerator(NEW_IDENTITY_ID.value()));

    var resolvedUserId =
        repository.provisionOrResolveOidcUserAndCreateSession(sampleProvisionRequest());

    assertThat(resolvedUserId).isEqualTo(EXISTING_USER_ID);
    assertThat(txManager.beginCount()).isEqualTo(1);
    assertThat(txManager.commitCount()).isEqualTo(1);
    var statements = jdbcClient.executedStatements();
    assertThat(statements).hasSize(5);
    assertThat(statements.get(0).sql()).contains("FROM tayt_admin.oauth_identities");
    assertThat(statements.get(1).sql())
        .contains("FROM tayt_user.user_emails e")
        .contains("JOIN tayt_user.user_email_verifications v");
    assertThat(statements.get(1).namedParams()).containsEntry("email", "ada@example.com");
    assertThat(statements.get(2).sql()).contains("INSERT INTO tayt_admin.oauth_identities");
    assertThat(statements.get(2).namedParams())
        .containsEntry("id", NEW_IDENTITY_ID.value())
        .containsEntry("userId", EXISTING_USER_ID.value())
        .containsEntry("providerId", GOOGLE_PROVIDER_ID.value())
        .containsEntry("subject", "google-sub-123");
    assertSessionPruneAndInsert(statements.get(3), statements.get(4), EXISTING_USER_ID);
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void provisionOrResolve_brandNewUser_insertsAllSevenTablesAndPrunesSessionsAtomically() {
    jdbcClient.enqueueEmptyQuery().enqueueEmptyQuery();
    for (int i = 0; i < 8; i++) {
      jdbcClient.enqueueUpdate(1);
    }
    var repository = createRepository(newUserUuidGenerator());

    var resolvedUserId =
        repository.provisionOrResolveOidcUserAndCreateSession(sampleProvisionRequest());

    assertThat(resolvedUserId).isEqualTo(NEW_USER_ID);
    assertThat(txManager.beginCount()).isEqualTo(1);
    assertThat(txManager.commitCount()).isEqualTo(1);
    assertThat(txManager.rollbackCount()).isZero();
    assertSevenTableInserts(jdbcClient.executedStatements());
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  private static void assertSevenTableInserts(
      List<RecordingJdbcClient.ExecutedStatement> statements) {
    assertThat(statements).hasSize(10);
    assertThat(statements).allSatisfy(stmt -> assertThat(stmt.transactionActive()).isTrue());
    assertThat(statements.get(2).sql()).contains("INSERT INTO tayt_user.users");
    assertThat(statements.get(2).namedParams())
        .containsEntry("id", NEW_USER_ID.value())
        .containsEntry("publicId", NEW_PUBLIC_USER_ID.value());
    assertThat(statements.get(3).sql()).contains("INSERT INTO tayt_user.user_profiles");
    assertThat(statements.get(3).namedParams())
        .containsEntry("userId", NEW_USER_ID.value())
        .containsEntry("displayName", "Ada Lovelace");
    assertThat(statements.get(4).sql()).contains("INSERT INTO tayt_user.user_emails");
    assertThat(statements.get(4).namedParams())
        .containsEntry("id", NEW_EMAIL_ID.value())
        .containsEntry("userId", NEW_USER_ID.value())
        .containsEntry("email", "ada@example.com");
    assertThat(statements.get(5).sql()).contains("INSERT INTO tayt_user.user_email_verifications");
    assertThat(statements.get(5).namedParams()).containsEntry("userEmailId", NEW_EMAIL_ID.value());
    assertThat(statements.get(6).sql()).contains("INSERT INTO tayt_user.user_primary_emails");
    assertThat(statements.get(6).namedParams())
        .containsEntry("userId", NEW_USER_ID.value())
        .containsEntry("userEmailId", NEW_EMAIL_ID.value());
    assertThat(statements.get(7).sql()).contains("INSERT INTO tayt_admin.oauth_identities");
    assertThat(statements.get(7).namedParams())
        .containsEntry("id", NEW_IDENTITY_ID.value())
        .containsEntry("userId", NEW_USER_ID.value());
    assertSessionPruneAndInsert(statements.get(8), statements.get(9), NEW_USER_ID);
  }

  @Test
  void provisionOrResolve_duplicateKeyRace_rollsBackAndRetriesOnceInFreshTransaction() {
    jdbcClient
        .enqueueEmptyQuery()
        .enqueueEmptyQuery()
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueFailure(new DuplicateKeyException("concurrent email insert"))
        .enqueueQueryRow(userIdRow(EXISTING_USER_ID.value()))
        .enqueueUpdate(0)
        .enqueueUpdate(1);
    var repository = createRepository(newUserUuidGenerator());

    var resolvedUserId =
        repository.provisionOrResolveOidcUserAndCreateSession(sampleProvisionRequest());

    assertThat(resolvedUserId).isEqualTo(EXISTING_USER_ID);
    assertThat(txManager.beginCount()).isEqualTo(2);
    assertThat(txManager.rollbackCount()).isEqualTo(1);
    assertThat(txManager.commitCount()).isEqualTo(1);
    var statements = jdbcClient.executedStatements();
    assertThat(statements).hasSize(8);
    assertSessionPruneAndInsert(statements.get(6), statements.get(7), EXISTING_USER_ID);
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void provisionOrResolve_secondDuplicateKey_propagatesAfterSingleRetry() {
    jdbcClient
        .enqueueEmptyQuery()
        .enqueueEmptyQuery()
        .enqueueFailure(new DuplicateKeyException("first race"))
        .enqueueQueryRow(userIdRow(EXISTING_USER_ID.value()))
        .enqueueUpdate(0)
        .enqueueFailure(new DuplicateKeyException("second conflict"));
    var repository = createRepository(newUserUuidGenerator());

    assertThatThrownBy(
            () -> repository.provisionOrResolveOidcUserAndCreateSession(sampleProvisionRequest()))
        .isInstanceOf(DuplicateKeyException.class)
        .hasMessage("second conflict");

    assertThat(txManager.beginCount()).isEqualTo(2);
    assertThat(txManager.rollbackCount()).isEqualTo(2);
    assertThat(txManager.commitCount()).isZero();
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  @Test
  void provisionOrResolve_nonDuplicateIntegrityFailure_rollsBackWithoutRetry() {
    jdbcClient
        .enqueueEmptyQuery()
        .enqueueEmptyQuery()
        .enqueueUpdate(1)
        .enqueueUpdate(1)
        .enqueueFailure(new DataIntegrityViolationException("check constraint violation"));
    var repository = createRepository(newUserUuidGenerator());

    assertThatThrownBy(
            () -> repository.provisionOrResolveOidcUserAndCreateSession(sampleProvisionRequest()))
        .isInstanceOf(DataIntegrityViolationException.class)
        .hasMessage("check constraint violation");

    assertThat(txManager.beginCount()).isEqualTo(1);
    assertThat(txManager.commitCount()).isZero();
    assertThat(txManager.rollbackCount()).isEqualTo(1);
  }

  @Test
  void findActiveSessionAndDeleteSession_useSchemaQualifiedQueriesAndReturnExpectedResults() {
    jdbcClient
        .enqueueQueryRow(sessionRow(EXISTING_USER_ID.value(), CREATED_AT, SESSION_EXPIRES_AT))
        .enqueueEmptyQuery()
        .enqueueUpdate(1)
        .enqueueUpdate(0);
    var repository = createRepository(fixedUuidGenerator());

    var active = repository.findActiveSession(SESSION_HASH, CREATED_AT.plusSeconds(60));
    var expired = repository.findActiveSession(SESSION_HASH, SESSION_EXPIRES_AT.plusSeconds(1));
    var deletedExisting = repository.deleteSession(SESSION_HASH);
    var deletedMissing = repository.deleteSession(SESSION_HASH);

    assertThat(active)
        .contains(new UserSessionRecord(EXISTING_USER_ID, CREATED_AT, SESSION_EXPIRES_AT));
    assertThat(expired).isEmpty();
    assertThat(deletedExisting).isTrue();
    assertThat(deletedMissing).isFalse();
    assertThat(txManager.commitCount()).isEqualTo(4);
    assertThat(jdbcClient.executedStatements())
        .allSatisfy(stmt -> assertThat(stmt.sql()).contains("tayt_admin.user_sessions"));
    assertThat(jdbcClient.hasPendingOutcomes()).isFalse();
  }

  private static void assertSessionPruneAndInsert(
      RecordingJdbcClient.ExecutedStatement pruneStmt,
      RecordingJdbcClient.ExecutedStatement insertStmt,
      UserId expectedUserId) {
    assertThat(pruneStmt.sql())
        .contains("DELETE FROM tayt_admin.user_sessions")
        .contains("WHERE expires_at <= :now");
    assertThat(pruneStmt.namedParams()).containsEntry("now", CREATED_AT_UTC);
    assertThat(insertStmt.sql()).contains("INSERT INTO tayt_admin.user_sessions");
    assertThat(insertStmt.namedParams())
        .containsEntry("userId", expectedUserId.value())
        .containsEntry("createdAt", CREATED_AT_UTC)
        .containsEntry("expiresAt", OffsetDateTime.ofInstant(SESSION_EXPIRES_AT, ZoneOffset.UTC));
    assertThat((byte[]) insertStmt.namedParams().get("tokenHash")).isEqualTo(SESSION_HASH);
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
        SESSION_HASH,
        CREATED_AT,
        SESSION_EXPIRES_AT);
  }

  private static ResultSet googleProviderRow() {
    return StubResultSets.fromMap(
        ImmutableMap.of(
            "id", GOOGLE_PROVIDER_ID.value(),
            "provider_key", "google",
            "issuer_uri", "https://accounts.google.com",
            "display_name", "Google",
            "enabled", true));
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

  private static ResultSet userIdRow(UUID userId) {
    return StubResultSets.fromMap(ImmutableMap.of("user_id", userId));
  }

  private static ResultSet sessionRow(UUID userId, Instant createdAt, Instant expiresAt) {
    return StubResultSets.fromMap(
        ImmutableMap.of(
            "user_id", userId,
            "created_at", OffsetDateTime.ofInstant(createdAt, ZoneOffset.UTC),
            "expires_at", OffsetDateTime.ofInstant(expiresAt, ZoneOffset.UTC)));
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
