package org.larpconnect.tayt.migration;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;

import com.google.common.collect.ImmutableList;
import com.google.common.io.Resources;
import java.io.IOException;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

final class StudioInviteMigrationScriptContractTest {
  private static final String V6_RESOURCE_PATH = "db/migration/V6__add_studio_invites.sql";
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
  private static final Pattern CHILD_INVITE_FK_PATTERN =
      Pattern.compile(
          "invite_id\\s+UUID\\s+PRIMARY\\s+KEY\\s+"
              + "REFERENCES\\s+tayt_admin\\.studio_invites\\s+\\(id\\)\\s+ON\\s+DELETE\\s+CASCADE",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern ON_DELETE_CASCADE_PATTERN =
      Pattern.compile("\\bON\\s+DELETE\\s+CASCADE\\b", Pattern.CASE_INSENSITIVE);
  private static final Pattern ON_DELETE_RESTRICT_PATTERN =
      Pattern.compile("\\bON\\s+DELETE\\s+RESTRICT\\b", Pattern.CASE_INSENSITIVE);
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
  private static final Pattern PAGINATION_INDEX_PATTERN =
      Pattern.compile(
          "CREATE\\s+INDEX\\s+idx_studio_invites_created_at_id\\s+"
              + "ON\\s+tayt_admin\\.studio_invites\\s*\\(\\s*created_at\\s+DESC,"
              + "\\s*id\\s+DESC\\s*\\);",
          Pattern.CASE_INSENSITIVE);
  private static final String EMAIL_DISALLOWED_REGEX =
      "'[[:space:]\\u0000-\\u001F\\u007F-\\u009F\\u061C\\u200E-\\u200F"
          + "\\u2028-\\u202E\\u2066-\\u2069]'";
  private static final String LABEL_DISALLOWED_REGEX =
      "'[\\u0000-\\u001F\\u007F-\\u009F\\u061C\\u200E-\\u200F\\u2028-\\u202E\\u2066-\\u2069]'";
  private static final Pattern EMAIL_CHECK_PATTERN =
      Pattern.compile(
          "CONSTRAINT\\s+studio_invite_email_restrictions_email_check\\s+"
              + "CHECK\\s*\\(\\s*"
              + "email\\s*=\\s*lower\\(btrim\\(email\\)\\)\\s+"
              + "AND\\s+length\\(email\\)\\s+BETWEEN\\s+3\\s+AND\\s+320\\s+"
              + "AND\\s+position\\('@'\\s+in\\s+email\\)\\s*>\\s*1\\s+"
              + "AND\\s+email\\s+!~\\s+"
              + Pattern.quote(EMAIL_DISALLOWED_REGEX)
              + "\\s*\\)",
          Pattern.CASE_INSENSITIVE);
  private static final Pattern LABEL_CHECK_PATTERN =
      Pattern.compile(
          "CONSTRAINT\\s+studio_invite_labels_label_check\\s+"
              + "CHECK\\s*\\(\\s*"
              + "label\\s*=\\s*btrim\\(label\\)\\s+"
              + "AND\\s+length\\(label\\)\\s+BETWEEN\\s+1\\s+AND\\s+255\\s+"
              + "AND\\s+label\\s+!~\\s+"
              + Pattern.quote(LABEL_DISALLOWED_REGEX)
              + "\\s*\\)",
          Pattern.CASE_INSENSITIVE);

  private static final ImmutableList<String> V6_TABLES =
      ImmutableList.of(
          "tayt_admin.studio_invites",
          "tayt_admin.studio_invite_email_restrictions",
          "tayt_admin.studio_invite_labels",
          "tayt_admin.studio_invite_redemptions",
          "tayt_admin.studio_invite_revocations");
  private static final ImmutableList<String> V6_ADMIN_POLICIES =
      ImmutableList.of(
          "studio_invites_admin_all",
          "studio_invite_email_restrictions_admin_all",
          "studio_invite_labels_admin_all",
          "studio_invite_redemptions_admin_all",
          "studio_invite_revocations_admin_all");
  private static final int EXPECTED_TOTAL_COLUMNS = 16;

  @Test
  void v6Migration_schemaTables_declaresAllFiveAdminTablesWithoutSequentialIdsOrNullableColumns()
      throws IOException {
    var sql = stripLineComments(loadSql(V6_RESOURCE_PATH));

    var declaredTables =
        CREATE_TABLE_BLOCK_PATTERN.matcher(sql).results().map(match -> match.group(1)).toList();
    assertThat(declaredTables).containsExactlyElementsOf(V6_TABLES);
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

    assertThat(CHILD_INVITE_FK_PATTERN.matcher(sql).results().count()).isEqualTo(4L);
    assertThat(ON_DELETE_CASCADE_PATTERN.matcher(sql).results().count()).isEqualTo(4L);
    assertThat(ON_DELETE_RESTRICT_PATTERN.matcher(sql).results().count()).isEqualTo(4L);
    assertThat(sql)
        .contains("id UUID PRIMARY KEY")
        .contains("token_sha256 BYTEA NOT NULL UNIQUE")
        .contains(
            "created_by_user_id UUID NOT NULL REFERENCES tayt_user.users (id) ON DELETE RESTRICT")
        .contains("created_at TIMESTAMPTZ NOT NULL")
        .contains("expires_at TIMESTAMPTZ NOT NULL")
        .contains("email TEXT NOT NULL")
        .contains("label TEXT NOT NULL")
        .contains(
            "studio_id UUID NOT NULL UNIQUE REFERENCES tayt_user.studios (id) ON DELETE RESTRICT")
        .contains(
            "redeemed_by_user_id UUID NOT NULL REFERENCES tayt_user.users (id) ON DELETE RESTRICT")
        .contains("redeemed_at TIMESTAMPTZ NOT NULL")
        .contains(
            "revoked_by_user_id UUID NOT NULL REFERENCES tayt_user.users (id) ON DELETE RESTRICT")
        .contains("revoked_at TIMESTAMPTZ NOT NULL");
  }

  @Test
  void v6Migration_constraintsAndIndexes_enforcesUuidV7DigestExpiryEmailLabelAndPaginationIndex()
      throws IOException {
    var sql = stripLineComments(loadSql(V6_RESOURCE_PATH));

    assertThat(sql)
        .contains("CONSTRAINT studio_invites_id_uuidv7_check")
        .contains("CHECK (uuid_extract_version(id) IS NOT DISTINCT FROM 7)")
        .doesNotContain("uuid_extract_version(id) IS NOT NULL")
        .contains("CONSTRAINT studio_invites_token_sha256_len_check")
        .contains("CHECK (octet_length(token_sha256) = 32)")
        .contains("CONSTRAINT studio_invites_expires_after_created_check")
        .contains("CHECK (expires_at > created_at)")
        .doesNotContain("E'[");
    assertThat(EMAIL_CHECK_PATTERN.matcher(sql).find()).isTrue();
    assertThat(LABEL_CHECK_PATTERN.matcher(sql).find()).isTrue();
    assertThat(PAGINATION_INDEX_PATTERN.matcher(sql).find()).isTrue();
  }

  @Test
  void v6Migration_privileges_declaresZeroGrantsToUserRole() throws IOException {
    var sql = stripLineComments(loadSql(V6_RESOURCE_PATH));
    var grants = GRANT_STATEMENT_PATTERN.matcher(sql).results().map(MatchResult::group).toList();

    assertThat(grants).isEmpty();
    assertThat(sql)
        .doesNotContainIgnoringCase("GRANT ")
        .doesNotContainIgnoringCase("TO tayt_user")
        .doesNotContainIgnoringCase("FROM tayt_admin");
  }

  @Test
  void v6Migration_rowLevelSecurity_enforcesForcedRlsForAdminRolesOnly() throws IOException {
    var sql = stripLineComments(loadSql(V6_RESOURCE_PATH));

    for (var table : V6_TABLES) {
      assertThat(sql)
          .contains("ALTER TABLE " + table + " ENABLE ROW LEVEL SECURITY;")
          .contains("ALTER TABLE " + table + " FORCE ROW LEVEL SECURITY;");
    }

    var allPolicyNames =
        CREATE_POLICY_PATTERN.matcher(sql).results().map(match -> match.group(1)).toList();
    assertThat(allPolicyNames).containsExactlyElementsOf(V6_ADMIN_POLICIES);

    var adminPolicyTables =
        ADMIN_ALL_POLICY_PATTERN.matcher(sql).results().map(match -> match.group(2)).toList();
    assertThat(adminPolicyTables).containsExactlyElementsOf(V6_TABLES);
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
