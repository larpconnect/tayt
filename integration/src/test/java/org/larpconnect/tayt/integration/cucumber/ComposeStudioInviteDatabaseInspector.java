package org.larpconnect.tayt.integration.cucumber;

import static com.google.common.base.Preconditions.checkArgument;
import static com.google.common.base.Preconditions.checkState;

import com.google.common.base.Splitter;
import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.common.crypto.TokenDigests;

final class ComposeStudioInviteDatabaseInspector {

  private static final String FIXTURE_USER_A_ID = "0195a000-0000-7000-8000-000000000301";
  private static final String FIXTURE_USER_A_PUB = "550e8400-e29b-41d4-a716-446655440301";
  private static final String FIXTURE_USER_B_ID = "0195a000-0000-7000-8000-000000000302";
  private static final String FIXTURE_USER_B_PUB = "550e8400-e29b-41d4-a716-446655440302";
  private static final String FIXTURE_STUDIO_A_ID = "0195a000-0000-7000-8000-000000000401";
  private static final String FIXTURE_STUDIO_A_PUB = "550e8400-e29b-41d4-a716-446655440401";
  private static final String FIXTURE_INVITE_A_ID = "0195a000-0000-7000-8000-000000000501";
  private static final String FIXTURE_INVITE_B_ID = "0195a000-0000-7000-8000-000000000502";
  private static final String FIXTURE_UNVERIFIED_EMAIL_ID = "0195a000-0000-7000-8000-000000000601";
  private static final String FIXTURE_HASH_A_HEX = "aa".repeat(32);
  private static final String FIXTURE_HASH_B_HEX = "bb".repeat(32);
  private static final int EXPECTED_METADATA_FIELD_COUNT = 8;
  private static final int EXPECTED_INVITE_SNAPSHOT_FIELD_COUNT = 10;
  private static final String V6_TABLE_NAME_LIST =
      "('studio_invites', 'studio_invite_email_restrictions', 'studio_invite_labels',"
          + " 'studio_invite_redemptions', 'studio_invite_revocations')";

  private ComposeStudioInviteDatabaseInspector() {}

  static V6SchemaMetadataAudit queryV6SchemaMetadata(ServingStackFixture fixture) {
    var raw = ComposeAuthDatabaseInspector.queryAsAdmin(fixture, buildV6MetadataQuery());
    var fields = Splitter.on('|').splitToList(raw);
    checkState(
        fields.size() == EXPECTED_METADATA_FIELD_COUNT,
        "Expected %s V6 metadata fields but got '%s'",
        EXPECTED_METADATA_FIELD_COUNT,
        raw);
    return new V6SchemaMetadataAudit(
        Integer.parseInt(fields.get(0)),
        Integer.parseInt(fields.get(1)),
        Integer.parseInt(fields.get(2)),
        Integer.parseInt(fields.get(3)),
        Integer.parseInt(fields.get(4)),
        Integer.parseInt(fields.get(5)),
        Integer.parseInt(fields.get(6)),
        Integer.parseInt(fields.get(7)));
  }

  static V6AclFixtureIds seedV6AclFixtureData(ServingStackFixture fixture) {
    ComposeAuthDatabaseInspector.resetAuthTables(fixture);
    ComposeAuthDatabaseInspector.queryAsAdmin(fixture, buildSeedV6AclFixtureSql());
    return new V6AclFixtureIds(
        UUID.fromString(FIXTURE_USER_A_ID),
        UUID.fromString(FIXTURE_USER_B_ID),
        UUID.fromString(FIXTURE_STUDIO_A_ID),
        UUID.fromString(FIXTURE_INVITE_A_ID),
        UUID.fromString(FIXTURE_INVITE_B_ID));
  }

