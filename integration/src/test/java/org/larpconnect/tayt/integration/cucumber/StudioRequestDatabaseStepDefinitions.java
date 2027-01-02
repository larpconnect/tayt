package org.larpconnect.tayt.integration.cucumber;

import static org.assertj.core.api.Assertions.assertThat;
import static org.larpconnect.tayt.integration.cucumber.StudioStepAssertions.requireRecorded;

import com.google.common.collect.ImmutableList;
import io.cucumber.java.en.Given;
import io.cucumber.java.en.Then;
import io.cucumber.java.en.When;
import java.util.Locale;
import org.jspecify.annotations.Nullable;

/**
 * Cucumber step definitions verifying {@code V7__add_studio_requests.sql} 3NF-5NF schema metadata,
 * UUIDv7, {@code [a-z]} non-UUID {@code reserved_studio_aliases} and {@code
 * studios_alias_reserved_fk}, multiline length/newline normalization checks, {@code ON DELETE
 * RESTRICT} actor/Studio audit retention, own-row {@code FOR SELECT TO tayt_user} forced RLS across
 * the eight requester-readable tables, and {@code 42501 permission denied} isolation on the four
 * {@code tayt_admin}-only tables.
 */
public final class StudioRequestDatabaseStepDefinitions {

  private static final int EXPECTED_V7_TABLE_COUNT = 12;
  private static final int EXPECTED_REQUESTER_TABLE_COUNT = 8;
  private static final int EXPECTED_V7_CHECK_INVALID_COUNT = 58;
  private static final int EXPECTED_V7_UNIQUE_INVALID_COUNT = 2;
  private static final int EXPECTED_V7_FK_RESTRICT_COUNT = 6;
  private static final int EXPECTED_V7_WRITE_DENIAL_COUNT = 36;
  private static final int EXPECTED_V7_ADMIN_ONLY_SELECT_DENIAL_COUNT = 8;

  private ComposeStudioRequestDatabaseInspector.@Nullable V7SchemaMetadataAudit
      v7SchemaMetadataAudit;
  private ComposeStudioRequestConstraintProbes.@Nullable V7ConstraintProbeBatch
      v7ConstraintProbeBatch;
  private ComposeStudioRequestDatabaseInspector.@Nullable V7RlsFixtureIds v7RlsFixtureIds;
  private @Nullable V7RlsAuditOutcome v7RlsAuditOutcome;

  /** Seeds 3 users, an approved studio, and V7 studio request rows across all 12 tables. */
  @Given("authentication state is clean and V7 studio request RLS and ACL fixture rows are seeded")
  public void v7StudioRequestRlsAndAclFixtureRowsAreSeeded() {
    v7RlsFixtureIds =
        ComposeStudioRequestDatabaseInspector.seedV7RlsFixtureData(ServingStackFixture.acquire());
  }

  /** Inspects PostgreSQL metadata for all twelve V7 tables, policies, grants, FKs, and indexes. */
  @When("the twelve V7 studio request and alias reservation table metadata are inspected")
  public void v7StudioRequestMetadataAreInspected() {
    v7SchemaMetadataAudit =
        ComposeStudioRequestDatabaseInspector.queryV7SchemaMetadata(ServingStackFixture.acquire());
  }

  /** Executes valid and invalid V7 CHECK, UNIQUE, FK, and ON DELETE RESTRICT probes as admin. */
  @When("PostgreSQL V7 studio request schema constraints are probed directly as role tayt_admin")
  public void v7StudioRequestSchemaConstraintsAreProbed() {
    v7ConstraintProbeBatch =
        ComposeStudioRequestConstraintProbes.probeV7ConstraintsAsAdmin(
            ServingStackFixture.acquire());
  }

