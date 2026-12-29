package org.larpconnect.tayt.database.auth;

import static java.util.Objects.requireNonNull;

import com.google.common.collect.ImmutableList;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.larpconnect.tayt.common.id.EntityId;
import org.larpconnect.tayt.common.id.PublicUserId;
import org.larpconnect.tayt.common.id.UserId;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Thin JDBC I/O operations executing explicitly schema-qualified {@code tayt_admin.*} and {@code
 * tayt_user.*} SQL statements over the {@code tayt_admin} {@link JdbcClient}.
 */
final class AdminAuthQueries {
  static final String FIND_ENABLED_PROVIDER_SQL =
      """
      SELECT id, provider_key, issuer_uri, display_name, enabled
      FROM tayt_admin.oauth_providers
      WHERE provider_key = :providerKey AND enabled = TRUE
      """;
  static final String UPDATE_UNBOUND_PROVIDER_ISSUER_URI_SQL =
      """
      UPDATE tayt_admin.oauth_providers p
      SET issuer_uri = :issuerUri
      WHERE p.id = :id
        AND p.enabled = TRUE
        AND NOT EXISTS (
            SELECT 1 FROM tayt_admin.oauth_identities i WHERE i.provider_id = p.id
        )
        AND NOT EXISTS (
            SELECT 1 FROM tayt_admin.oauth_authorization_requests r WHERE r.provider_id = p.id
        )
      """;
  static final String PRUNE_EXPIRED_AUTH_REQUESTS_SQL =
      """
      DELETE FROM tayt_admin.oauth_authorization_requests
      WHERE state_hash IN (
          SELECT state_hash
          FROM tayt_admin.oauth_authorization_requests
          WHERE expires_at <= :cutoff
          ORDER BY expires_at
          LIMIT :batchSize
          FOR UPDATE SKIP LOCKED
      )
      """;
  static final String INSERT_AUTH_REQUEST_SQL =
      """
      INSERT INTO tayt_admin.oauth_authorization_requests (
          state_hash,
          browser_binding_hash,
          provider_id,
          nonce,
          pkce_code_verifier,
          redirect_uri,
          created_at,
          expires_at
      ) VALUES (
          :stateHash,
          :browserBindingHash,
          :providerId,
          :nonce,
          :pkceCodeVerifier,
          :redirectUri,
          :createdAt,
          :expiresAt
      )
      """;
  static final String CONSUME_AUTH_REQUEST_SQL =
      """
      DELETE FROM tayt_admin.oauth_authorization_requests
      WHERE state_hash = :stateHash
        AND browser_binding_hash = :browserBindingHash
        AND expires_at > :now
      RETURNING provider_id, nonce, pkce_code_verifier, redirect_uri, expires_at
      """;
  static final String FIND_IDENTITY_IDS_SQL =
      """
      SELECT i.user_id, u.public_id
      FROM tayt_admin.oauth_identities i
      JOIN tayt_user.users u ON u.id = i.user_id
      WHERE i.provider_id = :providerId AND i.subject = :subject
      """;
  static final String EXISTS_USER_EMAIL_SQL =
      """
      SELECT 1
      FROM tayt_user.user_emails
      WHERE email = :email
      LIMIT 1
      """;
  static final String INSERT_USER_SQL =
      """
      INSERT INTO tayt_user.users (id, public_id, created_at)
      VALUES (:id, :publicId, :createdAt)
      """;
  static final String INSERT_USER_PROFILE_SQL =
      """
      INSERT INTO tayt_user.user_profiles (user_id, display_name, updated_at)
      VALUES (:userId, :displayName, :updatedAt)
      """;
  static final String INSERT_USER_EMAIL_SQL =
      """
      INSERT INTO tayt_user.user_emails (id, user_id, email, created_at)
      VALUES (:id, :userId, :email, :createdAt)
      """;
  static final String INSERT_USER_EMAIL_VERIFICATION_SQL =
      """
      INSERT INTO tayt_user.user_email_verifications (user_email_id, verified_at)
      VALUES (:userEmailId, :verifiedAt)
      """;
  static final String INSERT_USER_PRIMARY_EMAIL_SQL =
      """
      INSERT INTO tayt_user.user_primary_emails (user_id, user_email_id)
      VALUES (:userId, :userEmailId)
      """;
  static final String INSERT_OAUTH_IDENTITY_SQL =
      """
      INSERT INTO tayt_admin.oauth_identities (id, user_id, provider_id, subject, created_at)
      VALUES (:id, :userId, :providerId, :subject, :createdAt)
      """;
  static final String PRUNE_EXPIRED_SESSIONS_SQL =
      """
      DELETE FROM tayt_admin.user_sessions
      WHERE token_hash IN (
          SELECT token_hash
          FROM tayt_admin.user_sessions
          WHERE expires_at <= :now
          ORDER BY expires_at
          LIMIT :batchSize
          FOR UPDATE SKIP LOCKED
      )
      """;
  static final String INSERT_USER_SESSION_SQL =
      """
      INSERT INTO tayt_admin.user_sessions (token_hash, user_id, created_at, expires_at)
      VALUES (:tokenHash, :userId, :createdAt, :expiresAt)
      """;
  static final String INSERT_USER_SESSION_FACTOR_SQL =
      """
      INSERT INTO tayt_admin.user_session_factors (token_hash, factor, issued_at)
      VALUES (:tokenHash, :factor, :issuedAt)
      """;
  static final String INSERT_INSTANCE_ADMIN_IF_VERIFIED_EMAIL_MATCHES_SQL =
      """
      INSERT INTO tayt_admin.instance_admins (user_id, granted_at)
      SELECT e.user_id, :grantedAt
      FROM tayt_user.user_emails e
      JOIN tayt_user.user_email_verifications v ON v.user_email_id = e.id
      WHERE e.user_id = :userId
        AND e.email = :email
      ON CONFLICT (user_id) DO NOTHING
      """;
  static final String FIND_ACTIVE_SESSION_SQL =
      """
      SELECT s.user_id, u.public_id, s.created_at, s.expires_at, f.factor, f.issued_at
      FROM tayt_admin.user_sessions s
      JOIN tayt_user.users u ON u.id = s.user_id
      LEFT JOIN tayt_admin.user_session_factors f ON f.token_hash = s.token_hash
      WHERE s.token_hash = :tokenHash AND s.expires_at > :now
      ORDER BY f.issued_at ASC, f.factor ASC
      """;
  static final String DELETE_SESSION_SQL =
      """
      DELETE FROM tayt_admin.user_sessions
      WHERE token_hash = :tokenHash
      """;

