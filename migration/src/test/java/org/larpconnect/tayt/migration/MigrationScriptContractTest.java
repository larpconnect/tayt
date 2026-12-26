package org.larpconnect.tayt.migration;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableList;
import com.google.common.io.Resources;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

final class MigrationScriptContractTest {
  private static final String V2_RESOURCE_PATH =
      "db/migration/V2__create_identity_and_oauth_tables.sql";
  private static final Pattern SEQUENTIAL_ID_PATTERN =
      Pattern.compile(
          "\\b(SMALLSERIAL|SERIAL|BIGSERIAL)\\b|"
              + "GENERATED\\s+(ALWAYS|BY\\s+DEFAULT)\\s+AS\\s+IDENTITY",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern GOOGLE_SEED_UUID_PATTERN =
      Pattern.compile("'([0-9a-f-]{36})'::uuid,\\s*'google'", Pattern.CASE_INSENSITIVE);
  private static final ImmutableList<String> USER_TABLES =
      ImmutableList.of(
          "tayt_user.users",
          "tayt_user.user_profiles",
          "tayt_user.user_emails",
          "tayt_user.user_email_verifications",
          "tayt_user.user_primary_emails");
  private static final ImmutableList<String> ADMIN_TABLES =
      ImmutableList.of(
          "tayt_admin.oauth_providers",
          "tayt_admin.oauth_identities",
          "tayt_admin.oauth_authorization_requests",
          "tayt_admin.user_sessions");

  private static final Pattern USER_EMAILS_SELECT_POLICY_PATTERN =
      Pattern.compile(
          "CREATE\\s+POLICY\\s+user_emails_user_select\\s+"
              + "ON\\s+tayt_user\\.user_emails\\s+"
              + "FOR\\s+SELECT\\s+"
              + "TO\\s+tayt_user\\s+"
              + "USING\\s*\\(user_id\\s*=\\s*"
              + "nullif\\(current_setting\\('tayt\\.current_user_id',\\s*true\\),"
              + "\\s*''\\)::uuid\\);",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern REVOKE_USER_MUTATIONS_PATTERN =
      Pattern.compile(
          "REVOKE\\s+INSERT,\\s*UPDATE,\\s*DELETE\\s+"
              + "ON\\s+tayt_user\\.users,\\s*tayt_user\\.user_emails,"
              + "\\s*tayt_user\\.user_email_verifications\\s+"
              + "FROM\\s+tayt_user;",
          Pattern.CASE_INSENSITIVE);

  @Test
  void v2Migration_schemaTables_declaresAllNineTablesWithoutSequentialIds() throws IOException {
    var sql = loadV2Sql();

    for (var table : USER_TABLES) {
      assertThat(sql).contains("CREATE TABLE " + table + " (");
    }
    for (var table : ADMIN_TABLES) {
      assertThat(sql).contains("CREATE TABLE " + table + " (");
    }
    assertThat(SEQUENTIAL_ID_PATTERN.matcher(sql).find()).isFalse();
  }

  @Test
  void v2Migration_constraints_enforcesUuidVersionsCompositeFkAndHashLengths() throws IOException {
    var sql = loadV2Sql();

    assertThat(sql)
        .contains("uuid_extract_version(id) = 7")
        .contains("uuid_extract_version(public_id) = 4")
        .contains("UNIQUE (user_id, id)")
        .contains("FOREIGN KEY (user_id, user_email_id)")
        .contains("REFERENCES tayt_user.user_emails (user_id, id)")
        .contains("UNIQUE (provider_id, subject)")
        .contains("octet_length(state_hash) = 32")
        .contains("browser_binding_hash BYTEA NOT NULL")
        .contains("octet_length(browser_binding_hash) = 32")
        .contains("octet_length(token_hash) = 32");
  }

  @Test
  void v2Migration_googleProviderSeed_insertsDeterministicValidUuidV7() throws IOException {
    var sql = loadV2Sql();
    var matcher = GOOGLE_SEED_UUID_PATTERN.matcher(sql);

    assertThat(matcher.find()).isTrue();
    var seedUuid = UUID.fromString(matcher.group(1));
    assertThat(seedUuid.version()).isEqualTo(7);
    assertThat(seedUuid.variant()).isEqualTo(2);
    assertThat(sql)
        .contains("'https://accounts.google.com'")
        .contains("'Google'")
        .contains("TIMESTAMPTZ '2026-12-25T00:00:00Z'");
  }

  @Test
  void v2Migration_rowLevelSecurity_enforcesForcedRlsWithoutAdminGrants() throws IOException {
    var sql = loadV2Sql();

    for (var table : USER_TABLES) {
      assertThat(sql)
          .contains("ALTER TABLE " + table + " ENABLE ROW LEVEL SECURITY;")
          .contains("ALTER TABLE " + table + " FORCE ROW LEVEL SECURITY;");
    }
    assertThat(sql)
        .contains("TO tayt, tayt_admin")
        .contains("TO tayt_user")
        .contains("nullif(current_setting('tayt.current_user_id', true), '')::uuid")
        .doesNotContainIgnoringCase("GRANT ");
  }

  @Test
  void v2Migration_userRolePolicies_restrictsEmailMutationsAndKeepsProfileWritable()
      throws IOException {
    var sql = loadV2Sql();

    assertThat(USER_EMAILS_SELECT_POLICY_PATTERN.matcher(sql).find()).isTrue();
    assertThat(REVOKE_USER_MUTATIONS_PATTERN.matcher(sql).find()).isTrue();
    assertThat(sql)
        .doesNotContain("user_emails_user_all")
        .doesNotContainIgnoringCase("FROM tayt_admin")
        .contains("CREATE POLICY user_profiles_user_all")
        .contains("CREATE POLICY user_primary_emails_user_all");
  }

  @Test
  void v2Migration_adminTables_declaresSupportingIndexes() throws IOException {
    var sql = loadV2Sql();

    assertThat(sql)
        .contains("ON tayt_admin.oauth_identities (user_id)")
        .contains("ON tayt_admin.oauth_authorization_requests (expires_at)")
        .contains("ON tayt_admin.user_sessions (user_id)")
        .contains("ON tayt_admin.user_sessions (expires_at)");
  }

  private String loadV2Sql() throws IOException {
    return Resources.toString(Resources.getResource(V2_RESOURCE_PATH), UTF_8);
  }
}
