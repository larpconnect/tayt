package org.larpconnect.tayt.integration.cucumber;

import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;

final class ComposeStudioRequestRlsProbes {

  private static final String ROGUE_REQUEST_ID = "0195a000-0000-7000-8000-000000000799";
  private static final String VERBOSE_PSQL_PREFIX = "\\set VERBOSITY verbose\n";

  private ComposeStudioRequestRlsProbes() {}

  static ImmutableList<ComposeAuthDatabaseInspector.AdminTableAccessResult> probeV7UserWriteDenials(
      ServingStackFixture fixture, ComposeStudioRequestDatabaseInspector.V7RlsFixtureIds ids) {
    var probes = buildAllV7WriteProbes(ids);
    var results = ImmutableList.<ComposeAuthDatabaseInspector.AdminTableAccessResult>builder();
    for (var probe : probes) {
      var outcome =
          ComposeAuthDatabaseInspector.execAsUserWithRlsSubject(
              fixture, ids.requesterUserId(), VERBOSE_PSQL_PREFIX + probe.sql());
      results.add(
          new ComposeAuthDatabaseInspector.AdminTableAccessResult(
              probe.label(), outcome.exitCode(), outcome.stderr()));
    }
    return results.build();
  }

  static ImmutableList<ComposeAuthDatabaseInspector.AdminTableAccessResult>
      probeV7AdminOnlySelectDenials(
          ServingStackFixture fixture, ComposeStudioRequestDatabaseInspector.V7RlsFixtureIds ids) {
    var results = ImmutableList.<ComposeAuthDatabaseInspector.AdminTableAccessResult>builder();
    for (var table : ComposeStudioRequestDatabaseInspector.TIER_B_ADMIN_ONLY_TABLES) {
      var qualified = "tayt_admin." + table;
      var selectSql = VERBOSE_PSQL_PREFIX + "SELECT count(*) FROM " + qualified + ";";
      var unsetOutcome = ComposeAuthDatabaseInspector.execAsUserUnset(fixture, selectSql);
      results.add(
          new ComposeAuthDatabaseInspector.AdminTableAccessResult(
              "unset:SELECT " + qualified, unsetOutcome.exitCode(), unsetOutcome.stderr()));
      var setOutcome =
          ComposeAuthDatabaseInspector.execAsUserWithRlsSubject(
              fixture, ids.requesterUserId(), selectSql);
      results.add(
          new ComposeAuthDatabaseInspector.AdminTableAccessResult(
              "requester:SELECT " + qualified, setOutcome.exitCode(), setOutcome.stderr()));
    }
    return results.build();
  }

  private static ImmutableList<SqlProbe> buildAllV7WriteProbes(
      ComposeStudioRequestDatabaseInspector.V7RlsFixtureIds ids) {
    return ImmutableList.<SqlProbe>builder()
        .addAll(buildRequestsAndDescriptionsWriteProbes(ids))
        .addAll(buildNotesAndOpenAliasesWriteProbes(ids))
        .addAll(buildApprovalsAndRejectionsWriteProbes(ids))
        .addAll(buildSharedReasonAndCancellationsWriteProbes(ids))
        .addAll(buildAliasesAndApprovalActorsWriteProbes(ids))
        .addAll(buildRejectionActorsAndPrivateReasonsWriteProbes(ids))
        .build();
  }

  private static ImmutableList<SqlProbe> buildRequestsAndDescriptionsWriteProbes(
      ComposeStudioRequestDatabaseInspector.V7RlsFixtureIds ids) {
    var requester = ids.requesterUserId().toString();
    var pending = ids.pendingRequestId().toString();
    var approved = ids.approvedRequestId().toString();
    return ImmutableList.of(
        new SqlProbe(
            "INSERT studio_requests",
            "INSERT INTO tayt_admin.studio_requests"
                + " (id, requested_by_user_id, display_name, requested_alias, created_at)"
                + " VALUES ('"
                + ROGUE_REQUEST_ID
                + "'::uuid, '"
                + requester
                + "'::uuid, 'Rogue', 'rogue-alias', now());"),
        new SqlProbe(
            "UPDATE studio_requests",
            "UPDATE tayt_admin.studio_requests SET display_name = 'Tampered' WHERE id = '"
                + pending
                + "'::uuid;"),
        new SqlProbe(
            "DELETE studio_requests",
            "DELETE FROM tayt_admin.studio_requests WHERE id = '" + pending + "'::uuid;"),
        new SqlProbe(
            "INSERT studio_request_descriptions",
            "INSERT INTO tayt_admin.studio_request_descriptions (request_id, description)"
                + " VALUES ('"
                + approved
                + "'::uuid, 'Injected');"),
        new SqlProbe(
            "UPDATE studio_request_descriptions",
            "UPDATE tayt_admin.studio_request_descriptions SET description = 'Mutated'"
                + " WHERE request_id = '"
                + pending
                + "'::uuid;"),
        new SqlProbe(
            "DELETE studio_request_descriptions",
            "DELETE FROM tayt_admin.studio_request_descriptions WHERE request_id = '"
                + pending
                + "'::uuid;"));
  }