  private final JdbcClient adminJdbcClient;

  private AdminAuthQueries(JdbcClient adminJdbcClient) {
    this.adminJdbcClient = adminJdbcClient;
  }

  static AdminAuthQueries create(JdbcClient adminJdbcClient) {
    return new AdminAuthQueries(adminJdbcClient);
  }

  Optional<OauthProviderRecord> findEnabledProvider(String normalizedProviderKey) {
    return adminJdbcClient
        .sql(FIND_ENABLED_PROVIDER_SQL)
        .param("providerKey", normalizedProviderKey)
        .query(AdminAuthQueries::mapProviderRow)
        .optional();
  }

  int updateUnboundProviderIssuerUri(EntityId providerId, String issuerUri) {
    return adminJdbcClient
        .sql(UPDATE_UNBOUND_PROVIDER_ISSUER_URI_SQL)
        .param("id", providerId.value())
        .param("issuerUri", issuerUri)
        .update();
  }

  int pruneExpiredAuthorizationRequests(Instant cutoff, int batchSize) {
    return adminJdbcClient
        .sql(PRUNE_EXPIRED_AUTH_REQUESTS_SQL)
        .param("cutoff", AuthDatabaseSupport.toUtcOffsetDateTime(cutoff))
        .param("batchSize", batchSize)
        .update();
  }

  void insertAuthorizationRequest(
      byte[] stateHash,
      byte[] browserBindingHash,
      EntityId providerId,
      String nonce,
      String pkceCodeVerifier,
      String redirectUri,
      Instant createdAt,
      Instant expiresAt) {
    adminJdbcClient
        .sql(INSERT_AUTH_REQUEST_SQL)
        .param("stateHash", stateHash)
        .param("browserBindingHash", browserBindingHash)
        .param("providerId", providerId.value())
        .param("nonce", nonce)
        .param("pkceCodeVerifier", pkceCodeVerifier)
        .param("redirectUri", redirectUri)
        .param("createdAt", AuthDatabaseSupport.toUtcOffsetDateTime(createdAt))
        .param("expiresAt", AuthDatabaseSupport.toUtcOffsetDateTime(expiresAt))
        .update();
  }

