package org.larpconnect.tayt.integration.cucumber;

import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;

final class ComposeStudioRequestFkProbes {

  static final String REQ_USER_V7 = "0195a000-0000-7000-8000-000000000801";
  static final String REQ_USER_V4 = "550e8400-e29b-41d4-a716-446655440801";
  static final String ADMIN_USER_V7 = "0195a000-0000-7000-8000-000000000802";
  static final String ADMIN_USER_V4 = "550e8400-e29b-41d4-a716-446655440802";
  static final String STUDIO_V7 = "0195a000-0000-7000-8000-000000000811";
  static final String STUDIO_V4 = "550e8400-e29b-41d4-a716-446655440811";
  static final String REQ_ONE_V7 = "0195a000-0000-7000-8000-000000000821";
  static final String REQ_TWO_V7 = "0195a000-0000-7000-8000-000000000822";

  private static final String VERBOSE_PSQL_PREFIX = "\\set VERBOSITY verbose\n";

  private ComposeStudioRequestFkProbes() {}

  static ComposeStudioInviteConstraintProbes.V6FkRestrictProbeResult probeUnreservedStudioAliasFk(
      ServingStackFixture fixture) {
    var sql =
        VERBOSE_PSQL_PREFIX
            + ComposeStudioConstraintProbes.studioInsertSql(
                STUDIO_V7, STUDIO_V4, "Unreserved Studio", "unreserved-studio", "now()");
    var outcome = ComposeStudioInviteDatabaseInspector.runAdminRolledBack(fixture, sql);
    return new ComposeStudioInviteConstraintProbes.V6FkRestrictProbeResult(
        "studios insert without reserved_studio_aliases entry",
        "studios",
        "studios_alias_reserved_fk",
        outcome.exitCode(),
        outcome.stderr());
  }

  static ImmutableList<ComposeStudioInviteConstraintProbes.V6UniqueProbeResult> runUniqueProbes(
      ServingStackFixture fixture) {
    var probes = buildUniqueInvalidProbes();
    var results = ImmutableList.<ComposeStudioInviteConstraintProbes.V6UniqueProbeResult>builder();
    for (var probe : probes) {
      var outcome = ComposeStudioInviteDatabaseInspector.runAdminRolledBack(fixture, probe.sql());
      results.add(
          new ComposeStudioInviteConstraintProbes.V6UniqueProbeResult(
              probe.label(), outcome.exitCode(), outcome.stderr()));
    }
    return results.build();
  }

  static ImmutableList<ComposeStudioInviteConstraintProbes.V6FkRestrictProbeResult>
      runFkRestrictProbes(ServingStackFixture fixture) {
    var probes = buildFkRestrictProbes();
    var results =
        ImmutableList.<ComposeStudioInviteConstraintProbes.V6FkRestrictProbeResult>builder();
    for (var probe : probes) {
      var outcome = ComposeStudioInviteDatabaseInspector.runAdminRolledBack(fixture, probe.sql());
      results.add(
          new ComposeStudioInviteConstraintProbes.V6FkRestrictProbeResult(
              probe.label(),
              probe.expectedTable(),
              probe.expectedConstraint(),
              outcome.exitCode(),
              outcome.stderr()));
    }
    return results.build();
  }

  static String seedRequesterSql() {
    return "INSERT INTO tayt_user.users (id, public_id, created_at) VALUES ('"
        + REQ_USER_V7
        + "'::uuid, '"
        + REQ_USER_V4
        + "'::uuid, now());";
  }

  static String seedUsersAndApprovedStudioSql() {
    return seedRequesterSql()
        + "\nINSERT INTO tayt_user.users (id, public_id, created_at) VALUES ('"
        + ADMIN_USER_V7
        + "'::uuid, '"
        + ADMIN_USER_V4
        + "'::uuid, now());"
        + "\nINSERT INTO tayt_admin.reserved_studio_aliases (alias) VALUES ('approved-spire');"
        + "\n"
        + ComposeStudioConstraintProbes.studioInsertSql(
            STUDIO_V7, STUDIO_V4, "Approved Spire", "approved-spire", "now()");
  }

