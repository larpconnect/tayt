package org.larpconnect.tayt.integration.cucumber;

import static com.google.common.base.Preconditions.checkArgument;
import static com.google.common.base.Preconditions.checkState;

import com.google.common.base.Splitter;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import com.google.errorprone.annotations.Immutable;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

final class ComposeStudioRequestDatabaseInspector {

  static final String SHARED_REJECTION_FIXTURE_TEXT = "Shared feedback for requester";
  static final String PRIVATE_REJECTION_FIXTURE_TEXT = "Private moderator ticket #77";

  static final ImmutableList<String> TIER_A_REQUESTER_TABLES =
      ImmutableList.of(
          "studio_requests",
          "studio_request_descriptions",
          "studio_request_notes",
          "studio_request_open_aliases",
          "studio_request_approvals",
          "studio_request_rejections",
          "studio_request_shared_rejection_reasons",
          "studio_request_cancellations");

  static final ImmutableList<String> TIER_B_ADMIN_ONLY_TABLES =
      ImmutableList.of(
          "reserved_studio_aliases",
          "studio_request_approval_actors",
          "studio_request_rejection_actors",
          "studio_request_private_rejection_reasons");

  private static final String ADMIN_USER_ID = "0195a000-0000-7000-8000-000000000701";
  private static final String ADMIN_USER_PUB = "550e8400-e29b-41d4-a716-446655440701";
  private static final String REQUESTER_USER_ID = "0195a000-0000-7000-8000-000000000702";
  private static final String REQUESTER_USER_PUB = "550e8400-e29b-41d4-a716-446655440702";
  private static final String OTHER_USER_ID = "0195a000-0000-7000-8000-000000000703";
  private static final String OTHER_USER_PUB = "550e8400-e29b-41d4-a716-446655440703";
  private static final String APPROVED_STUDIO_ID = "0195a000-0000-7000-8000-000000000711";
  private static final String APPROVED_STUDIO_PUB = "550e8400-e29b-41d4-a716-446655440711";
  private static final String PENDING_REQ_ID = "0195a000-0000-7000-8000-000000000721";
  private static final String APPROVED_REQ_ID = "0195a000-0000-7000-8000-000000000722";
  private static final String REJECTED_REQ_ID = "0195a000-0000-7000-8000-000000000723";
  private static final String CANCELLED_REQ_ID = "0195a000-0000-7000-8000-000000000724";
  private static final String NON_UUID_RLS_SUBJECT = "anonymous";
  private static final Pattern SAFE_ALIAS_PATTERN = Pattern.compile("^[a-z0-9-]+$");
  private static final int EXPECTED_METADATA_FIELD_COUNT = 13;
  private static final int EXPECTED_VISIBILITY_FIELD_COUNT = 10;

  private static final String ALL_V7_TABLE_LIST =
      "('reserved_studio_aliases', 'studio_requests', 'studio_request_descriptions',"
          + " 'studio_request_notes', 'studio_request_open_aliases', 'studio_request_approvals',"
          + " 'studio_request_rejections', 'studio_request_shared_rejection_reasons',"
          + " 'studio_request_cancellations', 'studio_request_approval_actors',"
          + " 'studio_request_rejection_actors', 'studio_request_private_rejection_reasons')";

  private static final String TIER_A_TABLE_LIST =
      "('studio_requests', 'studio_request_descriptions', 'studio_request_notes',"
          + " 'studio_request_open_aliases', 'studio_request_approvals',"
          + " 'studio_request_rejections', 'studio_request_shared_rejection_reasons',"
          + " 'studio_request_cancellations')";

  private static final String TIER_B_TABLE_LIST =
      "('reserved_studio_aliases', 'studio_request_approval_actors',"
          + " 'studio_request_rejection_actors', 'studio_request_private_rejection_reasons')";

  private ComposeStudioRequestDatabaseInspector() {}

