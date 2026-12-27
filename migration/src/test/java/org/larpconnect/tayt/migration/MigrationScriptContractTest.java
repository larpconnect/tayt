package org.larpconnect.tayt.migration;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import com.google.common.io.Resources;
import java.io.IOException;
import java.util.UUID;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

final class MigrationScriptContractTest {
  private static final String V2_RESOURCE_PATH =
      "db/migration/V2__create_identity_and_oauth_tables.sql";
  private static final String V3_RESOURCE_PATH =
      "db/migration/V3__add_profile_details_and_onboarding.sql";
  private static final String V4_RESOURCE_PATH = "db/migration/V4__add_user_session_factors.sql";
  private static final Pattern SQL_LINE_COMMENT_PATTERN = Pattern.compile("(?m)--.*$");
  private static final Pattern SEQUENTIAL_ID_PATTERN =
      Pattern.compile(
          "\\b(SMALLSERIAL|SERIAL|BIGSERIAL)\\b|"
              + "GENERATED\\s+(ALWAYS|BY\\s+DEFAULT)\\s+AS\\s+IDENTITY",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern NULLABLE_COLUMN_PATTERN =
      Pattern.compile(
          "\\b(UUID|TEXT|TIMESTAMPTZ|INTEGER|BOOLEAN|BYTEA)\\s+NULL\\b", Pattern.CASE_INSENSITIVE);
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
  private static final ImmutableList<String> V3_TABLES =
      ImmutableList.of(
          "tayt_admin.user_onboarding_completions",
          "tayt_admin.pronoun_presets",
          "tayt_user.user_profile_pronouns",
          "tayt_user.user_profile_backgrounds");
  private static final ImmutableList<String> V3_RLS_TABLES =
      ImmutableList.of(
          "tayt_admin.user_onboarding_completions",
          "tayt_user.user_profile_pronouns",
          "tayt_user.user_profile_backgrounds");
  private static final ImmutableList<String> EXPECTED_PRONOUN_PRESETS =
      ImmutableList.of(
          "he/him", "she/her", "they/them", "she/they", "he/they", "xe/xem/xyr", "ask", "any");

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
  private static final Pattern USER_CASCADE_PK_PATTERN =
      Pattern.compile(
          "user_id\\s+UUID\\s+PRIMARY\\s+KEY\\s+"
              + "REFERENCES\\s+tayt_user\\.users\\s*\\(id\\)\\s+ON\\s+DELETE\\s+CASCADE",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern BACKGROUND_TRIMMED_LENGTH_PATTERN =
      Pattern.compile(
          "CHECK\\s*\\(\\s*background\\s*=\\s*btrim\\(background\\)\\s+"
              + "AND\\s+length\\(background\\)\\s*>\\s*0\\s+"
              + "AND\\s+length\\(background\\)\\s*<=\\s*2000\\s*\\)",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern PRONOUN_PRESET_SEED_PATTERN =
      Pattern.compile(
          "'([0-9a-f-]{36})'::uuid,\\s*'([^']+)',\\s*(\\d+),\\s*"
              + "TIMESTAMPTZ\\s+'2026-12-26T00:00:00Z'",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern GRANT_STATEMENT_PATTERN =
      Pattern.compile("\\bGRANT\\s+[^;]+;", Pattern.CASE_INSENSITIVE);
  private static final Pattern ADMIN_ALL_POLICY_PATTERN =
      Pattern.compile(
          "CREATE\\s+POLICY\\s+\\w+_admin_all\\s+"
              + "ON\\s+(tayt_(?:admin|user)\\.\\w+)\\s+"
              + "FOR\\s+ALL\\s+"
              + "TO\\s+tayt,\\s*tayt_admin\\s+"
              + "USING\\s*\\(true\\)\\s+"
              + "WITH\\s+CHECK\\s*\\(true\\);",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern ONBOARDING_USER_SELECT_POLICY_PATTERN =
      Pattern.compile(
          "CREATE\\s+POLICY\\s+user_onboarding_completions_user_select\\s+"
              + "ON\\s+tayt_admin\\.user_onboarding_completions\\s+"
              + "FOR\\s+SELECT\\s+"
              + "TO\\s+tayt_user\\s+"
              + "USING\\s*\\(user_id\\s*=\\s*"
              + "nullif\\(current_setting\\('tayt\\.current_user_id',\\s*true\\),"
              + "\\s*''\\)::uuid\\);",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern PROFILE_PRONOUNS_USER_ALL_POLICY_PATTERN =
      Pattern.compile(
          "CREATE\\s+POLICY\\s+user_profile_pronouns_user_all\\s+"
              + "ON\\s+tayt_user\\.user_profile_pronouns\\s+"
              + "FOR\\s+ALL\\s+"
              + "TO\\s+tayt_user\\s+"
              + "USING\\s*\\(user_id\\s*=\\s*"
              + "nullif\\(current_setting\\('tayt\\.current_user_id',\\s*true\\),"
              + "\\s*''\\)::uuid\\)\\s+"
              + "WITH\\s+CHECK\\s*\\(user_id\\s*=\\s*"
              + "nullif\\(current_setting\\('tayt\\.current_user_id',\\s*true\\),"
              + "\\s*''\\)::uuid\\);",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern PROFILE_BACKGROUNDS_USER_ALL_POLICY_PATTERN =
      Pattern.compile(
          "CREATE\\s+POLICY\\s+user_profile_backgrounds_user_all\\s+"
              + "ON\\s+tayt_user\\.user_profile_backgrounds\\s+"
              + "FOR\\s+ALL\\s+"
              + "TO\\s+tayt_user\\s+"
              + "USING\\s*\\(user_id\\s*=\\s*"
              + "nullif\\(current_setting\\('tayt\\.current_user_id',\\s*true\\),"
              + "\\s*''\\)::uuid\\)\\s+"
              + "WITH\\s+CHECK\\s*\\(user_id\\s*=\\s*"
              + "nullif\\(current_setting\\('tayt\\.current_user_id',\\s*true\\),"
              + "\\s*''\\)::uuid\\);",
          Pattern.CASE_INSENSITIVE);

  @Test
  void v2Migration_schemaTables_declaresAllNineTablesWithoutSequentialIds() throws IOException {
    var sql = loadSql(V2_RESOURCE_PATH);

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
    var sql = loadSql(V2_RESOURCE_PATH);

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
    var sql = loadSql(V2_RESOURCE_PATH);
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
    var sql = loadSql(V2_RESOURCE_PATH);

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
    var sql = loadSql(V2_RESOURCE_PATH);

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
    var sql = loadSql(V2_RESOURCE_PATH);

    assertThat(sql)
        .contains("ON tayt_admin.oauth_identities (user_id)")
        .contains("ON tayt_admin.oauth_authorization_requests (expires_at)")
        .contains("ON tayt_admin.user_sessions (user_id)")
        .contains("ON tayt_admin.user_sessions (expires_at)");
  }

  @Test
  void v3Migration_schemaTables_declaresAllFourTablesWithoutSequentialIdsOrNullableColumns()
      throws IOException {
    var sql = stripLineComments(loadSql(V3_RESOURCE_PATH));

    for (var table : V3_TABLES) {
      assertThat(sql).contains("CREATE TABLE " + table + " (");
    }
    assertThat(SEQUENTIAL_ID_PATTERN.matcher(sql).find()).isFalse();
    assertThat(NULLABLE_COLUMN_PATTERN.matcher(sql).find()).isFalse();
    assertThat(sql)
        .contains("completed_at TIMESTAMPTZ NOT NULL")
        .contains("label TEXT NOT NULL UNIQUE")
        .contains("sort_order INTEGER NOT NULL UNIQUE")
        .contains("created_at TIMESTAMPTZ NOT NULL")
        .contains("pronouns TEXT NOT NULL")
        .contains("background TEXT NOT NULL")
        .contains("updated_at TIMESTAMPTZ NOT NULL");
  }

  @Test
  void v3Migration_constraints_enforcesUuidV7TrimmedLengthsSortOrderAndCascadingFks()
      throws IOException {
    var sql = stripLineComments(loadSql(V3_RESOURCE_PATH));

    assertThat(USER_CASCADE_PK_PATTERN.matcher(sql).results().count()).isEqualTo(3);
    assertThat(sql)
        .contains("CHECK (uuid_extract_version(id) IS NOT NULL AND uuid_extract_version(id) = 7)")
        .contains("CHECK (label = btrim(label) AND length(label) > 0 AND length(label) <= 100)")
        .contains("CHECK (sort_order > 0)")
        .contains(
            "CHECK (pronouns = btrim(pronouns) AND length(pronouns) > 0 AND length(pronouns) <="
                + " 100)");
    assertThat(BACKGROUND_TRIMMED_LENGTH_PATTERN.matcher(sql).find()).isTrue();
  }

  @Test
  void v3Migration_pronounPresetSeeds_insertsEightDeterministicValidUuidV7RowsInOrder()
      throws IOException {
    var sql = stripLineComments(loadSql(V3_RESOURCE_PATH));
    var matcher = PRONOUN_PRESET_SEED_PATTERN.matcher(sql);
    var seedUuids = ImmutableSet.<UUID>builder();
    var labels = ImmutableList.<String>builder();
    var sortOrders = ImmutableList.<Integer>builder();

    while (matcher.find()) {
      var seedUuid = UUID.fromString(matcher.group(1));
      assertThat(seedUuid.version()).isEqualTo(7);
      assertThat(seedUuid.variant()).isEqualTo(2);
      seedUuids.add(seedUuid);
      labels.add(matcher.group(2));
      sortOrders.add(Integer.valueOf(matcher.group(3)));
    }

    assertThat(seedUuids.build()).hasSize(8);
    assertThat(labels.build()).containsExactlyElementsOf(EXPECTED_PRONOUN_PRESETS);
    assertThat(sortOrders.build()).containsExactly(1, 2, 3, 4, 5, 6, 7, 8);
  }

  @Test
  void v3Migration_adminGrants_grantsSelectOnlyOnOnboardingAndPronounPresetsToUserRole()
      throws IOException {
    var sql = stripLineComments(loadSql(V3_RESOURCE_PATH));
    var grants = GRANT_STATEMENT_PATTERN.matcher(sql).results().map(MatchResult::group).toList();

    assertThat(grants)
        .containsExactly(
            "GRANT SELECT ON tayt_admin.user_onboarding_completions TO tayt_user;",
            "GRANT SELECT ON tayt_admin.pronoun_presets TO tayt_user;");
  }

  @Test
  void v3Migration_rowLevelSecurity_enforcesForcedRlsOnAllUserScopedTablesOnly()
      throws IOException {
    var sql = stripLineComments(loadSql(V3_RESOURCE_PATH));

    for (var table : V3_RLS_TABLES) {
      assertThat(sql)
          .contains("ALTER TABLE " + table + " ENABLE ROW LEVEL SECURITY;")
          .contains("ALTER TABLE " + table + " FORCE ROW LEVEL SECURITY;");
    }
    assertThat(sql)
        .doesNotContain("ALTER TABLE tayt_admin.pronoun_presets ENABLE ROW LEVEL SECURITY")
        .doesNotContain("ALTER TABLE tayt_admin.pronoun_presets FORCE ROW LEVEL SECURITY")
        .doesNotContain("user_onboarding_completions_user_all");

    var adminPolicyTables =
        ADMIN_ALL_POLICY_PATTERN.matcher(sql).results().map(match -> match.group(1)).toList();
    assertThat(adminPolicyTables).containsExactlyElementsOf(V3_RLS_TABLES);
    assertThat(ONBOARDING_USER_SELECT_POLICY_PATTERN.matcher(sql).find()).isTrue();
    assertThat(PROFILE_PRONOUNS_USER_ALL_POLICY_PATTERN.matcher(sql).find()).isTrue();
    assertThat(PROFILE_BACKGROUNDS_USER_ALL_POLICY_PATTERN.matcher(sql).find()).isTrue();
  }

  @Test
  void v4Migration_sessionFactors_enforcesCascadingFkNotNullConstraintsAndZeroGrants()
      throws IOException {
    var sql = stripLineComments(loadSql(V4_RESOURCE_PATH));

    assertThat(sql)
        .contains("CREATE TABLE tayt_admin.user_session_factors (")
        .contains("token_hash BYTEA NOT NULL")
        .contains("REFERENCES tayt_admin.user_sessions (token_hash) ON DELETE CASCADE")
        .contains("factor TEXT NOT NULL")
        .contains("issued_at TIMESTAMPTZ NOT NULL")
        .contains("PRIMARY KEY (token_hash, factor)")
        .contains("CHECK (octet_length(token_hash) = 32)")
        .contains("CHECK (factor = btrim(factor) AND length(factor) > 0 AND length(factor) <= 100)")
        .doesNotContainIgnoringCase("GRANT ");
    assertThat(SEQUENTIAL_ID_PATTERN.matcher(sql).find()).isFalse();
    assertThat(NULLABLE_COLUMN_PATTERN.matcher(sql).find()).isFalse();
  }

  private String loadSql(String resourcePath) throws IOException {
    return Resources.toString(Resources.getResource(resourcePath), UTF_8);
  }

  private String stripLineComments(String sql) {
    return SQL_LINE_COMMENT_PATTERN.matcher(sql).replaceAll("");
  }
}