  static ImmutableList<ComposeAuthDatabaseInspector.AdminTableAccessResult>
      probeV6UserAccessDenials(ServingStackFixture fixture, V6AclFixtureIds ids) {
    var probes = ComposeStudioInviteAclProbes.buildV6UserDmlProbes(ids);
    var results = ImmutableList.<ComposeAuthDatabaseInspector.AdminTableAccessResult>builder();
    for (var probe : probes) {
      var unsetOutcome =
          ComposeDatabaseSupport.execPsql(
              fixture.databaseContainer(),
              ServingStackFixture.DATABASE_USER,
              ServingStackFixture.DATABASE_NAME,
              fixture.databaseCredentials().userPassword(),
              "BEGIN; " + probe.sql() + " ROLLBACK;");
      results.add(
          new ComposeAuthDatabaseInspector.AdminTableAccessResult(
              "unset:" + probe.label(), unsetOutcome.exitCode(), unsetOutcome.stderr()));
      var setOutcome =
          ComposeAuthDatabaseInspector.execAsUserWithRlsSubject(
              fixture, ids.adminUserId(), probe.sql());
      results.add(
          new ComposeAuthDatabaseInspector.AdminTableAccessResult(
              "set:" + probe.label(), setOutcome.exitCode(), setOutcome.stderr()));
    }
    return results.build();
  }

  static void expireInviteById(ServingStackFixture fixture, UUID inviteId) {
    var sql =
        "WITH updated AS ("
            + " UPDATE tayt_admin.studio_invites"
            + " SET created_at = now() - interval '2 hours',"
            + " expires_at = now() - interval '1 hour'"
            + " WHERE id = '"
            + inviteId
            + "'::uuid RETURNING id"
            + ") SELECT coalesce(min(id::text), '') FROM updated;";
    var updatedId = ComposeAuthDatabaseInspector.queryAsAdmin(fixture, sql);
    checkState(
        inviteId.toString().equals(updatedId),
        "Expected to expire studio invite %s but got '%s'",
        inviteId,
        updatedId);
  }

  static void expireInviteByRawToken(ServingStackFixture fixture, String rawInviteToken) {
    checkArgument(!rawInviteToken.isBlank(), "rawInviteToken must not be blank");
    var digestHex = HexFormat.of().formatHex(TokenDigests.sha256(rawInviteToken));
    var sql =
        "WITH updated AS ("
            + " UPDATE tayt_admin.studio_invites"
            + " SET created_at = now() - interval '2 hours',"
            + " expires_at = now() - interval '1 hour'"
            + " WHERE token_sha256 = decode('"
            + digestHex
            + "', 'hex') RETURNING id"
            + ") SELECT coalesce(min(id::text), '') FROM updated;";
    var updatedId = ComposeAuthDatabaseInspector.queryAsAdmin(fixture, sql);
    checkState(!updatedId.isBlank(), "Expected studio invite row matching token digest to expire");
  }

  static int countInvitesMatchingRawToken(ServingStackFixture fixture, String rawInviteToken) {
    checkArgument(!rawInviteToken.isBlank(), "rawInviteToken must not be blank");
    var digestHex = HexFormat.of().formatHex(TokenDigests.sha256(rawInviteToken));
    var sql =
        "SELECT count(*) FROM tayt_admin.studio_invites "
            + "WHERE token_sha256 = decode('"
            + digestHex
            + "', 'hex');";
    return Integer.parseInt(ComposeAuthDatabaseInspector.queryAsAdmin(fixture, sql));
  }

