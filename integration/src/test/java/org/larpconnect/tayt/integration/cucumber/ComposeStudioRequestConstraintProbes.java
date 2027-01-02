package org.larpconnect.tayt.integration.cucumber;

import static org.larpconnect.tayt.integration.cucumber.ComposeStudioRequestFkProbes.ADMIN_USER_V7;
import static org.larpconnect.tayt.integration.cucumber.ComposeStudioRequestFkProbes.REQ_ONE_V7;
import static org.larpconnect.tayt.integration.cucumber.ComposeStudioRequestFkProbes.REQ_TWO_V7;
import static org.larpconnect.tayt.integration.cucumber.ComposeStudioRequestFkProbes.STUDIO_V7;
import static org.larpconnect.tayt.integration.cucumber.ComposeStudioRequestFkProbes.requestInsertSql;
import static org.larpconnect.tayt.integration.cucumber.ComposeStudioRequestFkProbes.seedRequesterSql;
import static org.larpconnect.tayt.integration.cucumber.ComposeStudioRequestFkProbes.seedUsersAndApprovedStudioSql;

import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;
import java.util.function.Function;

final class ComposeStudioRequestConstraintProbes {

  private static final String REQ_THREE_V7 = "0195a000-0000-7000-8000-000000000823";
  private static final String REQ_FOUR_V7 = "0195a000-0000-7000-8000-000000000824";
  private static final String NON_V7_REQ_ID = "550e8400-e29b-41d4-a716-446655440821";
  private static final int MAX_DISPLAY_NAME_LENGTH = 120;
  private static final int MAX_DESCRIPTION_LENGTH = 2000;
  private static final int MAX_NOTE_LENGTH = 1000;
  private static final int MAX_SHARED_REASON_LENGTH = 500;
  private static final int MAX_PRIVATE_REASON_LENGTH = 1000;
  private static final int OVER_MAX_ALIAS_LENGTH = 64;

  private ComposeStudioRequestConstraintProbes() {}

  static V7ConstraintProbeBatch probeV7ConstraintsAsAdmin(ServingStackFixture fixture) {
    var validOutcome =
        ComposeStudioInviteDatabaseInspector.runAdminRolledBack(
            fixture, buildValidLifecycleInsertSql());
    var validProbe =
        new ComposeAuthDatabaseInspector.AdminTableAccessResult(
            "valid V7 studio request 12-table lifecycle insert",
            validOutcome.exitCode(),
            validOutcome.stderr());
    var checkResults = runCheckProbes(fixture, buildAllCheckInvalidProbes());
    var unreservedStudioFk = ComposeStudioRequestFkProbes.probeUnreservedStudioAliasFk(fixture);
    var uniqueResults = ComposeStudioRequestFkProbes.runUniqueProbes(fixture);
    var fkRestrictResults = ComposeStudioRequestFkProbes.runFkRestrictProbes(fixture);
    return new V7ConstraintProbeBatch(
        validProbe, checkResults, unreservedStudioFk, uniqueResults, fkRestrictResults);
  }

  private static String buildValidLifecycleInsertSql() {
    return buildOpenAndApprovedLifecycleSql() + "\n" + buildRejectedAndCancelledLifecycleSql();
  }