  /** Audits V7 tayt_user DML denials, admin-only 42501 SELECT denials, and own-row RLS. */
  @When(
      "PostgreSQL V7 privileges and forced Row-Level Security policies are audited as role"
          + " tayt_user")
  public void v7PrivilegesAndForcedRlsAreAudited() {
    var fixture = ServingStackFixture.acquire();
    var ids = requireRecorded(v7RlsFixtureIds, "V7 RLS fixture IDs");
    v7RlsAuditOutcome =
        new V7RlsAuditOutcome(
            ComposeStudioRequestRlsProbes.probeV7UserWriteDenials(fixture, ids),
            ComposeStudioRequestRlsProbes.probeV7AdminOnlySelectDenials(fixture, ids),
            ComposeStudioRequestDatabaseInspector.probeV7NonUuidRlsRejections(fixture),
            ComposeStudioRequestDatabaseInspector.queryV7UserVisibility(fixture, null),
            ComposeStudioRequestDatabaseInspector.queryV7UserVisibility(fixture, ids.otherUserId()),
            ComposeStudioRequestDatabaseInspector.queryV7UserVisibility(
                fixture, ids.requesterUserId()));
  }

  /** Asserts all 12 V7 tables have zero nullable/sequential columns and dual-tier forced RLS. */
  @Then(
      "the twelve V7 studio request tables have zero nullable columns, zero sequential columns,"
          + " studios_alias_reserved_fk, and dual-tier forced Row-Level Security")
  public void v7TablesHaveExpectedMetadataAndForcedRls() {
    var audit = requireRecorded(v7SchemaMetadataAudit, "V7 schema metadata audit");
    assertThat(audit.discoveredTableCount()).isEqualTo(EXPECTED_V7_TABLE_COUNT);
    assertThat(audit.nullableColumnCount()).as("nullable columns across V7 tables").isZero();
    assertThat(audit.sequentialColumnCount()).as("sequential columns across V7 tables").isZero();
    assertThat(audit.forcedRlsTableCount()).isEqualTo(EXPECTED_V7_TABLE_COUNT);
    assertThat(audit.adminAllPolicyTableCount()).isEqualTo(EXPECTED_V7_TABLE_COUNT);
    assertThat(audit.requesterUserSelectPolicyCount()).isEqualTo(EXPECTED_REQUESTER_TABLE_COUNT);
    assertThat(audit.adminOnlyUserPolicyCount()).isZero();
    assertThat(audit.requesterUserSelectGrantCount()).isEqualTo(EXPECTED_REQUESTER_TABLE_COUNT);
    assertThat(audit.adminOnlyUserGrantCount()).isZero();
    assertThat(audit.requesterUserWriteGrantCount()).isZero();
    assertThat(audit.studioRequestsIndexCount()).isEqualTo(2);
    assertThat(audit.studiosAliasReservedFkCount()).isEqualTo(1);
    assertThat(audit.uniqueKeyConstraintCount()).isEqualTo(2);
  }

  /** Asserts valid V7 lifecycle rows succeed while UUIDv7, alias, and multiline checks fail. */
  @Then(
      "valid V7 studio request lifecycle rows succeed while invalid UUIDv7, non-UUID alias,"
          + " display_name, description, request_note, shared_reason, and private_reason"
          + " constraints are rejected")
  public void validV7RowsSucceedAndInvalidCheckConstraintsRejected() {
    var batch = requireRecorded(v7ConstraintProbeBatch, "V7 constraint probe batch");
    assertThat(batch.validProbe().exitCode())
        .as("valid V7 lifecycle insert stderr: %s", batch.validProbe().stderr())
        .isZero();
    assertThat(batch.checkInvalidProbes()).hasSize(EXPECTED_V7_CHECK_INVALID_COUNT);
    for (var probe : batch.checkInvalidProbes()) {
      assertThat(probe.exitCode())
          .as("V7 CHECK constraint exit code for %s", probe.label())
          .isNotZero();
      assertThat(probe.stderr().toLowerCase(Locale.ROOT))
          .as("V7 CHECK constraint stderr for %s", probe.label())
          .contains("violates check constraint")
          .contains("\"" + probe.expectedConstraint() + "\"")
          .contains("\"" + probe.expectedTable() + "\"");
    }
  }

