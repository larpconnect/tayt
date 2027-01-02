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

final class ComposeStudioDatabaseInspector {

  private static final String MIGRATION_ROLE = "tayt";
  private static final String NON_UUID_RLS_SUBJECT = "anonymous";
  private static final String FIXTURE_USER_A_ID = "0195a000-0000-7000-8000-000000000101";
  private static final String FIXTURE_USER_A_PUB = "550e8400-e29b-41d4-a716-446655440101";
  private static final String FIXTURE_USER_B_ID = "0195a000-0000-7000-8000-000000000102";
  private static final String FIXTURE_USER_B_PUB = "550e8400-e29b-41d4-a716-446655440102";
  private static final String FIXTURE_STUDIO_A_ID = "0195a000-0000-7000-8000-000000000201";
  private static final String FIXTURE_STUDIO_A_PUB = "550e8400-e29b-41d4-a716-446655440201";
  private static final String FIXTURE_STUDIO_B_ID = "0195a000-0000-7000-8000-000000000202";
  private static final String FIXTURE_STUDIO_B_PUB = "550e8400-e29b-41d4-a716-446655440202";
  private static final ImmutableList<String> V5_TABLES =
      ImmutableList.of(
          "tayt_admin.instance_admins",
          "tayt_user.studios",
          "tayt_user.studio_descriptions",
          "tayt_user.studio_admins");
  private static final Pattern SAFE_ALIAS_PATTERN = Pattern.compile("^[a-z0-9-]+$");
  private static final int RLS_FIELD_COUNT = 8;

  private ComposeStudioDatabaseInspector() {}

  static ImmutableList<String> queryAppliedFlywayVersions(ServingStackFixture fixture) {
    var raw =
        ComposeDatabaseSupport.queryDatabaseScalar(
            fixture.databaseContainer(),
            MIGRATION_ROLE,
            ServingStackFixture.DATABASE_NAME,
            fixture.databaseCredentials().migrationPassword(),
            "SELECT coalesce(string_agg(version, ',' ORDER BY installed_rank), '') "
                + "FROM tayt.flyway_schema_history WHERE success = true;");
    if (raw.isBlank()) {
      return ImmutableList.of();
    }
    return ImmutableList.copyOf(Splitter.on(',').omitEmptyStrings().trimResults().split(raw));
  }

  static V5SchemaMetadataAudit queryV5SchemaMetadata(ServingStackFixture fixture) {
    var sql =
        "SELECT "
            + "(SELECT count(DISTINCT table_schema || '.' || table_name) "
            + " FROM information_schema.tables "
            + " WHERE (table_schema, table_name) IN ("
            + "   ('tayt_admin','instance_admins'), ('tayt_user','studios'),"
            + "   ('tayt_user','studio_descriptions'), ('tayt_user','studio_admins')))::text "
            + "|| '|' || "
            + "(SELECT count(*) FROM information_schema.columns "
            + " WHERE (table_schema, table_name) IN ("
            + "   ('tayt_admin','instance_admins'), ('tayt_user','studios'),"
            + "   ('tayt_user','studio_descriptions'), ('tayt_user','studio_admins'))"
            + "   AND is_nullable = 'YES')::text "
            + "|| '|' || "
            + "(SELECT count(*) FROM information_schema.columns "
            + " WHERE (table_schema, table_name) IN ("
            + "   ('tayt_admin','instance_admins'), ('tayt_user','studios'),"
            + "   ('tayt_user','studio_descriptions'), ('tayt_user','studio_admins'))"
            + "   AND (is_identity = 'YES' "
            + "        OR coalesce(column_default, '') LIKE 'nextval%'))::text;";
    var fields =
        Splitter.on('|').splitToList(ComposeAuthDatabaseInspector.queryAsAdmin(fixture, sql));
    return new V5SchemaMetadataAudit(
        Integer.parseInt(fields.get(0)),
        Integer.parseInt(fields.get(1)),
        Integer.parseInt(fields.get(2)));
  }

  static V5RlsFixtureIds seedV5RlsFixtureData(ServingStackFixture fixture) {
    ComposeAuthDatabaseInspector.resetAuthTables(fixture);
    ComposeAuthDatabaseInspector.queryAsAdmin(fixture, buildSeedV5RlsFixtureSql());
    return new V5RlsFixtureIds(
        UUID.fromString(FIXTURE_USER_A_ID),
        UUID.fromString(FIXTURE_USER_B_ID),
        UUID.fromString(FIXTURE_STUDIO_A_ID),
        UUID.fromString(FIXTURE_STUDIO_B_ID));
  }

  static ImmutableList<ComposeAuthDatabaseInspector.AdminTableAccessResult> probeV5UserWriteDenials(
      ServingStackFixture fixture, V5RlsFixtureIds ids) {
    var probes = buildV5UserWriteDenialProbes(ids);
    var results = ImmutableList.<ComposeAuthDatabaseInspector.AdminTableAccessResult>builder();
    for (var probe : probes) {
      var outcome =
          ComposeAuthDatabaseInspector.execAsUserWithRlsSubject(
              fixture, ids.adminUserId(), probe.sql());
      results.add(
          new ComposeAuthDatabaseInspector.AdminTableAccessResult(
              probe.label(), outcome.exitCode(), outcome.stderr()));
    }
    return results.build();
  }