  private static String buildOpenAndApprovedLifecycleSql() {
    var maxDescription = "D".repeat(MAX_DESCRIPTION_LENGTH - 5) + "\nTail";
    var maxNote = "N".repeat(MAX_NOTE_LENGTH - 5) + "\nTail";
    return seedUsersAndApprovedStudioSql()
        + "\nINSERT INTO tayt_admin.reserved_studio_aliases (alias) VALUES ('open-lantern');"
        + "\n"
        + requestInsertSql(REQ_ONE_V7, "'Open Lantern'", "'open-lantern'")
        + "\nINSERT INTO tayt_admin.studio_request_descriptions (request_id, description)"
        + " VALUES ('"
        + REQ_ONE_V7
        + "'::uuid, '"
        + maxDescription
        + "');"
        + "\nINSERT INTO tayt_admin.studio_request_notes (request_id, request_note) VALUES ('"
        + REQ_ONE_V7
        + "'::uuid, '"
        + maxNote
        + "');"
        + "\nINSERT INTO tayt_admin.studio_request_open_aliases (request_id, alias) VALUES ('"
        + REQ_ONE_V7
        + "'::uuid, 'open-lantern');"
        + "\n"
        + requestInsertSql(REQ_TWO_V7, "'Approved Spire'", "'approved-spire'")
        + "\nINSERT INTO tayt_admin.studio_request_approvals (request_id, studio_id, approved_at)"
        + " VALUES ('"
        + REQ_TWO_V7
        + "'::uuid, '"
        + STUDIO_V7
        + "'::uuid, now());"
        + "\nINSERT INTO tayt_admin.studio_request_approval_actors"
        + " (request_id, approved_by_user_id) VALUES ('"
        + REQ_TWO_V7
        + "'::uuid, '"
        + ADMIN_USER_V7
        + "'::uuid);";
  }

  private static String buildRejectedAndCancelledLifecycleSql() {
    var maxShared = "S".repeat(MAX_SHARED_REASON_LENGTH - 5) + "\nTail";
    var maxPrivate = "P".repeat(MAX_PRIVATE_REASON_LENGTH - 5) + "\nTail";
    return requestInsertSql(REQ_THREE_V7, "'Rejected Spire'", "'rejected-spire'")
        + "\nINSERT INTO tayt_admin.studio_request_rejections (request_id, rejected_at)"
        + " VALUES ('"
        + REQ_THREE_V7
        + "'::uuid, now());"
        + "\nINSERT INTO tayt_admin.studio_request_rejection_actors"
        + " (request_id, rejected_by_user_id) VALUES ('"
        + REQ_THREE_V7
        + "'::uuid, '"
        + ADMIN_USER_V7
        + "'::uuid);"
        + "\nINSERT INTO tayt_admin.studio_request_shared_rejection_reasons"
        + " (request_id, shared_reason) VALUES ('"
        + REQ_THREE_V7
        + "'::uuid, '"
        + maxShared
        + "');"
        + "\nINSERT INTO tayt_admin.studio_request_private_rejection_reasons"
        + " (request_id, private_reason) VALUES ('"
        + REQ_THREE_V7
        + "'::uuid, '"
        + maxPrivate
        + "');"
        + "\n"
        + requestInsertSql(REQ_FOUR_V7, "'Cancelled Spire'", "'cancelled-spire'")
        + "\nINSERT INTO tayt_admin.studio_request_cancellations (request_id, cancelled_at)"
        + " VALUES ('"
        + REQ_FOUR_V7
        + "'::uuid, now());";
  }

  private static ImmutableList<CheckSqlProbe> buildAllCheckInvalidProbes() {
    return ImmutableList.<CheckSqlProbe>builder()
        .addAll(buildIdAndDisplayNameCheckProbes())
        .addAll(buildAliasCheckProbes())
        .addAll(
            buildMultilineCheckProbes(
                "studio_request_descriptions",
                "studio_request_descriptions_description_check",
                MAX_DESCRIPTION_LENGTH,
                ComposeStudioRequestConstraintProbes::descriptionProbeSql))
        .addAll(
            buildMultilineCheckProbes(
                "studio_request_notes",
                "studio_request_notes_request_note_check",
                MAX_NOTE_LENGTH,
                ComposeStudioRequestConstraintProbes::noteProbeSql))
        .addAll(
            buildMultilineCheckProbes(
                "studio_request_shared_rejection_reasons",
                "studio_request_shared_rejection_reasons_shared_reason_check",
                MAX_SHARED_REASON_LENGTH,
                ComposeStudioRequestConstraintProbes::sharedReasonProbeSql))
        .addAll(
            buildMultilineCheckProbes(
                "studio_request_private_rejection_reasons",
                "studio_request_private_rejection_reasons_private_reason_check",
                MAX_PRIVATE_REASON_LENGTH,
                ComposeStudioRequestConstraintProbes::privateReasonProbeSql))
        .build();
  }