  static String requestInsertSql(String id, String displayNameExpr, String aliasExpr) {
    return "INSERT INTO tayt_admin.studio_requests"
        + " (id, requested_by_user_id, display_name, requested_alias, created_at) VALUES ('"
        + id
        + "'::uuid, '"
        + REQ_USER_V7
        + "'::uuid, "
        + displayNameExpr
        + ", "
        + aliasExpr
        + ", now());";
  }

  private static ImmutableList<UniqueSqlProbe> buildUniqueInvalidProbes() {
    return ImmutableList.of(
        new UniqueSqlProbe(
            "duplicate studio_request_open_aliases.alias",
            seedRequesterSql()
                + "\nINSERT INTO tayt_admin.reserved_studio_aliases (alias) VALUES ('dup-open');"
                + "\n"
                + requestInsertSql(REQ_ONE_V7, "'First'", "'dup-open'")
                + "\n"
                + requestInsertSql(REQ_TWO_V7, "'Second'", "'dup-open'")
                + "\nINSERT INTO tayt_admin.studio_request_open_aliases (request_id, alias)"
                + " VALUES ('"
                + REQ_ONE_V7
                + "'::uuid, 'dup-open');"
                + "\nINSERT INTO tayt_admin.studio_request_open_aliases (request_id, alias)"
                + " VALUES ('"
                + REQ_TWO_V7
                + "'::uuid, 'dup-open');"),
        new UniqueSqlProbe(
            "duplicate studio_request_approvals.studio_id",
            seedUsersAndApprovedStudioSql()
                + "\n"
                + requestInsertSql(REQ_ONE_V7, "'First'", "'approved-spire'")
                + "\n"
                + requestInsertSql(REQ_TWO_V7, "'Second'", "'approved-spire'")
                + "\nINSERT INTO tayt_admin.studio_request_approvals"
                + " (request_id, studio_id, approved_at) VALUES ('"
                + REQ_ONE_V7
                + "'::uuid, '"
                + STUDIO_V7
                + "'::uuid, now());"
                + "\nINSERT INTO tayt_admin.studio_request_approvals"
                + " (request_id, studio_id, approved_at) VALUES ('"
                + REQ_TWO_V7
                + "'::uuid, '"
                + STUDIO_V7
                + "'::uuid, now());"));
  }

  private static ImmutableList<FkRestrictSqlProbe> buildFkRestrictProbes() {
    return ImmutableList.<FkRestrictSqlProbe>builder()
        .addAll(buildUserRestrictProbes())
        .addAll(buildStudioAndAliasRestrictProbes())
        .build();
  }

  private static ImmutableList<FkRestrictSqlProbe> buildUserRestrictProbes() {
    return ImmutableList.of(
        new FkRestrictSqlProbe(
            "delete requested_by_user_id",
            "studio_requests",
            "studio_requests_requested_by_user_id_fkey",
            VERBOSE_PSQL_PREFIX
                + seedRequesterSql()
                + "\n"
                + requestInsertSql(REQ_ONE_V7, "'Keep Audit'", "'keep-audit'")
                + "\nDELETE FROM tayt_user.users WHERE id = '"
                + REQ_USER_V7
                + "'::uuid;"),
        new FkRestrictSqlProbe(
            "delete approved_by_user_id",
            "studio_request_approval_actors",
            "studio_request_approval_actors_approved_by_user_id_fkey",
            VERBOSE_PSQL_PREFIX
                + buildApprovedFixtureSql()
                + "\nDELETE FROM tayt_user.users WHERE id = '"
                + ADMIN_USER_V7
                + "'::uuid;"),
        new FkRestrictSqlProbe(
            "delete rejected_by_user_id",
            "studio_request_rejection_actors",
            "studio_request_rejection_actors_rejected_by_user_id_fkey",
            VERBOSE_PSQL_PREFIX
                + buildRejectedFixtureSql()
                + "\nDELETE FROM tayt_user.users WHERE id = '"
                + ADMIN_USER_V7
                + "'::uuid;"));
  }