  /** Asserts unreserved studio aliases, duplicate open aliases/studios, and ON DELETE RESTRICT. */
  @Then(
      "PostgreSQL enforces studios_alias_reserved_fk, open-alias and studio-id uniqueness, and ON"
          + " DELETE RESTRICT SQLSTATE 23001 across all referenced users, studios, and reserved"
          + " aliases")
  public void postgresEnforcesV7UniqueFkAndOnDeleteRestrictConstraints() {
    var batch = requireRecorded(v7ConstraintProbeBatch, "V7 constraint probe batch");
    var unreservedFk = batch.unreservedStudioFkProbe();
    assertThat(unreservedFk.exitCode()).isNotZero();
    assertThat(unreservedFk.stderr()).contains("23503");
    assertThat(unreservedFk.stderr().toLowerCase(Locale.ROOT))
        .contains("studios_alias_reserved_fk");
    assertThat(batch.uniqueInvalidProbes()).hasSize(EXPECTED_V7_UNIQUE_INVALID_COUNT);
    for (var probe : batch.uniqueInvalidProbes()) {
      assertThat(probe.exitCode()).as("V7 UNIQUE exit code for %s", probe.label()).isNotZero();
      assertThat(probe.stderr().toLowerCase(Locale.ROOT))
          .contains("duplicate key value violates unique constraint");
    }
    assertThat(batch.fkRestrictProbes()).hasSize(EXPECTED_V7_FK_RESTRICT_COUNT);
    for (var probe : batch.fkRestrictProbes()) {
      assertThat(probe.exitCode())
          .as("V7 ON DELETE RESTRICT exit code for %s", probe.label())
          .isNotZero();
      assertThat(probe.stderr())
          .as("V7 ON DELETE RESTRICT SQLSTATE 23001 for %s", probe.label())
          .contains("23001");
      assertThat(probe.stderr().toLowerCase(Locale.ROOT))
          .contains("violates restrict setting of foreign key constraint")
          .contains("\"" + probe.expectedConstraint() + "\"")
          .contains("\"" + probe.expectedTable() + "\"");
    }
  }

  /** Asserts tayt_user is denied all 36 DML writes and gets 42501 on admin-only SELECTs. */
  @Then(
      "role tayt_user is denied INSERT, UPDATE, and DELETE across all twelve V7 tables and"
          + " receives SQLSTATE 42501 permission denied on SELECT for reserved_studio_aliases,"
          + " approval_actors, rejection_actors, and private_rejection_reasons")
  public void roleTaytUserDeniedV7WritesAndAdminOnlySelectsWith42501() {
    var audit = requireRecorded(v7RlsAuditOutcome, "V7 RLS audit outcome");
    assertThat(audit.writeDenials()).hasSize(EXPECTED_V7_WRITE_DENIAL_COUNT);
    assertPermissionDeniedWith42501(audit.writeDenials());
    assertThat(audit.adminOnlySelectDenials()).hasSize(EXPECTED_V7_ADMIN_ONLY_SELECT_DENIAL_COUNT);
    assertPermissionDeniedWith42501(audit.adminOnlySelectDenials());
  }

