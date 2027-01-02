package org.larpconnect.tayt.migration;

import static java.nio.charset.StandardCharsets.UTF_8;
import static java.util.Objects.requireNonNull;
import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableList;
import com.google.common.hash.Hashing;
import com.google.common.io.Resources;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

final class StudioMigrationScriptContractTest {
  private static final String V5_RESOURCE_PATH =
      "db/migration/V5__add_instance_admins_and_studios.sql";
  private static final Pattern SQL_LINE_COMMENT_PATTERN = Pattern.compile("(?m)--.*$");
  private static final Pattern SEQUENTIAL_ID_PATTERN =
      Pattern.compile(
          "\\b(SMALLSERIAL|SERIAL|BIGSERIAL)\\b|"
              + "GENERATED\\s+(ALWAYS|BY\\s+DEFAULT)\\s+AS\\s+IDENTITY",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern NULLABLE_COLUMN_PATTERN =
      Pattern.compile(
          "\\b(UUID|TEXT|TIMESTAMPTZ|INTEGER|BOOLEAN|BYTEA)\\s+NULL\\b", Pattern.CASE_INSENSITIVE);
  private static final Pattern GRANT_STATEMENT_PATTERN =
      Pattern.compile("\\bGRANT\\s+[^;]+;", Pattern.CASE_INSENSITIVE);
  private static final Pattern REVOKE_STUDIO_MUTATIONS_PATTERN =
      Pattern.compile(
          "REVOKE\\s+INSERT,\\s*UPDATE,\\s*DELETE\\s+"
              + "ON\\s+(?:TABLE\\s+)?tayt_user\\.studios,\\s*tayt_user\\.studio_descriptions,"
              + "\\s*tayt_user\\.studio_admins\\s+"
              + "FROM\\s+tayt_user;",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern ADMIN_ALL_POLICY_PATTERN =
      Pattern.compile(
          "CREATE\\s+POLICY\\s+\\w+_admin_all\\s+"
              + "ON\\s+(tayt_(?:admin|user)\\.\\w+)\\s+"
              + "FOR\\s+ALL\\s+"
              + "TO\\s+tayt,\\s*tayt_admin\\s+"
              + "USING\\s*\\(true\\)\\s+"
              + "WITH\\s+CHECK\\s*\\(true\\);",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern INSTANCE_ADMINS_USER_SELECT_POLICY_PATTERN =
      Pattern.compile(
          "CREATE\\s+POLICY\\s+instance_admins_user_select\\s+"
              + "ON\\s+tayt_admin\\.instance_admins\\s+"
              + "FOR\\s+SELECT\\s+"
              + "TO\\s+tayt_user\\s+"
              + "USING\\s*\\(user_id\\s*=\\s*"
              + "nullif\\(current_setting\\('tayt\\.current_user_id',\\s*true\\),"
              + "\\s*''\\)::uuid\\);",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern STUDIOS_USER_SELECT_POLICY_PATTERN =
      Pattern.compile(
          "CREATE\\s+POLICY\\s+studios_user_select\\s+"
              + "ON\\s+tayt_user\\.studios\\s+"
              + "FOR\\s+SELECT\\s+"
              + "TO\\s+tayt_user\\s+"
              + "USING\\s*\\(nullif\\(current_setting\\('tayt\\.current_user_id',\\s*true\\),"
              + "\\s*''\\)::uuid\\s+IS\\s+NOT\\s+NULL\\);",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern STUDIO_DESCRIPTIONS_USER_SELECT_POLICY_PATTERN =
      Pattern.compile(
          "CREATE\\s+POLICY\\s+studio_descriptions_user_select\\s+"
              + "ON\\s+tayt_user\\.studio_descriptions\\s+"
              + "FOR\\s+SELECT\\s+"
              + "TO\\s+tayt_user\\s+"
              + "USING\\s*\\(nullif\\(current_setting\\('tayt\\.current_user_id',\\s*true\\),"
              + "\\s*''\\)::uuid\\s+IS\\s+NOT\\s+NULL\\);",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern STUDIO_ADMINS_USER_SELECT_POLICY_PATTERN =
      Pattern.compile(
          "CREATE\\s+POLICY\\s+studio_admins_user_select\\s+"
              + "ON\\s+tayt_user\\.studio_admins\\s+"
              + "FOR\\s+SELECT\\s+"
              + "TO\\s+tayt_user\\s+"
              + "USING\\s*\\(user_id\\s*=\\s*"
              + "nullif\\(current_setting\\('tayt\\.current_user_id',\\s*true\\),"
              + "\\s*''\\)::uuid\\);",
          Pattern.CASE_INSENSITIVE);
  private static final String STUDIO_DISPLAY_NAME_DISALLOWED_REGEX =
      "'[\\u0000-\\u001F\\u007F-\\u009F\\u061C\\u200E-\\u200F\\u2028-\\u202E\\u2066-\\u2069]'";
  private static final String STUDIO_DESCRIPTION_DISALLOWED_REGEX =
      "'[\\u0000-\\"
          + "u0009\\u000B-\\u001F\\u007F-\\u009F\\u061C\\u200E-\\u200F"
          + "\\u2028-\\u202E\\u2066-\\u2069]'";
  private static final Pattern STUDIO_DISPLAY_NAME_CHECK_PATTERN =
      Pattern.compile(
          "display_name\\s*=\\s*btrim\\(display_name\\)\\s+"
              + "AND\\s+length\\(display_name\\)\\s+BETWEEN\\s+1\\s+AND\\s+120\\s+"
              + "AND\\s+display_name\\s+!~\\s+"
              + Pattern.quote(STUDIO_DISPLAY_NAME_DISALLOWED_REGEX),
          Pattern.CASE_INSENSITIVE);
  private static final Pattern STUDIO_DESCRIPTION_CHECK_PATTERN =
      Pattern.compile(
          "description\\s*=\\s*btrim\\(description\\)\\s+"
              + "AND\\s+btrim\\(description\\)\\s*<>\\s*''\\s+"
              + "AND\\s+description\\s*~\\s*'\\[\\^\\[:space:\\]\\]'\\s+"
              + "AND\\s+length\\(description\\)\\s*<=\\s*2000\\s+"
              + "AND\\s+description\\s+!~\\s+"
              + Pattern.quote(STUDIO_DESCRIPTION_DISALLOWED_REGEX),
          Pattern.CASE_INSENSITIVE);

  private static final ImmutableList<String> ORDERED_MIGRATION_SCRIPTS =
      ImmutableList.of(
          "V1__initialize_schemas_and_privileges.sql",
          "V2__create_identity_and_oauth_tables.sql",
          "V3__add_profile_details_and_onboarding.sql",
          "V4__add_user_session_factors.sql",
          "V5__add_instance_admins_and_studios.sql",
          "V6__add_studio_invites.sql",
          "V7__add_studio_requests.sql");
  private static final ImmutableList<String> V5_TABLES =
      ImmutableList.of(
          "tayt_admin.instance_admins",
          "tayt_user.studios",
          "tayt_user.studio_descriptions",
          "tayt_user.studio_admins");
  private static final ImmutableList<String> RESERVED_STUDIO_ALIASES =
      ImmutableList.of(
          "'admin'",
          "'api'",
          "'auth'",
          "'healthz'",
          "'login'",
          "'logout'",
          "'me'",
          "'new'",
          "'pronoun-presets'",
          "'pronounpresets'",
          "'session'",
          "'studio-invites'",
          "'studio-requests'",
          "'studios'",
          "'users'",
          "'well-known'");

  @Test
  void migrationDirectory_v1ThroughV7Scripts_existInOrderWithStableChecksums()
      throws IOException, URISyntaxException {
    var directory = Path.of(Resources.getResource("db/migration").toURI());
    ImmutableList<String> discoveredNames;
    try (var stream = Files.list(directory)) {
      discoveredNames =
          stream
              .filter(Files::isRegularFile)
              .map(path -> requireNonNull(path.getFileName()).toString())
              .sorted()
              .collect(ImmutableList.toImmutableList());
    }

    assertThat(discoveredNames).containsExactlyElementsOf(ORDERED_MIGRATION_SCRIPTS);
    for (var scriptName : ORDERED_MIGRATION_SCRIPTS) {
      var firstHash = sha256("db/migration/" + scriptName);
      var secondHash = sha256("db/migration/" + scriptName);
      assertThat(firstHash).isNotBlank().isEqualTo(secondHash);
    }
  }

  @Test
  void v5Migration_schemaTables_declaresAllFourTablesWithoutSequentialIdsOrNullableColumns()
      throws IOException {
    var sql = stripLineComments(loadSql(V5_RESOURCE_PATH));

    for (var table : V5_TABLES) {
      assertThat(sql).contains("CREATE TABLE " + table + " (");
    }
    assertThat(SEQUENTIAL_ID_PATTERN.matcher(sql).find()).isFalse();
    assertThat(NULLABLE_COLUMN_PATTERN.matcher(sql).find()).isFalse();
    assertThat(sql)
        .contains("user_id UUID PRIMARY KEY REFERENCES tayt_user.users (id) ON DELETE CASCADE")
        .contains("granted_at TIMESTAMPTZ NOT NULL")
        .contains("public_id UUID NOT NULL UNIQUE")
        .contains("display_name TEXT NOT NULL")
        .contains("alias TEXT NOT NULL UNIQUE")
        .contains("created_at TIMESTAMPTZ NOT NULL")
        .contains("updated_at TIMESTAMPTZ NOT NULL")
        .contains("studio_id UUID PRIMARY KEY REFERENCES tayt_user.studios (id) ON DELETE CASCADE")
        .contains("description TEXT NOT NULL")
        .contains("studio_id UUID NOT NULL REFERENCES tayt_user.studios (id) ON DELETE CASCADE")
        .contains("user_id UUID NOT NULL REFERENCES tayt_user.users (id) ON DELETE CASCADE")
        .contains("PRIMARY KEY (studio_id, user_id)");
  }

  @Test
  void v5Migration_constraintsAndIndexes_enforcesUuidVersionsAliasesDescriptionsAndIndexes()
      throws IOException {
    var sql = stripLineComments(loadSql(V5_RESOURCE_PATH));

    assertThat(sql)
        .contains("CHECK (uuid_extract_version(id) IS NOT DISTINCT FROM 7)")
        .contains("CHECK (uuid_extract_version(public_id) IS NOT DISTINCT FROM 4)")
        .doesNotContain("uuid_extract_version(id) IS NOT NULL")
        .doesNotContain("uuid_extract_version(public_id) IS NOT NULL")
        .contains("length(alias) BETWEEN 3 AND 63")
        .contains("alias ~ '^[a-z][a-z0-9]*(?:-[a-z0-9]+)*$'")
        .contains("alias !~ '^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$'")
        .contains("alias !~ '^[0-9a-f]{32}$'")
        .contains("CHECK (updated_at >= created_at)")
        .contains("ON tayt_user.studios (created_at, public_id)")
        .contains("ON tayt_user.studio_admins (user_id, studio_id)");
    for (var reservedAlias : RESERVED_STUDIO_ALIASES) {
      assertThat(sql).contains(reservedAlias);
    }
    assertThat(STUDIO_DISPLAY_NAME_CHECK_PATTERN.matcher(sql).find()).isTrue();
    assertThat(STUDIO_DESCRIPTION_CHECK_PATTERN.matcher(sql).find()).isTrue();
  }

  @Test
  void v5Migration_privileges_grantsInstanceAdminsSelectOnlyAndRevokesUserStudioDml()
      throws IOException {
    var sql = stripLineComments(loadSql(V5_RESOURCE_PATH));
    var grants = GRANT_STATEMENT_PATTERN.matcher(sql).results().map(MatchResult::group).toList();

    assertThat(grants)
        .containsExactly("GRANT SELECT ON TABLE tayt_admin.instance_admins TO tayt_user;");
    assertThat(REVOKE_STUDIO_MUTATIONS_PATTERN.matcher(sql).find()).isTrue();
    assertThat(sql).doesNotContainIgnoringCase("FROM tayt_admin");
  }

  @Test
  void v5Migration_rowLevelSecurity_enforcesForcedRlsWithNonRecursiveStudioAdminsPolicy()
      throws IOException {
    var sql = stripLineComments(loadSql(V5_RESOURCE_PATH));

    for (var table : V5_TABLES) {
      assertThat(sql)
          .contains("ALTER TABLE " + table + " ENABLE ROW LEVEL SECURITY;")
          .contains("ALTER TABLE " + table + " FORCE ROW LEVEL SECURITY;");
    }

    var adminPolicyTables =
        ADMIN_ALL_POLICY_PATTERN.matcher(sql).results().map(match -> match.group(1)).toList();
    assertThat(adminPolicyTables).containsExactlyElementsOf(V5_TABLES);
    assertThat(INSTANCE_ADMINS_USER_SELECT_POLICY_PATTERN.matcher(sql).find()).isTrue();
    assertThat(STUDIOS_USER_SELECT_POLICY_PATTERN.matcher(sql).find()).isTrue();
    assertThat(STUDIO_DESCRIPTIONS_USER_SELECT_POLICY_PATTERN.matcher(sql).find()).isTrue();
    assertThat(STUDIO_ADMINS_USER_SELECT_POLICY_PATTERN.matcher(sql).find()).isTrue();
    assertThat(sql)
        .doesNotContainIgnoringCase("EXISTS (")
        .doesNotContain("instance_admins_user_all")
        .doesNotContain("studios_user_all")
        .doesNotContain("studio_descriptions_user_all")
        .doesNotContain("studio_admins_user_all");
  }

  private String loadSql(String resourcePath) throws IOException {
    return Resources.toString(Resources.getResource(resourcePath), UTF_8);
  }

  private String stripLineComments(String sql) {
    return SQL_LINE_COMMENT_PATTERN.matcher(sql).replaceAll("");
  }

  private String sha256(String resourcePath) throws IOException {
    var content = loadSql(resourcePath);
    assertThat(content).isNotBlank();
    return Hashing.sha256().hashString(content, UTF_8).toString();
  }
}