  private static ImmutableList<SqlProbe> buildNotesAndOpenAliasesWriteProbes(
      ComposeStudioRequestDatabaseInspector.V7RlsFixtureIds ids) {
    var pending = ids.pendingRequestId().toString();
    var approved = ids.approvedRequestId().toString();
    return ImmutableList.of(
        new SqlProbe(
            "INSERT studio_request_notes",
            "INSERT INTO tayt_admin.studio_request_notes (request_id, request_note) VALUES ('"
                + approved
                + "'::uuid, 'Injected');"),
        new SqlProbe(
            "UPDATE studio_request_notes",
            "UPDATE tayt_admin.studio_request_notes SET request_note = 'Mutated'"
                + " WHERE request_id = '"
                + pending
                + "'::uuid;"),
        new SqlProbe(
            "DELETE studio_request_notes",
            "DELETE FROM tayt_admin.studio_request_notes WHERE request_id = '"
                + pending
                + "'::uuid;"),
        new SqlProbe(
            "INSERT studio_request_open_aliases",
            "INSERT INTO tayt_admin.studio_request_open_aliases (request_id, alias) VALUES ('"
                + approved
                + "'::uuid, 'rogue-open');"),
        new SqlProbe(
            "UPDATE studio_request_open_aliases",
            "UPDATE tayt_admin.studio_request_open_aliases SET alias = 'hijacked-open'"
                + " WHERE request_id = '"
                + pending
                + "'::uuid;"),
        new SqlProbe(
            "DELETE studio_request_open_aliases",
            "DELETE FROM tayt_admin.studio_request_open_aliases WHERE request_id = '"
                + pending
                + "'::uuid;"));
  }

  private static ImmutableList<SqlProbe> buildApprovalsAndRejectionsWriteProbes(
      ComposeStudioRequestDatabaseInspector.V7RlsFixtureIds ids) {
    var pending = ids.pendingRequestId().toString();
    var approved = ids.approvedRequestId().toString();
    var rejected = ids.rejectedRequestId().toString();
    var studio = ids.approvedStudioId().toString();
    return ImmutableList.of(
        new SqlProbe(
            "INSERT studio_request_approvals",
            "INSERT INTO tayt_admin.studio_request_approvals (request_id, studio_id, approved_at)"
                + " VALUES ('"
                + pending
                + "'::uuid, '"
                + studio
                + "'::uuid, now());"),
        new SqlProbe(
            "UPDATE studio_request_approvals",
            "UPDATE tayt_admin.studio_request_approvals SET approved_at = now()"
                + " WHERE request_id = '"
                + approved
                + "'::uuid;"),
        new SqlProbe(
            "DELETE studio_request_approvals",
            "DELETE FROM tayt_admin.studio_request_approvals WHERE request_id = '"
                + approved
                + "'::uuid;"),
        new SqlProbe(
            "INSERT studio_request_rejections",
            "INSERT INTO tayt_admin.studio_request_rejections (request_id, rejected_at)"
                + " VALUES ('"
                + pending
                + "'::uuid, now());"),
        new SqlProbe(
            "UPDATE studio_request_rejections",
            "UPDATE tayt_admin.studio_request_rejections SET rejected_at = now()"
                + " WHERE request_id = '"
                + rejected
                + "'::uuid;"),
        new SqlProbe(
            "DELETE studio_request_rejections",
            "DELETE FROM tayt_admin.studio_request_rejections WHERE request_id = '"
                + rejected
                + "'::uuid;"));
  }