  private static ImmutableList<CheckSqlProbe> buildIdAndDisplayNameCheckProbes() {
    var overMaxName = "'" + "A".repeat(MAX_DISPLAY_NAME_LENGTH + 1) + "'";
    return ImmutableList.of(
        new CheckSqlProbe(
            "non-UUIDv7 studio_requests.id",
            "studio_requests",
            "studio_requests_id_uuidv7_check",
            seedRequesterSql() + "\n" + requestInsertSql(NON_V7_REQ_ID, "'Bad Id'", "'bad-id'")),
        new CheckSqlProbe(
            "empty studio_requests.display_name",
            "studio_requests",
            "studio_requests_display_name_check",
            seedRequesterSql() + "\n" + requestInsertSql(REQ_ONE_V7, "''", "'empty-name'")),
        new CheckSqlProbe(
            "untrimmed studio_requests.display_name",
            "studio_requests",
            "studio_requests_display_name_check",
            seedRequesterSql() + "\n" + requestInsertSql(REQ_ONE_V7, "' Padded '", "'pad-name'")),
        new CheckSqlProbe(
            "length-121 studio_requests.display_name",
            "studio_requests",
            "studio_requests_display_name_check",
            seedRequesterSql() + "\n" + requestInsertSql(REQ_ONE_V7, overMaxName, "'long-name'")),
        new CheckSqlProbe(
            "LF studio_requests.display_name",
            "studio_requests",
            "studio_requests_display_name_check",
            seedRequesterSql()
                + "\n"
                + requestInsertSql(REQ_ONE_V7, "'A' || chr(10) || 'B'", "'lf-name'")),
        new CheckSqlProbe(
            "bidi studio_requests.display_name",
            "studio_requests",
            "studio_requests_display_name_check",
            seedRequesterSql()
                + "\n"
                + requestInsertSql(REQ_ONE_V7, "'A' || chr(8238) || 'B'", "'bidi-name'")));
  }

  private static ImmutableList<CheckSqlProbe> buildAliasCheckProbes() {
    var invalidAliases =
        ImmutableList.of(
            "1st-guild",
            "ab",
            "a".repeat(OVER_MAX_ALIAS_LENGTH),
            "Bad_Slug",
            "bad--slug",
            "bad-",
            "studio-requests",
            "studios",
            "a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d",
            "abcdef0123456789abcdef0123456789");
    var probes = ImmutableList.<CheckSqlProbe>builder();
    for (var badAlias : invalidAliases) {
      probes.add(
          new CheckSqlProbe(
              "reserved_studio_aliases invalid alias " + badAlias,
              "reserved_studio_aliases",
              "reserved_studio_aliases_alias_check",
              "INSERT INTO tayt_admin.reserved_studio_aliases (alias) VALUES ('"
                  + badAlias
                  + "');"));
      probes.add(
          new CheckSqlProbe(
              "studio_requests invalid requested_alias " + badAlias,
              "studio_requests",
              "studio_requests_requested_alias_check",
              seedRequesterSql()
                  + "\n"
                  + requestInsertSql(REQ_ONE_V7, "'Valid Troupe'", "'" + badAlias + "'")));
    }
    return probes.build();
  }

  private static ImmutableList<CheckSqlProbe> buildMultilineCheckProbes(
      String tableName, String constraintName, int maxLength, Function<String, String> sqlBuilder) {
    var overMax = "'" + "M".repeat(maxLength + 1) + "'";
    return ImmutableList.of(
        new CheckSqlProbe(
            tableName + " over max length " + (maxLength + 1),
            tableName,
            constraintName,
            sqlBuilder.apply(overMax)),
        new CheckSqlProbe(
            tableName + " CRLF carriage return",
            tableName,
            constraintName,
            sqlBuilder.apply("'Line1' || chr(13) || chr(10) || 'Line2'")),
        new CheckSqlProbe(
            tableName + " blank value", tableName, constraintName, sqlBuilder.apply("'   '")),
        new CheckSqlProbe(
            tableName + " untrimmed value",
            tableName,
            constraintName,
            sqlBuilder.apply("' padded '")),
        new CheckSqlProbe(
            tableName + " newline-only value",
            tableName,
            constraintName,
            sqlBuilder.apply("chr(10) || chr(10)")),
        new CheckSqlProbe(
            tableName + " tab control character",
            tableName,
            constraintName,
            sqlBuilder.apply("'Tab' || chr(9) || 'Text'")),
        new CheckSqlProbe(
            tableName + " C1 control character",
            tableName,
            constraintName,
            sqlBuilder.apply("'C1' || chr(133) || 'Text'")),
        new CheckSqlProbe(
            tableName + " bidi override control character",
            tableName,
            constraintName,
            sqlBuilder.apply("'Bidi' || chr(8238) || 'Text'")));
  }