  static V7SchemaMetadataAudit queryV7SchemaMetadata(ServingStackFixture fixture) {
    var raw = ComposeAuthDatabaseInspector.queryAsAdmin(fixture, buildV7MetadataQuery());
    var fields = Splitter.on('|').splitToList(raw);
    checkState(
        fields.size() == EXPECTED_METADATA_FIELD_COUNT,
        "Expected %s V7 metadata fields but got '%s'",
        EXPECTED_METADATA_FIELD_COUNT,
        raw);
    return new V7SchemaMetadataAudit(
        Integer.parseInt(fields.get(0)),
        Integer.parseInt(fields.get(1)),
        Integer.parseInt(fields.get(2)),
        Integer.parseInt(fields.get(3)),
        Integer.parseInt(fields.get(4)),
        Integer.parseInt(fields.get(5)),
        Integer.parseInt(fields.get(6)),
        Integer.parseInt(fields.get(7)),
        Integer.parseInt(fields.get(8)),
        Integer.parseInt(fields.get(9)),
        Integer.parseInt(fields.get(10)),
        Integer.parseInt(fields.get(11)),
        Integer.parseInt(fields.get(12)));
  }

  static V7RlsFixtureIds seedV7RlsFixtureData(ServingStackFixture fixture) {
    ComposeAuthDatabaseInspector.resetAuthTables(fixture);
    ComposeAuthDatabaseInspector.queryAsAdmin(fixture, buildSeedV7RlsFixtureSql());
    return new V7RlsFixtureIds(
        UUID.fromString(ADMIN_USER_ID),
        UUID.fromString(REQUESTER_USER_ID),
        UUID.fromString(OTHER_USER_ID),
        UUID.fromString(APPROVED_STUDIO_ID),
        UUID.fromString(PENDING_REQ_ID),
        UUID.fromString(APPROVED_REQ_ID),
        UUID.fromString(REJECTED_REQ_ID),
        UUID.fromString(CANCELLED_REQ_ID));
  }

  static V7UserVisibilitySnapshot queryV7UserVisibility(
      ServingStackFixture fixture, @Nullable UUID currentUserId) {
    var sql = buildUserVisibilityQuery();
    var raw =
        currentUserId == null
            ? ComposeAuthDatabaseInspector.queryAsUser(fixture, sql)
            : ComposeAuthDatabaseInspector.queryAsUserWithRlsSubject(fixture, currentUserId, sql);
    var fields = Splitter.on('|').splitToList(raw);
    checkState(
        fields.size() == EXPECTED_VISIBILITY_FIELD_COUNT,
        "Expected %s V7 RLS visibility fields but got '%s'",
        EXPECTED_VISIBILITY_FIELD_COUNT,
        raw);
    return new V7UserVisibilitySnapshot(
        Integer.parseInt(fields.get(0)),
        Integer.parseInt(fields.get(1)),
        Integer.parseInt(fields.get(2)),
        Integer.parseInt(fields.get(3)),
        Integer.parseInt(fields.get(4)),
        Integer.parseInt(fields.get(5)),
        Integer.parseInt(fields.get(6)),
        Integer.parseInt(fields.get(7)),
        parseUuidSet(fields.get(8)),
        fields.get(9));
  }

  static ImmutableList<ComposeAuthDatabaseInspector.AdminTableAccessResult>
      probeV7NonUuidRlsRejections(ServingStackFixture fixture) {
    var results = ImmutableList.<ComposeAuthDatabaseInspector.AdminTableAccessResult>builder();
    for (var table : TIER_A_REQUESTER_TABLES) {
      var qualified = "tayt_admin." + table;
      var outcome =
          ComposeAuthDatabaseInspector.execAsUserWithRawRlsSubject(
              fixture, NON_UUID_RLS_SUBJECT, "SELECT count(*) FROM " + qualified + ";");
      results.add(
          new ComposeAuthDatabaseInspector.AdminTableAccessResult(
              qualified, outcome.exitCode(), outcome.stderr()));
    }
    return results.build();
  }

  static boolean isAliasReserved(ServingStackFixture fixture, String alias) {
    checkArgument(
        SAFE_ALIAS_PATTERN.matcher(alias).matches(), "Unexpected studio alias literal: %s", alias);
    var raw =
        ComposeAuthDatabaseInspector.queryAsAdmin(
            fixture,
            "SELECT count(*) FROM tayt_admin.reserved_studio_aliases WHERE alias = '"
                + alias
                + "';");
    return Integer.parseInt(raw) > 0;
  }