  private static ImmutableList<FkRestrictSqlProbe> buildStudioAndAliasRestrictProbes() {
    return ImmutableList.of(
        new FkRestrictSqlProbe(
            "delete approved tayt_user.studios row",
            "studio_request_approvals",
            "studio_request_approvals_studio_id_fkey",
            VERBOSE_PSQL_PREFIX
                + buildApprovedFixtureSql()
                + "\nDELETE FROM tayt_user.studios WHERE id = '"
                + STUDIO_V7
                + "'::uuid;"),
        new FkRestrictSqlProbe(
            "delete reserved_studio_aliases referenced by studios",
            "studios",
            "studios_alias_reserved_fk",
            VERBOSE_PSQL_PREFIX
                + seedUsersAndApprovedStudioSql()
                + "\nDELETE FROM tayt_admin.reserved_studio_aliases"
                + " WHERE alias = 'approved-spire';"),
        new FkRestrictSqlProbe(
            "delete reserved_studio_aliases referenced by open request",
            "studio_request_open_aliases",
            "studio_request_open_aliases_alias_fkey",
            VERBOSE_PSQL_PREFIX
                + seedRequesterSql()
                + "\nINSERT INTO tayt_admin.reserved_studio_aliases (alias) VALUES ('open-hold');"
                + "\n"
                + requestInsertSql(REQ_ONE_V7, "'Open Hold'", "'open-hold'")
                + "\nINSERT INTO tayt_admin.studio_request_open_aliases (request_id, alias)"
                + " VALUES ('"
                + REQ_ONE_V7
                + "'::uuid, 'open-hold');"
                + "\nDELETE FROM tayt_admin.reserved_studio_aliases WHERE alias = 'open-hold';"));
  }

  private static String buildApprovedFixtureSql() {
    return seedUsersAndApprovedStudioSql()
        + "\n"
        + requestInsertSql(REQ_ONE_V7, "'Approved Spire'", "'approved-spire'")
        + "\nINSERT INTO tayt_admin.studio_request_approvals (request_id, studio_id, approved_at)"
        + " VALUES ('"
        + REQ_ONE_V7
        + "'::uuid, '"
        + STUDIO_V7
        + "'::uuid, now());"
        + "\nINSERT INTO tayt_admin.studio_request_approval_actors"
        + " (request_id, approved_by_user_id) VALUES ('"
        + REQ_ONE_V7
        + "'::uuid, '"
        + ADMIN_USER_V7
        + "'::uuid);";
  }

  private static String buildRejectedFixtureSql() {
    return seedRequesterSql()
        + "\nINSERT INTO tayt_user.users (id, public_id, created_at) VALUES ('"
        + ADMIN_USER_V7
        + "'::uuid, '"
        + ADMIN_USER_V4
        + "'::uuid, now());"
        + "\n"
        + requestInsertSql(REQ_ONE_V7, "'Rejected Spire'", "'rejected-spire'")
        + "\nINSERT INTO tayt_admin.studio_request_rejections (request_id, rejected_at)"
        + " VALUES ('"
        + REQ_ONE_V7
        + "'::uuid, now());"
        + "\nINSERT INTO tayt_admin.studio_request_rejection_actors"
        + " (request_id, rejected_by_user_id) VALUES ('"
        + REQ_ONE_V7
        + "'::uuid, '"
        + ADMIN_USER_V7
        + "'::uuid);";
  }

  @Immutable
  private record UniqueSqlProbe(String label, String sql) {}

  @Immutable
  private record FkRestrictSqlProbe(
      String label, String expectedTable, String expectedConstraint, String sql) {}
}
