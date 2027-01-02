package org.larpconnect.tayt.migration;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableList;
import com.google.common.io.Resources;
import java.io.IOException;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

final class StudioRequestMigrationScriptContractTest {
  private static final String V7_RESOURCE_PATH = "db/migration/V7__add_studio_requests.sql";
  private static final Pattern SQL_LINE_COMMENT_PATTERN = Pattern.compile("(?m)--.*$");
  private static final Pattern SEQUENTIAL_ID_PATTERN =
      Pattern.compile(
          "\\b(SMALLSERIAL|SERIAL|BIGSERIAL)\\b|"
              + "GENERATED\\s+(ALWAYS|BY\\s+DEFAULT)\\s+AS\\s+IDENTITY",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern NULLABLE_COLUMN_PATTERN =
      Pattern.compile(
          "\\b(UUID|TEXT|TIMESTAMPTZ|INTEGER|BOOLEAN|BYTEA)\\s+NULL\\b", Pattern.CASE_INSENSITIVE);
  private static final Pattern CREATE_TABLE_BLOCK_PATTERN =
      Pattern.compile(
          "(?ms)CREATE\\s+TABLE\\s+(tayt_(?:admin|user)\\.\\w+)\\s*\\(\\n(.*?)\\n\\);",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern COLUMN_DECLARATION_PATTERN =
      Pattern.compile(
          "^[a-z][a-z0-9_]*\\s+(?:UUID|BYTEA|TEXT|TIMESTAMPTZ|INTEGER|BOOLEAN)\\b.*$",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern NON_NULL_OR_PK_PATTERN =
      Pattern.compile("\\b(?:PRIMARY\\s+KEY|NOT\\s+NULL)\\b", Pattern.CASE_INSENSITIVE);
  private static final Pattern ON_DELETE_CASCADE_PATTERN =
      Pattern.compile("\\bON\\s+DELETE\\s+CASCADE\\b", Pattern.CASE_INSENSITIVE);
  private static final Pattern ON_DELETE_RESTRICT_PATTERN =
      Pattern.compile("\\bON\\s+DELETE\\s+RESTRICT\\b", Pattern.CASE_INSENSITIVE);
  private static final Pattern BACKFILL_RESERVED_ALIASES_PATTERN =
      Pattern.compile(
          "INSERT\\s+INTO\\s+tayt_admin\\.reserved_studio_aliases\\s*\\(\\s*alias\\s*\\)\\s+"
              + "SELECT\\s+alias\\s+FROM\\s+tayt_user\\.studios;",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern STUDIOS_RESERVED_ALIAS_FK_PATTERN =
      Pattern.compile(
          "ALTER\\s+TABLE\\s+tayt_user\\.studios\\s+"
              + "ADD\\s+CONSTRAINT\\s+studios_alias_reserved_fk\\s+"
              + "FOREIGN\\s+KEY\\s*\\(\\s*alias\\s*\\)\\s+"
              + "REFERENCES\\s+tayt_admin\\.reserved_studio_aliases\\s*\\(\\s*alias\\s*\\)\\s+"
              + "ON\\s+DELETE\\s+RESTRICT;",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern GRANT_STATEMENT_PATTERN =
      Pattern.compile("\\bGRANT\\s+[^;]+;", Pattern.CASE_INSENSITIVE);
  private static final Pattern CREATE_POLICY_PATTERN =
      Pattern.compile("\\bCREATE\\s+POLICY\\s+(\\w+)\\b", Pattern.CASE_INSENSITIVE);
  private static final Pattern ADMIN_ALL_POLICY_PATTERN =
      Pattern.compile(
          "CREATE\\s+POLICY\\s+(\\w+_admin_all)\\s+"
              + "ON\\s+(tayt_admin\\.\\w+)\\s+"
              + "FOR\\s+ALL\\s+"
              + "TO\\s+tayt,\\s*tayt_admin\\s+"
              + "USING\\s*\\(true\\)\\s+"
              + "WITH\\s+CHECK\\s*\\(true\\);",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern ROOT_USER_SELECT_POLICY_PATTERN =
      Pattern.compile(
          "CREATE\\s+POLICY\\s+studio_requests_user_select\\s+"
              + "ON\\s+tayt_admin\\.studio_requests\\s+"
              + "FOR\\s+SELECT\\s+"
              + "TO\\s+tayt_user\\s+"
              + "USING\\s*\\(requested_by_user_id\\s*=\\s*"
              + "nullif\\(current_setting\\('tayt\\.current_user_id',\\s*true\\),"
              + "\\s*''\\)::uuid\\);",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern CHILD_USER_SELECT_POLICY_PATTERN =
      Pattern.compile(
          "CREATE\\s+POLICY\\s+(\\w+_user_select)\\s+"
              + "ON\\s+(tayt_admin\\.\\w+)\\s+"
              + "FOR\\s+SELECT\\s+"
              + "TO\\s+tayt_user\\s+"
              + "USING\\s*\\(\\s*EXISTS\\s*\\(\\s*SELECT\\s+1\\s+"
              + "FROM\\s+tayt_admin\\.studio_requests\\s+sr\\s+"
              + "WHERE\\s+sr\\.id\\s*=\\s*request_id\\s+"
              + "AND\\s+sr\\.requested_by_user_id\\s*=\\s*"
              + "nullif\\(current_setting\\('tayt\\.current_user_id',\\s*true\\),"
              + "\\s*''\\)::uuid\\s*\\)\\s*\\);",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern USER_PAGINATION_INDEX_PATTERN =
      Pattern.compile(
          "CREATE\\s+INDEX\\s+idx_studio_requests_user_created_at_id\\s+"
              + "ON\\s+tayt_admin\\.studio_requests\\s*\\(\\s*requested_by_user_id,"
              + "\\s*created_at\\s+DESC,\\s*id\\s+DESC\\s*\\);",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern ADMIN_PAGINATION_INDEX_PATTERN =
      Pattern.compile(
          "CREATE\\s+INDEX\\s+idx_studio_requests_created_at_id\\s+"
              + "ON\\s+tayt_admin\\.studio_requests\\s*\\(\\s*created_at\\s+DESC,"
              + "\\s*id\\s+DESC\\s*\\);",
          Pattern.CASE_INSENSITIVE);
  private static final String SINGLE_LINE_DISALLOWED_REGEX =
      "'[\\u0000-\\u001F\\u007F-\\u009F\\u061C\\u200E-\\u200F\\u2028-\\u202E\\u2066-\\u2069]'";
  private static final String MULTILINE_DISALLOWED_REGEX =
      "'[\\u0000-\\"
          + "u0009\\u000B-\\u001F\\u007F-\\u009F\\u061C\\u200E-\\u200F"
          + "\\u2028-\\u202E\\u2066-\\u2069]'";
  private static final Pattern DISPLAY_NAME_CHECK_PATTERN =
      Pattern.compile(
          "CONSTRAINT\\s+studio_requests_display_name_check\\s+"
              + "CHECK\\s*\\(\\s*"
              + "display_name\\s*=\\s*btrim\\(display_name\\)\\s+"
              + "AND\\s+length\\(display_name\\)\\s+BETWEEN\\s+1\\s+AND\\s+120\\s+"
              + "AND\\s+display_name\\s+!~\\s+"
              + Pattern.quote(SINGLE_LINE_DISALLOWED_REGEX)
              + "\\s*\\)",
          Pattern.CASE_INSENSITIVE);

  private static final ImmutableList<String> V7_TABLES =
      ImmutableList.of(
          "tayt_admin.reserved_studio_aliases",
          "tayt_admin.studio_requests",
          "tayt_admin.studio_request_descriptions",
          "tayt_admin.studio_request_notes",
          "tayt_admin.studio_request_open_aliases",
          "tayt_admin.studio_request_approvals",
          "tayt_admin.studio_request_rejections",
          "tayt_admin.studio_request_shared_rejection_reasons",
          "tayt_admin.studio_request_cancellations",
          "tayt_admin.studio_request_approval_actors",
          "tayt_admin.studio_request_rejection_actors",
          "tayt_admin.studio_request_private_rejection_reasons");
  private static final ImmutableList<String> V7_REQUESTER_READABLE_TABLES =
      ImmutableList.of(
          "tayt_admin.studio_requests",
          "tayt_admin.studio_request_descriptions",
          "tayt_admin.studio_request_notes",
          "tayt_admin.studio_request_open_aliases",
          "tayt_admin.studio_request_approvals",
          "tayt_admin.studio_request_rejections",
          "tayt_admin.studio_request_shared_rejection_reasons",
          "tayt_admin.studio_request_cancellations");
  private static final ImmutableList<String> V7_REQUESTER_CHILD_TABLES =
      ImmutableList.of(
          "tayt_admin.studio_request_descriptions",
          "tayt_admin.studio_request_notes",
          "tayt_admin.studio_request_open_aliases",
          "tayt_admin.studio_request_approvals",
          "tayt_admin.studio_request_rejections",
          "tayt_admin.studio_request_shared_rejection_reasons",
          "tayt_admin.studio_request_cancellations");
  private static final ImmutableList<String> V7_ADMIN_ONLY_TABLES =
      ImmutableList.of(
          "tayt_admin.reserved_studio_aliases",
          "tayt_admin.studio_request_approval_actors",
          "tayt_admin.studio_request_rejection_actors",
          "tayt_admin.studio_request_private_rejection_reasons");
  private static final ImmutableList<String> RESERVED_ALIAS_TOKENS =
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
  private static final int EXPECTED_TOTAL_COLUMNS = 27;

  @Test
  void v7Migration_schemaTables_declaresTwelveAdminTablesWithBackfillAndNotNullColumns()
      throws IOException {
    var sql = stripLineComments(loadSql(V7_RESOURCE_PATH));

    var declaredTables =
        CREATE_TABLE_BLOCK_PATTERN.matcher(sql).results().map(match -> match.group(1)).toList();
    assertThat(declaredTables).containsExactlyElementsOf(V7_TABLES);
    assertThat(sql)
        .doesNotContainIgnoringCase("CREATE TABLE tayt_user.")
        .doesNotContainIgnoringCase(" DEFAULT ")
        .doesNotContainIgnoringCase("COMMENT ON");
    assertThat(SEQUENTIAL_ID_PATTERN.matcher(sql).find()).isFalse();
    assertThat(NULLABLE_COLUMN_PATTERN.matcher(sql).find()).isFalse();

    var columnDeclarations = extractColumnDeclarations(sql);
    assertThat(columnDeclarations).hasSize(EXPECTED_TOTAL_COLUMNS);
    assertThat(columnDeclarations)
        .allSatisfy(line -> assertThat(NON_NULL_OR_PK_PATTERN.matcher(line).find()).isTrue());

    assertThat(BACKFILL_RESERVED_ALIASES_PATTERN.matcher(sql).find()).isTrue();
    assertThat(STUDIOS_RESERVED_ALIAS_FK_PATTERN.matcher(sql).find()).isTrue();
  }

  @Test
  void v7Migration_foreignKeys_enforcesRestrictAuditFksAndCascadeAggregateFks() throws IOException {
    var sql = stripLineComments(loadSql(V7_RESOURCE_PATH));

    assertThat(ON_DELETE_CASCADE_PATTERN.matcher(sql).results().count()).isEqualTo(10L);
    assertThat(ON_DELETE_RESTRICT_PATTERN.matcher(sql).results().count()).isEqualTo(6L);
    assertThat(sql)
        .contains(
            "requested_by_user_id UUID NOT NULL REFERENCES tayt_user.users (id) ON DELETE RESTRICT")
        .contains(
            "alias TEXT NOT NULL UNIQUE REFERENCES tayt_admin.reserved_studio_aliases (alias)"
                + " ON DELETE RESTRICT")
        .contains(
            "studio_id UUID NOT NULL UNIQUE REFERENCES tayt_user.studios (id) ON DELETE RESTRICT")
        .contains(
            "approved_by_user_id UUID NOT NULL REFERENCES tayt_user.users (id) ON DELETE RESTRICT")
        .contains(
            "rejected_by_user_id UUID NOT NULL REFERENCES tayt_user.users (id) ON DELETE RESTRICT")
        .contains(
            "request_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_request_approvals"
                + " (request_id) ON DELETE CASCADE")
        .contains(
            "request_id UUID PRIMARY KEY REFERENCES tayt_admin.studio_request_rejections"
                + " (request_id) ON DELETE CASCADE");
  }

  @Test
  void v7Migration_constraintsAndIndexes_enforcesUuidV7AliasesMultilineBoundsAndPaginationIndexes()
      throws IOException {
    var sql = stripLineComments(loadSql(V7_RESOURCE_PATH));

    assertThat(sql)
        .contains("CONSTRAINT studio_requests_id_uuidv7_check")
        .contains("CHECK (uuid_extract_version(id) IS NOT DISTINCT FROM 7)")
        .doesNotContain("uuid_extract_version(id) IS NOT NULL")
        .doesNotContain("E'[");
    assertThat(DISPLAY_NAME_CHECK_PATTERN.matcher(sql).find()).isTrue();
    assertThat(
            aliasCheckPattern("reserved_studio_aliases_alias_check", "alias").matcher(sql).find())
        .isTrue();
    assertThat(
            aliasCheckPattern("studio_requests_requested_alias_check", "requested_alias")
                .matcher(sql)
                .find())
        .isTrue();
    for (var token : RESERVED_ALIAS_TOKENS) {
      assertThat(sql).contains(token);
    }
    assertThat(
            multilineCheckPattern(
                    "studio_request_descriptions_description_check", "description", 2000)
                .matcher(sql)
                .find())
        .isTrue();
    assertThat(
            multilineCheckPattern("studio_request_notes_request_note_check", "request_note", 1000)
                .matcher(sql)
                .find())
        .isTrue();
    assertThat(
            multilineCheckPattern(
                    "studio_request_shared_rejection_reasons_shared_reason_check",
                    "shared_reason",
                    500)
                .matcher(sql)
                .find())
        .isTrue();
    assertThat(
            multilineCheckPattern(
                    "studio_request_private_rejection_reasons_private_reason_check",
                    "private_reason",
                    1000)
                .matcher(sql)
                .find())
        .isTrue();
    assertThat(USER_PAGINATION_INDEX_PATTERN.matcher(sql).find()).isTrue();
    assertThat(ADMIN_PAGINATION_INDEX_PATTERN.matcher(sql).find()).isTrue();
  }

  @Test
  void v7Migration_privileges_grantsSelectOnlyOnEightRequesterTablesAndZeroOnAdminOnlyTables()
      throws IOException {
    var sql = stripLineComments(loadSql(V7_RESOURCE_PATH));
    var grants = GRANT_STATEMENT_PATTERN.matcher(sql).results().map(MatchResult::group).toList();
    var expectedGrants =
        V7_REQUESTER_READABLE_TABLES.stream()
            .map(table -> "GRANT SELECT ON TABLE " + table + " TO tayt_user;")
            .collect(ImmutableList.toImmutableList());

    assertThat(grants).containsExactlyElementsOf(expectedGrants);
    for (var adminOnlyTable : V7_ADMIN_ONLY_TABLES) {
      assertThat(grants).noneMatch(grant -> grant.contains(adminOnlyTable));
    }
    assertThat(sql).doesNotContainIgnoringCase("REVOKE ");
  }

  @Test
  void v7Migration_rowLevelSecurity_enforcesForcedRlsOwnRowSelectAndAdminOnlyIsolation()
      throws IOException {
    var sql = stripLineComments(loadSql(V7_RESOURCE_PATH));

    for (var table : V7_TABLES) {
      assertThat(sql)
          .contains("ALTER TABLE " + table + " ENABLE ROW LEVEL SECURITY;")
          .contains("ALTER TABLE " + table + " FORCE ROW LEVEL SECURITY;");
    }

    var adminPolicyTables =
        ADMIN_ALL_POLICY_PATTERN.matcher(sql).results().map(match -> match.group(2)).toList();
    assertThat(adminPolicyTables).containsExactlyElementsOf(V7_TABLES);

    assertThat(ROOT_USER_SELECT_POLICY_PATTERN.matcher(sql).find()).isTrue();
    var childUserPolicyTables =
        CHILD_USER_SELECT_POLICY_PATTERN
            .matcher(sql)
            .results()
            .map(match -> match.group(2))
            .toList();
    assertThat(childUserPolicyTables).containsExactlyElementsOf(V7_REQUESTER_CHILD_TABLES);

    var allPolicies =
        CREATE_POLICY_PATTERN.matcher(sql).results().map(match -> match.group(1)).toList();
    assertThat(allPolicies)
        .hasSize(V7_TABLES.size() + V7_REQUESTER_READABLE_TABLES.size())
        .doesNotContain(
            "reserved_studio_aliases_user_select",
            "studio_request_approval_actors_user_select",
            "studio_request_rejection_actors_user_select",
            "studio_request_private_rejection_reasons_user_select");
  }

  private Pattern aliasCheckPattern(String constraintName, String columnName) {
    return Pattern.compile(
        "CONSTRAINT\\s+"
            + Pattern.quote(constraintName)
            + "\\s+CHECK\\s*\\(\\s*"
            + "length\\("
            + Pattern.quote(columnName)
            + "\\)\\s+BETWEEN\\s+3\\s+AND\\s+63\\s+"
            + "AND\\s+"
            + Pattern.quote(columnName)
            + "\\s+~\\s+'\\^\\[a-z\\]\\[a-z0-9\\]\\*\\(\\?:-\\[a-z0-9\\]\\+\\)\\*\\$'\\s+"
            + "AND\\s+"
            + Pattern.quote(columnName)
            + "\\s+NOT\\s+IN\\s*\\([^)]*'studio-invites'[^)]*'studio-requests'[^)]*\\)\\s+"
            + "AND\\s+"
            + Pattern.quote(columnName)
            + "\\s+!~\\s+'\\^\\[0-9a-f\\]\\{8\\}-\\[0-9a-f\\]\\{4\\}-\\[0-9a-f\\]\\{4\\}"
            + "-\\[0-9a-f\\]\\{4\\}-\\[0-9a-f\\]\\{12\\}\\$'\\s+"
            + "AND\\s+"
            + Pattern.quote(columnName)
            + "\\s+!~\\s+'\\^\\[0-9a-f\\]\\{32\\}\\$'\\s*\\)",
        Pattern.CASE_INSENSITIVE);
  }

  private Pattern multilineCheckPattern(String constraintName, String columnName, int maxLength) {
    return Pattern.compile(
        "CONSTRAINT\\s+"
            + Pattern.quote(constraintName)
            + "\\s+CHECK\\s*\\(\\s*"
            + Pattern.quote(columnName)
            + "\\s*=\\s*btrim\\("
            + Pattern.quote(columnName)
            + "\\)\\s+AND\\s+btrim\\("
            + Pattern.quote(columnName)
            + "\\)\\s*<>\\s*''\\s+AND\\s+"
            + Pattern.quote(columnName)
            + "\\s*~\\s*'\\[\\^\\[:space:\\]\\]'\\s+AND\\s+length\\("
            + Pattern.quote(columnName)
            + "\\)\\s*<=\\s*"
            + maxLength
            + "\\s+AND\\s+"
            + Pattern.quote(columnName)
            + "\\s+!~\\s+"
            + Pattern.quote(MULTILINE_DISALLOWED_REGEX)
            + "\\s*\\)",
        Pattern.CASE_INSENSITIVE);
  }

  private ImmutableList<String> extractColumnDeclarations(String sql) {
    return CREATE_TABLE_BLOCK_PATTERN
        .matcher(sql)
        .results()
        .flatMap(match -> match.group(2).lines())
        .map(String::trim)
        .filter(line -> COLUMN_DECLARATION_PATTERN.matcher(line).matches())
        .collect(ImmutableList.toImmutableList());
  }

  private String loadSql(String resourcePath) throws IOException {
    return Resources.toString(Resources.getResource(resourcePath), UTF_8);
  }

  private String stripLineComments(String sql) {
    return SQL_LINE_COMMENT_PATTERN.matcher(sql).replaceAll("");
  }
}