  static int countRequestsByRequestedAlias(ServingStackFixture fixture, String alias) {
    checkArgument(
        SAFE_ALIAS_PATTERN.matcher(alias).matches(), "Unexpected studio alias literal: %s", alias);
    var raw =
        ComposeAuthDatabaseInspector.queryAsAdmin(
            fixture,
            "SELECT count(*) FROM tayt_admin.studio_requests WHERE requested_alias = '"
                + alias
                + "';");
    return Integer.parseInt(raw);
  }

  private static String buildV7MetadataQuery() {
    return "SELECT "
        + "(SELECT count(DISTINCT table_name) FROM information_schema.tables "
        + " WHERE table_schema = 'tayt_admin' AND table_name IN "
        + ALL_V7_TABLE_LIST
        + ")::text || '|' || "
        + "(SELECT count(*) FROM information_schema.columns "
        + " WHERE table_schema = 'tayt_admin' AND table_name IN "
        + ALL_V7_TABLE_LIST
        + " AND is_nullable = 'YES')::text || '|' || "
        + "(SELECT count(*) FROM information_schema.columns "
        + " WHERE table_schema = 'tayt_admin' AND table_name IN "
        + ALL_V7_TABLE_LIST
        + " AND (is_identity = 'YES' OR coalesce(column_default, '') LIKE 'nextval%'))::text"
        + " || '|' || "
        + "(SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace "
        + " WHERE n.nspname = 'tayt_admin' AND c.relname IN "
        + ALL_V7_TABLE_LIST
        + " AND c.relrowsecurity = true AND c.relforcerowsecurity = true)::text || '|' || "
        + "(SELECT count(DISTINCT tablename) FROM pg_policies "
        + " WHERE schemaname = 'tayt_admin' AND tablename IN "
        + ALL_V7_TABLE_LIST
        + " AND cmd = 'ALL' AND 'tayt' = ANY(roles) AND 'tayt_admin' = ANY(roles))::text"
        + " || '|' || "
        + buildV7PrivilegeAndConstraintMetadataSuffix();
  }

  private static String buildV7PrivilegeAndConstraintMetadataSuffix() {
    return "(SELECT count(DISTINCT tablename) FROM pg_policies "
        + " WHERE schemaname = 'tayt_admin' AND tablename IN "
        + TIER_A_TABLE_LIST
        + " AND cmd = 'SELECT' AND 'tayt_user' = ANY(roles))::text || '|' || "
        + "(SELECT count(*) FROM pg_policies "
        + " WHERE schemaname = 'tayt_admin' AND tablename IN "
        + TIER_B_TABLE_LIST
        + " AND 'tayt_user' = ANY(roles))::text || '|' || "
        + "(SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace "
        + " WHERE n.nspname = 'tayt_admin' AND c.relname IN "
        + TIER_A_TABLE_LIST
        + " AND has_table_privilege('tayt_user', c.oid, 'SELECT'))::text || '|' || "
        + "(SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace "
        + " WHERE n.nspname = 'tayt_admin' AND c.relname IN "
        + TIER_B_TABLE_LIST
        + " AND has_table_privilege('tayt_user', c.oid, 'SELECT, INSERT, UPDATE, DELETE'))::text"
        + " || '|' || "
        + "(SELECT count(*) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace "
        + " WHERE n.nspname = 'tayt_admin' AND c.relname IN "
        + ALL_V7_TABLE_LIST
        + " AND has_table_privilege('tayt_user', c.oid, 'INSERT, UPDATE, DELETE'))::text"
        + " || '|' || "
        + "(SELECT count(*) FROM pg_indexes "
        + " WHERE schemaname = 'tayt_admin' AND tablename = 'studio_requests'"
        + " AND indexname IN ("
        + "'idx_studio_requests_user_created_at_id', 'idx_studio_requests_created_at_id'))::text"
        + " || '|' || "
        + "(SELECT count(*) FROM pg_constraint con JOIN pg_class rel ON rel.oid = con.conrelid "
        + " JOIN pg_namespace nsp ON nsp.oid = rel.relnamespace "
        + " WHERE nsp.nspname = 'tayt_user' AND rel.relname = 'studios'"
        + " AND con.conname = 'studios_alias_reserved_fk' AND con.confdeltype = 'r')::text"
        + " || '|' || "
        + "(SELECT count(DISTINCT rel.relname || '.' || att.attname) "
        + " FROM pg_constraint con JOIN pg_class rel ON rel.oid = con.conrelid "
        + " JOIN pg_namespace nsp ON nsp.oid = rel.relnamespace "
        + " JOIN pg_attribute att ON att.attrelid = rel.oid AND att.attnum = con.conkey[1] "
        + " WHERE nsp.nspname = 'tayt_admin' AND con.contype = 'u'"
        + " AND array_length(con.conkey, 1) = 1 "
        + " AND ((rel.relname = 'studio_request_open_aliases' AND att.attname = 'alias')"
        + " OR (rel.relname = 'studio_request_approvals' AND att.attname = 'studio_id')))::text;";
  }