  static void insertUnverifiedEmailForUser(
      ServingStackFixture fixture, String existingVerifiedEmail, String unverifiedEmail) {
    checkArgument(!existingVerifiedEmail.isBlank(), "existingVerifiedEmail must not be blank");
    checkArgument(!unverifiedEmail.isBlank(), "unverifiedEmail must not be blank");
    var normalizedExisting = existingVerifiedEmail.strip().toLowerCase(Locale.ROOT);
    var normalizedUnverified = unverifiedEmail.strip().toLowerCase(Locale.ROOT);
    var sql =
        "WITH inserted AS ("
            + " INSERT INTO tayt_user.user_emails (id, user_id, email, created_at)"
            + " SELECT '"
            + FIXTURE_UNVERIFIED_EMAIL_ID
            + "'::uuid, e.user_id, '"
            + normalizedUnverified
            + "', now()"
            + " FROM tayt_user.user_emails e"
            + " WHERE e.email = '"
            + normalizedExisting
            + "' LIMIT 1 RETURNING id"
            + ") SELECT coalesce(min(id::text), '') FROM inserted;";
    var insertedId = ComposeAuthDatabaseInspector.queryAsAdmin(fixture, sql);
    checkState(
        FIXTURE_UNVERIFIED_EMAIL_ID.equals(insertedId),
        "Expected to insert unverified email '%s' for '%s' but got '%s'",
        normalizedUnverified,
        normalizedExisting,
        insertedId);
  }

  static PersistedStudioInviteSnapshot inspectInviteById(
      ServingStackFixture fixture, UUID inviteId) {
    var raw = ComposeAuthDatabaseInspector.queryAsAdmin(fixture, buildInspectInviteQuery(inviteId));
    var fields = Splitter.on('|').splitToList(raw);
    checkState(
        fields.size() == EXPECTED_INVITE_SNAPSHOT_FIELD_COUNT,
        "Expected %s invite snapshot fields for %s but got '%s'",
        EXPECTED_INVITE_SNAPSHOT_FIELD_COUNT,
        inviteId,
        raw);
    return new PersistedStudioInviteSnapshot(
        UUID.fromString(fields.get(0)),
        fields.get(1),
        UUID.fromString(fields.get(2)),
        fields.get(3),
        fields.get(4),
        blankToNull(fields.get(5)),
        decodeOptionalBase64Utf8(fields.get(6)),
        parseOptionalUuid(fields.get(7)),
        parseOptionalUuid(fields.get(8)),
        parseOptionalUuid(fields.get(9)));
  }

  static ComposeDatabaseSupport.CommandOutcome runAdminRolledBack(
      ServingStackFixture fixture, String statementsSql) {
    var script = "BEGIN;\n" + statementsSql + "\nROLLBACK;\n";
    try {
      var result =
          fixture
              .databaseContainer()
              .execInContainer(
                  "env",
                  "PGPASSWORD=" + fixture.databaseCredentials().adminPassword(),
                  "PGOPTIONS=" + ComposeDatabaseSupport.PSQL_TIMEOUT_OPTIONS,
                  "/bin/sh",
                  "-c",
                  "printf '%s' \"$1\" | psql -v ON_ERROR_STOP=1 -q -h 127.0.0.1 -U "
                      + ServingStackFixture.DATABASE_ADMIN
                      + " -d "
                      + ServingStackFixture.DATABASE_NAME
                      + " -tA",
                  "sh",
                  script);
      return new ComposeDatabaseSupport.CommandOutcome(result.getExitCode(), result.getStderr());
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted executing admin V6 constraint probe", ex);
    } catch (IOException ex) {
      throw new IllegalStateException("Failed executing admin V6 constraint probe", ex);
    }
  }