  private static ImmutableList<SqlProbe> buildSharedReasonAndCancellationsWriteProbes(
      ComposeStudioRequestDatabaseInspector.V7RlsFixtureIds ids) {
    var pending = ids.pendingRequestId().toString();
    var rejected = ids.rejectedRequestId().toString();
    var cancelled = ids.cancelledRequestId().toString();
    return ImmutableList.of(
        new SqlProbe(
            "INSERT studio_request_shared_rejection_reasons",
            "INSERT INTO tayt_admin.studio_request_shared_rejection_reasons"
                + " (request_id, shared_reason) VALUES ('"
                + rejected
                + "'::uuid, 'Injected');"),
        new SqlProbe(
            "UPDATE studio_request_shared_rejection_reasons",
            "UPDATE tayt_admin.studio_request_shared_rejection_reasons"
                + " SET shared_reason = 'Mutated' WHERE request_id = '"
                + rejected
                + "'::uuid;"),
        new SqlProbe(
            "DELETE studio_request_shared_rejection_reasons",
            "DELETE FROM tayt_admin.studio_request_shared_rejection_reasons"
                + " WHERE request_id = '"
                + rejected
                + "'::uuid;"),
        new SqlProbe(
            "INSERT studio_request_cancellations",
            "INSERT INTO tayt_admin.studio_request_cancellations (request_id, cancelled_at)"
                + " VALUES ('"
                + pending
                + "'::uuid, now());"),
        new SqlProbe(
            "UPDATE studio_request_cancellations",
            "UPDATE tayt_admin.studio_request_cancellations SET cancelled_at = now()"
                + " WHERE request_id = '"
                + cancelled
                + "'::uuid;"),
        new SqlProbe(
            "DELETE studio_request_cancellations",
            "DELETE FROM tayt_admin.studio_request_cancellations WHERE request_id = '"
                + cancelled
                + "'::uuid;"));
  }

  private static ImmutableList<SqlProbe> buildAliasesAndApprovalActorsWriteProbes(
      ComposeStudioRequestDatabaseInspector.V7RlsFixtureIds ids) {
    var requester = ids.requesterUserId().toString();
    var approved = ids.approvedRequestId().toString();
    return ImmutableList.of(
        new SqlProbe(
            "INSERT reserved_studio_aliases",
            "INSERT INTO tayt_admin.reserved_studio_aliases (alias) VALUES ('rogue-alias');"),
        new SqlProbe(
            "UPDATE reserved_studio_aliases",
            "UPDATE tayt_admin.reserved_studio_aliases SET alias = 'hijacked-alias'"
                + " WHERE alias = 'pending-lantern';"),
        new SqlProbe(
            "DELETE reserved_studio_aliases",
            "DELETE FROM tayt_admin.reserved_studio_aliases WHERE alias = 'pending-lantern';"),
        new SqlProbe(
            "INSERT studio_request_approval_actors",
            "INSERT INTO tayt_admin.studio_request_approval_actors"
                + " (request_id, approved_by_user_id) VALUES ('"
                + approved
                + "'::uuid, '"
                + requester
                + "'::uuid);"),
        new SqlProbe(
            "UPDATE studio_request_approval_actors",
            "UPDATE tayt_admin.studio_request_approval_actors"
                + " SET approved_by_user_id = '"
                + requester
                + "'::uuid WHERE request_id = '"
                + approved
                + "'::uuid;"),
        new SqlProbe(
            "DELETE studio_request_approval_actors",
            "DELETE FROM tayt_admin.studio_request_approval_actors WHERE request_id = '"
                + approved
                + "'::uuid;"));
  }

  private static ImmutableList<SqlProbe> buildRejectionActorsAndPrivateReasonsWriteProbes(
      ComposeStudioRequestDatabaseInspector.V7RlsFixtureIds ids) {
    var requester = ids.requesterUserId().toString();
    var rejected = ids.rejectedRequestId().toString();
    return ImmutableList.of(
        new SqlProbe(
            "INSERT studio_request_rejection_actors",
            "INSERT INTO tayt_admin.studio_request_rejection_actors"
                + " (request_id, rejected_by_user_id) VALUES ('"
                + rejected
                + "'::uuid, '"
                + requester
                + "'::uuid);"),
        new SqlProbe(
            "UPDATE studio_request_rejection_actors",
            "UPDATE tayt_admin.studio_request_rejection_actors"
                + " SET rejected_by_user_id = '"
                + requester
                + "'::uuid WHERE request_id = '"
                + rejected
                + "'::uuid;"),
        new SqlProbe(
            "DELETE studio_request_rejection_actors",
            "DELETE FROM tayt_admin.studio_request_rejection_actors WHERE request_id = '"
                + rejected
                + "'::uuid;"),
        new SqlProbe(
            "INSERT studio_request_private_rejection_reasons",
            "INSERT INTO tayt_admin.studio_request_private_rejection_reasons"
                + " (request_id, private_reason) VALUES ('"
                + rejected
                + "'::uuid, 'Injected');"),
        new SqlProbe(
            "UPDATE studio_request_private_rejection_reasons",
            "UPDATE tayt_admin.studio_request_private_rejection_reasons"
                + " SET private_reason = 'Mutated' WHERE request_id = '"
                + rejected
                + "'::uuid;"),
        new SqlProbe(
            "DELETE studio_request_private_rejection_reasons",
            "DELETE FROM tayt_admin.studio_request_private_rejection_reasons"
                + " WHERE request_id = '"
                + rejected
                + "'::uuid;"));
  }

  @Immutable
  private record SqlProbe(String label, String sql) {}
}