  private static String buildSeedV7RlsFixtureSql() {
    return "INSERT INTO tayt_user.users (id, public_id, created_at) VALUES "
        + "('"
        + ADMIN_USER_ID
        + "'::uuid, '"
        + ADMIN_USER_PUB
        + "'::uuid, now()), "
        + "('"
        + REQUESTER_USER_ID
        + "'::uuid, '"
        + REQUESTER_USER_PUB
        + "'::uuid, now()), "
        + "('"
        + OTHER_USER_ID
        + "'::uuid, '"
        + OTHER_USER_PUB
        + "'::uuid, now()); "
        + "INSERT INTO tayt_admin.instance_admins (user_id, granted_at) VALUES ('"
        + ADMIN_USER_ID
        + "'::uuid, now()); "
        + "INSERT INTO tayt_admin.reserved_studio_aliases (alias) VALUES "
        + "('approved-lantern'), ('pending-lantern'); "
        + "INSERT INTO tayt_user.studios "
        + "(id, public_id, display_name, alias, created_at, updated_at) VALUES ('"
        + APPROVED_STUDIO_ID
        + "'::uuid, '"
        + APPROVED_STUDIO_PUB
        + "'::uuid, 'Approved Lantern', 'approved-lantern', now(), now()); "
        + buildSeedV7RequestRowsSql();
  }

  private static String buildSeedV7RequestRowsSql() {
    return "INSERT INTO tayt_admin.studio_requests "
        + "(id, requested_by_user_id, display_name, requested_alias, created_at) VALUES "
        + "('"
        + PENDING_REQ_ID
        + "'::uuid, '"
        + REQUESTER_USER_ID
        + "'::uuid, 'Pending Lantern', 'pending-lantern', now()), "
        + "('"
        + APPROVED_REQ_ID
        + "'::uuid, '"
        + REQUESTER_USER_ID
        + "'::uuid, 'Approved Lantern', 'approved-lantern', now()), "
        + "('"
        + REJECTED_REQ_ID
        + "'::uuid, '"
        + REQUESTER_USER_ID
        + "'::uuid, 'Rejected Lantern', 'rejected-lantern', now()), "
        + "('"
        + CANCELLED_REQ_ID
        + "'::uuid, '"
        + REQUESTER_USER_ID
        + "'::uuid, 'Cancelled Lantern', 'cancelled-lantern', now()); "
        + buildSeedV7RequestChildRowsSql();
  }