  /** Asserts own-row RLS across all 8 requester-readable tables (0 unset/other, own+shared). */
  @Then(
      "role tayt_user sees zero rows across all eight requester-readable V7 tables when unset or"
          + " set to another user, fails closed on non-UUID subjects, and reads own requests and"
          + " shared_reason when set to the requester")
  public void roleTaytUserEnforcesOwnRowSelectAcrossEightRequesterTables() {
    var audit = requireRecorded(v7RlsAuditOutcome, "V7 RLS audit outcome");
    assertZeroRequesterRows(audit.unsetView(), "unset tayt.current_user_id");
    assertZeroRequesterRows(audit.otherUserView(), "different user tayt.current_user_id");
    assertThat(audit.nonUuidRejections()).hasSize(EXPECTED_REQUESTER_TABLE_COUNT);
    for (var rejection : audit.nonUuidRejections()) {
      assertThat(rejection.exitCode()).isNotZero();
      assertThat(rejection.stderr().toLowerCase(Locale.ROOT))
          .contains("invalid input syntax for type uuid");
    }
    var own = audit.requesterView();
    assertThat(own.requestsCount()).isEqualTo(4);
    assertThat(own.descriptionsCount()).isEqualTo(1);
    assertThat(own.notesCount()).isEqualTo(1);
    assertThat(own.openAliasesCount()).isEqualTo(1);
    assertThat(own.approvalsCount()).isEqualTo(1);
    assertThat(own.rejectionsCount()).isEqualTo(1);
    assertThat(own.sharedReasonsCount()).isEqualTo(1);
    assertThat(own.cancellationsCount()).isEqualTo(1);
    var ids = requireRecorded(v7RlsFixtureIds, "V7 RLS fixture IDs");
    assertThat(own.visibleRequestIds())
        .containsExactlyInAnyOrder(
            ids.pendingRequestId(),
            ids.approvedRequestId(),
            ids.rejectedRequestId(),
            ids.cancelledRequestId());
    assertThat(own.visibleSharedReasons())
        .isEqualTo(ComposeStudioRequestDatabaseInspector.SHARED_REJECTION_FIXTURE_TEXT);
  }

  private static void assertPermissionDeniedWith42501(
      ImmutableList<ComposeAuthDatabaseInspector.AdminTableAccessResult> results) {
    for (var denial : results) {
      assertThat(denial.exitCode())
          .as("tayt_user V7 denial exit code for %s", denial.tableName())
          .isNotZero();
      assertThat(denial.stderr())
          .as("tayt_user V7 SQLSTATE 42501 for %s", denial.tableName())
          .contains("42501");
      assertThat(denial.stderr().toLowerCase(Locale.ROOT))
          .as("tayt_user V7 permission denied stderr for %s", denial.tableName())
          .contains("permission denied");
    }
  }

  private static void assertZeroRequesterRows(
      ComposeStudioRequestDatabaseInspector.V7UserVisibilitySnapshot view, String context) {
    assertThat(view.requestsCount()).as("%s studio_requests", context).isZero();
    assertThat(view.descriptionsCount()).as("%s studio_request_descriptions", context).isZero();
    assertThat(view.notesCount()).as("%s studio_request_notes", context).isZero();
    assertThat(view.openAliasesCount()).as("%s studio_request_open_aliases", context).isZero();
    assertThat(view.approvalsCount()).as("%s studio_request_approvals", context).isZero();
    assertThat(view.rejectionsCount()).as("%s studio_request_rejections", context).isZero();
    assertThat(view.sharedReasonsCount())
        .as("%s studio_request_shared_rejection_reasons", context)
        .isZero();
    assertThat(view.cancellationsCount()).as("%s studio_request_cancellations", context).isZero();
    assertThat(view.visibleRequestIds()).as("%s visible request IDs", context).isEmpty();
    assertThat(view.visibleSharedReasons()).as("%s visible shared reasons", context).isEmpty();
  }

  private record V7RlsAuditOutcome(
      ImmutableList<ComposeAuthDatabaseInspector.AdminTableAccessResult> writeDenials,
      ImmutableList<ComposeAuthDatabaseInspector.AdminTableAccessResult> adminOnlySelectDenials,
      ImmutableList<ComposeAuthDatabaseInspector.AdminTableAccessResult> nonUuidRejections,
      ComposeStudioRequestDatabaseInspector.V7UserVisibilitySnapshot unsetView,
      ComposeStudioRequestDatabaseInspector.V7UserVisibilitySnapshot otherUserView,
      ComposeStudioRequestDatabaseInspector.V7UserVisibilitySnapshot requesterView) {}
}