  private static String buildV6MetadataQuery() {
    return "SELECT "
        + "(SELECT count(DISTINCT table_schema || '.' || table_name) "
        + " FROM information_schema.tables "
        + " WHERE table_schema = 'tayt_admin' AND table_name IN "
        + V6_TABLE_NAME_LIST
        + ")::text || '|' || "
        + "(SELECT count(*) FROM information_schema.columns "
        + " WHERE table_schema = 'tayt_admin' AND table_name IN "
        + V6_TABLE_NAME_LIST
        + " AND is_nullable = 'YES')::text || '|' || "
        + "(SELECT count(*) FROM information_schema.columns "
        + " WHERE table_schema = 'tayt_admin' AND table_name IN "
        + V6_TABLE_NAME_LIST
        + " AND (is_identity = 'YES' OR coalesce(column_default, '') LIKE 'nextval%'))::text"
        + " || '|' || "
        + "(SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace "
        + " WHERE n.nspname = 'tayt_admin' AND c.relname IN "
        + V6_TABLE_NAME_LIST
        + " AND c.relrowsecurity = true AND c.relforcerowsecurity = true)::text || '|' || "
        + "(SELECT count(DISTINCT tablename) FROM pg_policies "
        + " WHERE schemaname = 'tayt_admin' AND tablename IN "
        + V6_TABLE_NAME_LIST
        + " AND cmd = 'ALL' AND 'tayt' = ANY(roles) AND 'tayt_admin' = ANY(roles))::text"
        + " || '|' || "
        + "(SELECT count(*) FROM pg_policies "
        + " WHERE schemaname = 'tayt_admin' AND tablename IN "
        + V6_TABLE_NAME_LIST
        + " AND 'tayt_user' = ANY(roles))::text || '|' || "
        + "(SELECT count(*) FROM pg_indexes "
        + " WHERE schemaname = 'tayt_admin' AND tablename = 'studio_invites' "
        + " AND indexdef LIKE '%created_at DESC%' AND indexdef LIKE '%id DESC%')::text || '|' || "
        + "(SELECT count(DISTINCT rel.relname || '.' || att.attname) "
        + " FROM pg_constraint con "
        + " JOIN pg_class rel ON rel.oid = con.conrelid "
        + " JOIN pg_namespace nsp ON nsp.oid = rel.relnamespace "
        + " JOIN pg_attribute att ON att.attrelid = rel.oid AND att.attnum = con.conkey[1] "
        + " WHERE nsp.nspname = 'tayt_admin' AND con.contype = 'u' "
        + " AND array_length(con.conkey, 1) = 1 "
        + " AND ((rel.relname = 'studio_invites' AND att.attname = 'token_sha256') "
        + " OR (rel.relname = 'studio_invite_redemptions' AND att.attname = 'studio_id')))::text;";
  }

  private static String buildSeedV6AclFixtureSql() {
    return "INSERT INTO tayt_user.users (id, public_id, created_at) VALUES "
        + "('"
        + FIXTURE_USER_A_ID
        + "'::uuid, '"
        + FIXTURE_USER_A_PUB
        + "'::uuid, now()), "
        + "('"
        + FIXTURE_USER_B_ID
        + "'::uuid, '"
        + FIXTURE_USER_B_PUB
        + "'::uuid, now()); "
        + "INSERT INTO tayt_admin.reserved_studio_aliases (alias) VALUES ('lantern-court'); "
        + "INSERT INTO tayt_user.studios "
        + "(id, public_id, display_name, alias, created_at, updated_at) VALUES "
        + "('"
        + FIXTURE_STUDIO_A_ID
        + "'::uuid, '"
        + FIXTURE_STUDIO_A_PUB
        + "'::uuid, 'Lantern Court', 'lantern-court', now(), now()); "
        + "INSERT INTO tayt_admin.studio_invites "
        + "(id, token_sha256, created_by_user_id, created_at, expires_at) VALUES "
        + "('"
        + FIXTURE_INVITE_A_ID
        + "'::uuid, decode('"
        + FIXTURE_HASH_A_HEX
        + "', 'hex'), '"
        + FIXTURE_USER_A_ID
        + "'::uuid, now(), now() + interval '7 days'), "
        + "('"
        + FIXTURE_INVITE_B_ID
        + "'::uuid, decode('"
        + FIXTURE_HASH_B_HEX
        + "', 'hex'), '"
        + FIXTURE_USER_A_ID
        + "'::uuid, now(), now() + interval '7 days'); "
        + buildSeedV6AclChildRowsSql();
  }