  private static String buildSeedV7RequestChildRowsSql() {
    return "INSERT INTO tayt_admin.studio_request_descriptions (request_id, description) VALUES ('"
        + PENDING_REQ_ID
        + "'::uuid, 'Pending multiline\nDescription'); "
        + "INSERT INTO tayt_admin.studio_request_notes (request_id, request_note) VALUES ('"
        + PENDING_REQ_ID
        + "'::uuid, 'Pending note\nTo admins'); "
        + "INSERT INTO tayt_admin.studio_request_open_aliases (request_id, alias) VALUES ('"
        + PENDING_REQ_ID
        + "'::uuid, 'pending-lantern'); "
        + "INSERT INTO tayt_admin.studio_request_approvals (request_id, studio_id, approved_at)"
        + " VALUES ('"
        + APPROVED_REQ_ID
        + "'::uuid, '"
        + APPROVED_STUDIO_ID
        + "'::uuid, now()); "
        + "INSERT INTO tayt_admin.studio_request_approval_actors (request_id, approved_by_user_id)"
        + " VALUES ('"
        + APPROVED_REQ_ID
        + "'::uuid, '"
        + ADMIN_USER_ID
        + "'::uuid); "
        + "INSERT INTO tayt_admin.studio_request_rejections (request_id, rejected_at) VALUES ('"
        + REJECTED_REQ_ID
        + "'::uuid, now()); "
        + "INSERT INTO tayt_admin.studio_request_rejection_actors (request_id, rejected_by_user_id)"
        + " VALUES ('"
        + REJECTED_REQ_ID
        + "'::uuid, '"
        + ADMIN_USER_ID
        + "'::uuid); "
        + "INSERT INTO tayt_admin.studio_request_shared_rejection_reasons"
        + " (request_id, shared_reason) VALUES ('"
        + REJECTED_REQ_ID
        + "'::uuid, '"
        + SHARED_REJECTION_FIXTURE_TEXT
        + "'); "
        + "INSERT INTO tayt_admin.studio_request_private_rejection_reasons"
        + " (request_id, private_reason) VALUES ('"
        + REJECTED_REQ_ID
        + "'::uuid, '"
        + PRIVATE_REJECTION_FIXTURE_TEXT
        + "'); "
        + "INSERT INTO tayt_admin.studio_request_cancellations (request_id, cancelled_at) VALUES"
        + " ('"
        + CANCELLED_REQ_ID
        + "'::uuid, now());";
  }

  private static String buildUserVisibilityQuery() {
    return "SELECT "
        + "(SELECT count(*) FROM tayt_admin.studio_requests)::text || '|' || "
        + "(SELECT count(*) FROM tayt_admin.studio_request_descriptions)::text || '|' || "
        + "(SELECT count(*) FROM tayt_admin.studio_request_notes)::text || '|' || "
        + "(SELECT count(*) FROM tayt_admin.studio_request_open_aliases)::text || '|' || "
        + "(SELECT count(*) FROM tayt_admin.studio_request_approvals)::text || '|' || "
        + "(SELECT count(*) FROM tayt_admin.studio_request_rejections)::text || '|' || "
        + "(SELECT count(*) FROM tayt_admin.studio_request_shared_rejection_reasons)::text || '|'"
        + " || "
        + "(SELECT count(*) FROM tayt_admin.studio_request_cancellations)::text || '|' || "
        + "coalesce((SELECT string_agg(id::text, ',' ORDER BY id)"
        + " FROM tayt_admin.studio_requests), '') || '|' || "
        + "coalesce((SELECT string_agg(shared_reason, ',' ORDER BY request_id)"
        + " FROM tayt_admin.studio_request_shared_rejection_reasons), '');";
  }

  private static ImmutableSet<UUID> parseUuidSet(String csv) {
    if (csv.isBlank()) {
      return ImmutableSet.of();
    }
    var builder = ImmutableSet.<UUID>builder();
    for (var token : Splitter.on(',').omitEmptyStrings().trimResults().split(csv)) {
      builder.add(UUID.fromString(token));
    }
    return builder.build();
  }

  @Immutable
  record V7SchemaMetadataAudit(
      int discoveredTableCount,
      int nullableColumnCount,
      int sequentialColumnCount,
      int forcedRlsTableCount,
      int adminAllPolicyTableCount,
      int requesterUserSelectPolicyCount,
      int adminOnlyUserPolicyCount,
      int requesterUserSelectGrantCount,
      int adminOnlyUserGrantCount,
      int requesterUserWriteGrantCount,
      int studioRequestsIndexCount,
      int studiosAliasReservedFkCount,
      int uniqueKeyConstraintCount) {}

  @Immutable
  record V7RlsFixtureIds(
      UUID adminUserId,
      UUID requesterUserId,
      UUID otherUserId,
      UUID approvedStudioId,
      UUID pendingRequestId,
      UUID approvedRequestId,
      UUID rejectedRequestId,
      UUID cancelledRequestId) {}

  @Immutable
  record V7UserVisibilitySnapshot(
      int requestsCount,
      int descriptionsCount,
      int notesCount,
      int openAliasesCount,
      int approvalsCount,
      int rejectionsCount,
      int sharedReasonsCount,
      int cancellationsCount,
      ImmutableSet<UUID> visibleRequestIds,
      String visibleSharedReasons) {}
}