  Optional<OauthAuthorizationRequestRecord> deleteAndReturnAuthorizationRequest(
      byte[] stateHash, byte[] browserBindingHash, Instant now) {
    return adminJdbcClient
        .sql(CONSUME_AUTH_REQUEST_SQL)
        .param("stateHash", stateHash)
        .param("browserBindingHash", browserBindingHash)
        .param("now", AuthDatabaseSupport.toUtcOffsetDateTime(now))
        .query(AdminAuthQueries::mapAuthorizationRequestRow)
        .optional();
  }

  Optional<AuthDatabaseSupport.UserIdentityIds> findIdentityIds(
      EntityId providerId, String subject) {
    return adminJdbcClient
        .sql(FIND_IDENTITY_IDS_SQL)
        .param("providerId", providerId.value())
        .param("subject", subject)
        .query(AdminAuthQueries::mapUserIdentityIdsRow)
        .optional();
  }

  boolean existsUserEmail(String normalizedEmail) {
    return adminJdbcClient
        .sql(EXISTS_USER_EMAIL_SQL)
        .param("email", normalizedEmail)
        .query(Integer.class)
        .optional()
        .isPresent();
  }

  void insertUser(UserId userId, PublicUserId publicUserId, Instant createdAt) {
    adminJdbcClient
        .sql(INSERT_USER_SQL)
        .param("id", userId.value())
        .param("publicId", publicUserId.value())
        .param("createdAt", AuthDatabaseSupport.toUtcOffsetDateTime(createdAt))
        .update();
  }

  void insertUserProfile(UserId userId, String displayName, Instant updatedAt) {
    adminJdbcClient
        .sql(INSERT_USER_PROFILE_SQL)
        .param("userId", userId.value())
        .param("displayName", displayName)
        .param("updatedAt", AuthDatabaseSupport.toUtcOffsetDateTime(updatedAt))
        .update();
  }

  void insertUserEmail(EntityId emailId, UserId userId, String normalizedEmail, Instant createdAt) {
    adminJdbcClient
        .sql(INSERT_USER_EMAIL_SQL)
        .param("id", emailId.value())
        .param("userId", userId.value())
        .param("email", normalizedEmail)
        .param("createdAt", AuthDatabaseSupport.toUtcOffsetDateTime(createdAt))
        .update();
  }

  void insertUserEmailVerification(EntityId emailId, Instant verifiedAt) {
    adminJdbcClient
        .sql(INSERT_USER_EMAIL_VERIFICATION_SQL)
        .param("userEmailId", emailId.value())
        .param("verifiedAt", AuthDatabaseSupport.toUtcOffsetDateTime(verifiedAt))
        .update();
  }

  void insertUserPrimaryEmail(UserId userId, EntityId emailId) {
    adminJdbcClient
        .sql(INSERT_USER_PRIMARY_EMAIL_SQL)
        .param("userId", userId.value())
        .param("userEmailId", emailId.value())
        .update();
  }

  void insertOauthIdentity(
      EntityId identityId, UserId userId, EntityId providerId, String subject, Instant createdAt) {
    adminJdbcClient
        .sql(INSERT_OAUTH_IDENTITY_SQL)
        .param("id", identityId.value())
        .param("userId", userId.value())
        .param("providerId", providerId.value())
        .param("subject", subject)
        .param("createdAt", AuthDatabaseSupport.toUtcOffsetDateTime(createdAt))
        .update();
  }

  int pruneExpiredSessions(Instant now, int batchSize) {
    return adminJdbcClient
        .sql(PRUNE_EXPIRED_SESSIONS_SQL)
        .param("now", AuthDatabaseSupport.toUtcOffsetDateTime(now))
        .param("batchSize", batchSize)
        .update();
  }

  void insertUserSession(byte[] tokenHash, UserId userId, Instant createdAt, Instant expiresAt) {
    adminJdbcClient
        .sql(INSERT_USER_SESSION_SQL)
        .param("tokenHash", tokenHash)
        .param("userId", userId.value())
        .param("createdAt", AuthDatabaseSupport.toUtcOffsetDateTime(createdAt))
        .param("expiresAt", AuthDatabaseSupport.toUtcOffsetDateTime(expiresAt))
        .update();
  }

  void insertUserSessionFactors(byte[] tokenHash, ImmutableList<SessionFactorGrant> factors) {
    for (var factor : factors) {
      adminJdbcClient
          .sql(INSERT_USER_SESSION_FACTOR_SQL)
          .param("tokenHash", tokenHash)
          .param("factor", factor.factor())
          .param("issuedAt", AuthDatabaseSupport.toUtcOffsetDateTime(factor.issuedAt()))
          .update();
    }
  }