  private static String descriptionProbeSql(String expr) {
    return seedRequesterSql()
        + "\n"
        + requestInsertSql(REQ_ONE_V7, "'Valid'", "'valid-desc'")
        + "\nINSERT INTO tayt_admin.studio_request_descriptions (request_id, description)"
        + " VALUES ('"
        + REQ_ONE_V7
        + "'::uuid, "
        + expr
        + ");";
  }

  private static String noteProbeSql(String expr) {
    return seedRequesterSql()
        + "\n"
        + requestInsertSql(REQ_ONE_V7, "'Valid'", "'valid-note'")
        + "\nINSERT INTO tayt_admin.studio_request_notes (request_id, request_note) VALUES ('"
        + REQ_ONE_V7
        + "'::uuid, "
        + expr
        + ");";
  }

  private static String sharedReasonProbeSql(String expr) {
    return seedRequesterSql()
        + "\n"
        + requestInsertSql(REQ_ONE_V7, "'Valid'", "'valid-shared'")
        + "\nINSERT INTO tayt_admin.studio_request_rejections (request_id, rejected_at)"
        + " VALUES ('"
        + REQ_ONE_V7
        + "'::uuid, now());"
        + "\nINSERT INTO tayt_admin.studio_request_shared_rejection_reasons"
        + " (request_id, shared_reason) VALUES ('"
        + REQ_ONE_V7
        + "'::uuid, "
        + expr
        + ");";
  }

  private static String privateReasonProbeSql(String expr) {
    return seedRequesterSql()
        + "\n"
        + requestInsertSql(REQ_ONE_V7, "'Valid'", "'valid-private'")
        + "\nINSERT INTO tayt_admin.studio_request_rejections (request_id, rejected_at)"
        + " VALUES ('"
        + REQ_ONE_V7
        + "'::uuid, now());"
        + "\nINSERT INTO tayt_admin.studio_request_private_rejection_reasons"
        + " (request_id, private_reason) VALUES ('"
        + REQ_ONE_V7
        + "'::uuid, "
        + expr
        + ");";
  }

  private static ImmutableList<V7CheckProbeResult> runCheckProbes(
      ServingStackFixture fixture, ImmutableList<CheckSqlProbe> probes) {
    var results = ImmutableList.<V7CheckProbeResult>builder();
    for (var probe : probes) {
      var outcome = ComposeStudioInviteDatabaseInspector.runAdminRolledBack(fixture, probe.sql());
      results.add(
          new V7CheckProbeResult(
              probe.label(),
              probe.expectedTable(),
              probe.expectedConstraint(),
              outcome.exitCode(),
              outcome.stderr()));
    }
    return results.build();
  }

  @Immutable
  private record CheckSqlProbe(
      String label, String expectedTable, String expectedConstraint, String sql) {}

  @Immutable
  record V7CheckProbeResult(
      String label, String expectedTable, String expectedConstraint, int exitCode, String stderr) {}

  @Immutable
  record V7ConstraintProbeBatch(
      ComposeAuthDatabaseInspector.AdminTableAccessResult validProbe,
      ImmutableList<V7CheckProbeResult> checkInvalidProbes,
      ComposeStudioInviteConstraintProbes.V6FkRestrictProbeResult unreservedStudioFkProbe,
      ImmutableList<ComposeStudioInviteConstraintProbes.V6UniqueProbeResult> uniqueInvalidProbes,
      ImmutableList<ComposeStudioInviteConstraintProbes.V6FkRestrictProbeResult>
          fkRestrictProbes) {}
}