  static ImmutableList<ComposeAuthDatabaseInspector.AdminTableAccessResult>
      probeV5NonUuidRlsRejections(ServingStackFixture fixture) {
    var results = ImmutableList.<ComposeAuthDatabaseInspector.AdminTableAccessResult>builder();
    for (var table : V5_TABLES) {
      var outcome =
          ComposeAuthDatabaseInspector.execAsUserWithRawRlsSubject(
              fixture, NON_UUID_RLS_SUBJECT, "SELECT count(*) FROM " + table + ";");
      results.add(
          new ComposeAuthDatabaseInspector.AdminTableAccessResult(
              table, outcome.exitCode(), outcome.stderr()));
    }
    return results.build();
  }

  static V5RlsVisibilitySnapshot queryV5RlsVisibility(
      ServingStackFixture fixture, @Nullable UUID currentUserId) {
    var sql =
        "SELECT "
            + "(SELECT count(*) FROM tayt_admin.instance_admins)::text || '|' || "
            + "(SELECT count(*) FROM tayt_user.studios)::text || '|' || "
            + "(SELECT count(*) FROM tayt_user.studio_descriptions)::text || '|' || "
            + "(SELECT count(*) FROM tayt_user.studio_admins)::text || '|' || "
            + "coalesce((SELECT string_agg(user_id::text, ',' ORDER BY user_id) "
            + "FROM tayt_admin.instance_admins), '') || '|' || "
            + "coalesce((SELECT string_agg(id::text, ',' ORDER BY id) "
            + "FROM tayt_user.studios), '') || '|' || "
            + "coalesce((SELECT string_agg(studio_id::text, ',' ORDER BY studio_id) "
            + "FROM tayt_user.studio_descriptions), '') || '|' || "
            + "coalesce((SELECT string_agg(studio_id::text, ',' ORDER BY studio_id) "
            + "FROM tayt_user.studio_admins), '');";
    var raw =
        currentUserId == null
            ? ComposeAuthDatabaseInspector.queryAsUser(fixture, sql)
            : ComposeAuthDatabaseInspector.queryAsUserWithRlsSubject(fixture, currentUserId, sql);
    var fields = Splitter.on('|').splitToList(raw);
    checkState(
        fields.size() == RLS_FIELD_COUNT, "Expected %s V5 RLS fields: %s", RLS_FIELD_COUNT, raw);
    return new V5RlsVisibilitySnapshot(
        Integer.parseInt(fields.get(0)),
        Integer.parseInt(fields.get(1)),
        Integer.parseInt(fields.get(2)),
        Integer.parseInt(fields.get(3)),
        parseUuidSet(fields.get(4)),
        parseUuidSet(fields.get(5)),
        parseUuidSet(fields.get(6)),
        parseUuidSet(fields.get(7)));
  }

  static void deleteInstanceAdminGrant(ServingStackFixture fixture, UUID internalUserId) {
    ComposeAuthDatabaseInspector.queryAsAdmin(
        fixture,
        "DELETE FROM tayt_admin.instance_admins WHERE user_id = '" + internalUserId + "'::uuid;");
  }

  static UUID findStudioInternalIdByAlias(ServingStackFixture fixture, String alias) {
    checkArgument(
        SAFE_ALIAS_PATTERN.matcher(alias).matches(), "Unexpected studio alias literal: %s", alias);
    var raw =
        ComposeAuthDatabaseInspector.queryAsAdmin(
            fixture, "SELECT id::text FROM tayt_user.studios WHERE alias = '" + alias + "';");
    return UUID.fromString(raw);
  }

  private static String buildSeedV5RlsFixtureSql() {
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
        + "INSERT INTO tayt_admin.instance_admins (user_id, granted_at) VALUES "
        + "('"
        + FIXTURE_USER_A_ID
        + "'::uuid, now()); "
        + "INSERT INTO tayt_admin.reserved_studio_aliases (alias) VALUES "
        + "('obsidian-crown'), ('silver-loom'); "
        + "INSERT INTO tayt_user.studios "
        + "(id, public_id, display_name, alias, created_at, updated_at) VALUES "
        + "('"
        + FIXTURE_STUDIO_A_ID
        + "'::uuid, '"
        + FIXTURE_STUDIO_A_PUB
        + "'::uuid, 'Obsidian Crown', 'obsidian-crown', now(), now()), "
        + "('"
        + FIXTURE_STUDIO_B_ID
        + "'::uuid, '"
        + FIXTURE_STUDIO_B_PUB
        + "'::uuid, 'Silver Loom', 'silver-loom', now(), now()); "
        + "INSERT INTO tayt_user.studio_descriptions (studio_id, description, updated_at) "
        + "VALUES "
        + "('"
        + FIXTURE_STUDIO_A_ID
        + "'::uuid, 'Line one\nLine two', now()), "
        + "('"
        + FIXTURE_STUDIO_B_ID
        + "'::uuid, 'Chamber larp collective', now()); "
        + "INSERT INTO tayt_user.studio_admins (studio_id, user_id, granted_at) VALUES "
        + "('"
        + FIXTURE_STUDIO_A_ID
        + "'::uuid, '"
        + FIXTURE_USER_A_ID
        + "'::uuid, now()), "
        + "('"
        + FIXTURE_STUDIO_B_ID
        + "'::uuid, '"
        + FIXTURE_USER_B_ID
        + "'::uuid, now());";
  }