  private static String buildSeedV6AclChildRowsSql() {
    return "INSERT INTO tayt_admin.studio_invite_email_restrictions (invite_id, email) VALUES "
        + "('"
        + FIXTURE_INVITE_A_ID
        + "'::uuid, 'bob@example.org'); "
        + "INSERT INTO tayt_admin.studio_invite_labels (invite_id, label) VALUES "
        + "('"
        + FIXTURE_INVITE_A_ID
        + "'::uuid, 'Spring cohort'); "
        + "INSERT INTO tayt_admin.studio_invite_redemptions "
        + "(invite_id, studio_id, redeemed_by_user_id, redeemed_at) VALUES "
        + "('"
        + FIXTURE_INVITE_A_ID
        + "'::uuid, '"
        + FIXTURE_STUDIO_A_ID
        + "'::uuid, '"
        + FIXTURE_USER_B_ID
        + "'::uuid, now()); "
        + "INSERT INTO tayt_admin.studio_invite_revocations "
        + "(invite_id, revoked_by_user_id, revoked_at) VALUES "
        + "('"
        + FIXTURE_INVITE_B_ID
        + "'::uuid, '"
        + FIXTURE_USER_A_ID
        + "'::uuid, now());";
  }

  private static String buildInspectInviteQuery(UUID inviteId) {
    return "SELECT "
        + "i.id::text || '|' || encode(i.token_sha256, 'hex') || '|' "
        + "|| i.created_by_user_id::text || '|' || i.created_at::text || '|' "
        + "|| i.expires_at::text || '|' || coalesce(e.email, '') || '|' "
        + "|| coalesce(replace(encode(convert_to(l.label, 'UTF8'), 'base64'), E'\\n', ''), '') "
        + "|| '|' || coalesce(rd.studio_id::text, '') || '|' "
        + "|| coalesce(rd.redeemed_by_user_id::text, '') || '|' "
        + "|| coalesce(rv.revoked_by_user_id::text, '') "
        + "FROM tayt_admin.studio_invites i "
        + "LEFT JOIN tayt_admin.studio_invite_email_restrictions e ON e.invite_id = i.id "
        + "LEFT JOIN tayt_admin.studio_invite_labels l ON l.invite_id = i.id "
        + "LEFT JOIN tayt_admin.studio_invite_redemptions rd ON rd.invite_id = i.id "
        + "LEFT JOIN tayt_admin.studio_invite_revocations rv ON rv.invite_id = i.id "
        + "WHERE i.id = '"
        + inviteId
        + "'::uuid;";
  }

  private static @Nullable String blankToNull(String value) {
    return value.isBlank() ? null : value;
  }

  private static @Nullable String decodeOptionalBase64Utf8(String encoded) {
    if (encoded.isEmpty()) {
      return null;
    }
    return new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8);
  }

  private static @Nullable UUID parseOptionalUuid(String raw) {
    return raw.isBlank() ? null : UUID.fromString(raw);
  }

  @Immutable
  record V6SchemaMetadataAudit(
      int discoveredTableCount,
      int nullableColumnCount,
      int sequentialColumnCount,
      int forcedRlsTableCount,
      int adminAllPolicyTableCount,
      int userPolicyCount,
      int createdAtDescIndexCount,
      int uniqueKeyConstraintCount) {}

  @Immutable
  record V6AclFixtureIds(
      UUID adminUserId,
      UUID regularUserId,
      UUID studioId,
      UUID firstInviteId,
      UUID secondInviteId) {}

  @Immutable
  record PersistedStudioInviteSnapshot(
      UUID id,
      String tokenSha256Hex,
      UUID createdByUserId,
      String createdAt,
      String expiresAt,
      @Nullable String restrictedEmail,
      @Nullable String label,
      @Nullable UUID redeemedStudioId,
      @Nullable UUID redeemedByUserId,
      @Nullable UUID revokedByUserId) {}
}