  boolean insertInstanceAdminIfVerifiedEmailMatches(
      UserId userId, String normalizedEmail, Instant grantedAt) {
    var inserted =
        adminJdbcClient
            .sql(INSERT_INSTANCE_ADMIN_IF_VERIFIED_EMAIL_MATCHES_SQL)
            .param("userId", userId.value())
            .param("email", normalizedEmail)
            .param("grantedAt", AuthDatabaseSupport.toUtcOffsetDateTime(grantedAt))
            .update();
    return inserted > 0;
  }

  ImmutableList<AuthDatabaseSupport.ActiveSessionJoinedRow> findActiveSessionRows(
      byte[] tokenHash, Instant now) {
    return ImmutableList.copyOf(
        adminJdbcClient
            .sql(FIND_ACTIVE_SESSION_SQL)
            .param("tokenHash", tokenHash)
            .param("now", AuthDatabaseSupport.toUtcOffsetDateTime(now))
            .query(AdminAuthQueries::mapActiveSessionJoinedRow)
            .list());
  }

  int deleteSession(byte[] tokenHash) {
    return adminJdbcClient.sql(DELETE_SESSION_SQL).param("tokenHash", tokenHash).update();
  }

  private static OauthProviderRecord mapProviderRow(ResultSet rs, int rowNum) throws SQLException {
    var id = requireNonNull(rs.getObject("id", UUID.class), "oauth_providers.id must not be null");
    var providerKey =
        requireNonNull(
            rs.getString("provider_key"), "oauth_providers.provider_key must not be null");
    var issuerUri =
        requireNonNull(rs.getString("issuer_uri"), "oauth_providers.issuer_uri must not be null");
    var displayName =
        requireNonNull(
            rs.getString("display_name"), "oauth_providers.display_name must not be null");
    var enabled = rs.getBoolean("enabled");
    return new OauthProviderRecord(new EntityId(id), providerKey, issuerUri, displayName, enabled);
  }

  private static OauthAuthorizationRequestRecord mapAuthorizationRequestRow(
      ResultSet rs, int rowNum) throws SQLException {
    var providerId =
        requireNonNull(
            rs.getObject("provider_id", UUID.class),
            "oauth_authorization_requests.provider_id must not be null");
    var nonce =
        requireNonNull(
            rs.getString("nonce"), "oauth_authorization_requests.nonce must not be null");
    var pkceCodeVerifier =
        requireNonNull(
            rs.getString("pkce_code_verifier"),
            "oauth_authorization_requests.pkce_code_verifier must not be null");
    var redirectUri =
        requireNonNull(
            rs.getString("redirect_uri"),
            "oauth_authorization_requests.redirect_uri must not be null");
    var expiresAt =
        requireNonNull(
                rs.getObject("expires_at", OffsetDateTime.class),
                "oauth_authorization_requests.expires_at must not be null")
            .toInstant();
    return new OauthAuthorizationRequestRecord(
        new EntityId(providerId), nonce, pkceCodeVerifier, redirectUri, expiresAt);
  }

  private static AuthDatabaseSupport.UserIdentityIds mapUserIdentityIdsRow(ResultSet rs, int rowNum)
      throws SQLException {
    var userId = requireNonNull(rs.getObject("user_id", UUID.class), "user_id must not be null");
    var publicId =
        requireNonNull(rs.getObject("public_id", UUID.class), "public_id must not be null");
    return new AuthDatabaseSupport.UserIdentityIds(new UserId(userId), new PublicUserId(publicId));
  }

  private static AuthDatabaseSupport.ActiveSessionJoinedRow mapActiveSessionJoinedRow(
      ResultSet rs, int rowNum) throws SQLException {
    var userId =
        requireNonNull(
            rs.getObject("user_id", UUID.class), "user_sessions.user_id must not be null");
    var publicId =
        requireNonNull(rs.getObject("public_id", UUID.class), "users.public_id must not be null");
    var createdAt =
        requireNonNull(
                rs.getObject("created_at", OffsetDateTime.class),
                "user_sessions.created_at must not be null")
            .toInstant();
    var expiresAt =
        requireNonNull(
                rs.getObject("expires_at", OffsetDateTime.class),
                "user_sessions.expires_at must not be null")
            .toInstant();
    var factor = rs.getString("factor");
    var issuedAt = rs.getObject("issued_at", OffsetDateTime.class);
    return new AuthDatabaseSupport.ActiveSessionJoinedRow(
        new UserId(userId),
        new PublicUserId(publicId),
        createdAt,
        expiresAt,
        factor,
        issuedAt == null ? null : issuedAt.toInstant());
  }
}