  private static ImmutableList<SqlProbe> buildV5UserWriteDenialProbes(V5RlsFixtureIds ids) {
    var adminUserId = ids.adminUserId().toString();
    var firstStudioId = ids.firstStudioId().toString();
    return ImmutableList.<SqlProbe>builder()
        .addAll(buildInstanceAdminAndStudioWriteProbes(adminUserId, firstStudioId))
        .addAll(
            buildDescriptionAndStudioAdminWriteProbes(
                adminUserId, firstStudioId, ids.secondStudioId().toString()))
        .build();
  }

  private static ImmutableList<SqlProbe> buildInstanceAdminAndStudioWriteProbes(
      String userId, String studioId) {
    return ImmutableList.of(
        new SqlProbe(
            "INSERT tayt_admin.instance_admins",
            "INSERT INTO tayt_admin.instance_admins (user_id, granted_at) VALUES ('"
                + userId
                + "'::uuid, now());"),
        new SqlProbe(
            "UPDATE tayt_admin.instance_admins",
            "UPDATE tayt_admin.instance_admins SET granted_at = now() WHERE user_id = '"
                + userId
                + "'::uuid;"),
        new SqlProbe(
            "DELETE tayt_admin.instance_admins",
            "DELETE FROM tayt_admin.instance_admins WHERE user_id = '" + userId + "'::uuid;"),
        new SqlProbe(
            "INSERT tayt_user.studios",
            ComposeStudioConstraintProbes.studioInsertSql(
                ComposeStudioConstraintProbes.VALID_STUDIO_V7,
                ComposeStudioConstraintProbes.VALID_STUDIO_V4,
                "Rogue",
                "rogue-studio",
                "now()")),
        new SqlProbe(
            "UPDATE tayt_user.studios",
            "UPDATE tayt_user.studios SET display_name = 'Hijacked' WHERE id = '"
                + studioId
                + "'::uuid;"),
        new SqlProbe(
            "DELETE tayt_user.studios",
            "DELETE FROM tayt_user.studios WHERE id = '" + studioId + "'::uuid;"));
  }

  private static ImmutableList<SqlProbe> buildDescriptionAndStudioAdminWriteProbes(
      String userId, String firstStudioId, String secondStudioId) {
    return ImmutableList.of(
        new SqlProbe(
            "INSERT tayt_user.studio_descriptions",
            "INSERT INTO tayt_user.studio_descriptions (studio_id, description, updated_at) "
                + "VALUES ('"
                + firstStudioId
                + "'::uuid, 'Injected', now());"),
        new SqlProbe(
            "UPDATE tayt_user.studio_descriptions",
            "UPDATE tayt_user.studio_descriptions SET description = 'Mutated' WHERE studio_id = '"
                + firstStudioId
                + "'::uuid;"),
        new SqlProbe(
            "DELETE tayt_user.studio_descriptions",
            "DELETE FROM tayt_user.studio_descriptions WHERE studio_id = '"
                + firstStudioId
                + "'::uuid;"),
        new SqlProbe(
            "INSERT tayt_user.studio_admins",
            "INSERT INTO tayt_user.studio_admins (studio_id, user_id, granted_at) VALUES ('"
                + secondStudioId
                + "'::uuid, '"
                + userId
                + "'::uuid, now());"),
        new SqlProbe(
            "UPDATE tayt_user.studio_admins",
            "UPDATE tayt_user.studio_admins SET granted_at = now() WHERE studio_id = '"
                + firstStudioId
                + "'::uuid;"),
        new SqlProbe(
            "DELETE tayt_user.studio_admins",
            "DELETE FROM tayt_user.studio_admins WHERE studio_id = '"
                + firstStudioId
                + "'::uuid;"));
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
  private record SqlProbe(String label, String sql) {}

  @Immutable
  record V5SchemaMetadataAudit(
      int discoveredTableCount, int nullableColumnCount, int sequentialColumnCount) {}

  @Immutable
  record V5RlsFixtureIds(
      UUID adminUserId, UUID regularUserId, UUID firstStudioId, UUID secondStudioId) {}

  @Immutable
  record V5RlsVisibilitySnapshot(
      int instanceAdminsCount,
      int studiosCount,
      int studioDescriptionsCount,
      int studioAdminsCount,
      ImmutableSet<UUID> visibleInstanceAdminUserIds,
      ImmutableSet<UUID> visibleStudioIds,
      ImmutableSet<UUID> visibleDescriptionStudioIds,
      ImmutableSet<UUID> visibleStudioAdminStudioIds) {}
}
