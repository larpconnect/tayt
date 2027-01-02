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
 * Cucumber step definitions verifying V1 through V6 Flyway migration history, 3NF-5NF Studio,
 * Instance Admin, and Studio Invite constraints, non-UUID alias checks, {@code tayt_user} DML
 * revocations and complete V6 access denials, and forced RLS.
 */
public final class StudioDatabaseStepDefinitions {

  private static final int EXPECTED_V5_TABLE_COUNT = 4;
  private static final int EXPECTED_V5_WRITE_DENIAL_COUNT = 12;
  private static final int EXPECTED_CORE_INVALID_CONSTRAINT_COUNT = 20;
  private static final int EXPECTED_ALIAS_INVALID_CONSTRAINT_COUNT = 24;
  private static final int EXPECTED_V6_TABLE_COUNT = 5;
  private static final int EXPECTED_V6_CHECK_INVALID_COUNT = 23;
  private static final int EXPECTED_V6_UNIQUE_INVALID_COUNT = 2;
  private static final int EXPECTED_V6_FK_RESTRICT_COUNT = 4;
  private static final int EXPECTED_V6_UNIQUE_KEY_COUNT = 2;
  private static final int EXPECTED_V6_USER_DENIAL_COUNT = 40;

  private @Nullable ImmutableList<String> appliedFlywayVersions;
  private ComposeStudioDatabaseInspector.@Nullable V5SchemaMetadataAudit schemaMetadataAudit;
  private ComposeStudioInviteDatabaseInspector.@Nullable V6SchemaMetadataAudit
      v6SchemaMetadataAudit;
  private ComposeStudioConstraintProbes.@Nullable V5ConstraintProbeBatch constraintProbeBatch;
  private ComposeStudioInviteConstraintProbes.@Nullable V6ConstraintProbeBatch
      v6ConstraintProbeBatch;
  private ComposeStudioDatabaseInspector.@Nullable V5RlsFixtureIds rlsFixtureIds;
  private @Nullable V5RlsAuditOutcome rlsAuditOutcome;
  private ComposeStudioInviteDatabaseInspector.@Nullable V6AclFixtureIds v6AclFixtureIds;
  private @Nullable ImmutableList<ComposeAuthDatabaseInspector.AdminTableAccessResult>
      v6UserAccessDenials;

  /**
   * Seeds two users (one Instance Admin, one regular) and two studios with descriptions for V5 RLS.
   */
  @Given("authentication state is clean and V5 RLS fixture users and studios are seeded")
  public void v5RlsFixtureUsersAndStudiosAreSeeded() {
    rlsFixtureIds =
        ComposeStudioDatabaseInspector.seedV5RlsFixtureData(ServingStackFixture.acquire());
  }

  /** Seeds fixture rows across all five V6 studio invite tables for tayt_user ACL auditing. */
  @Given("authentication state is clean and V6 studio invite ACL fixture rows are seeded")
  public void v6StudioInviteAclFixtureRowsAreSeeded() {
    v6AclFixtureIds =
        ComposeStudioInviteDatabaseInspector.seedV6AclFixtureData(ServingStackFixture.acquire());
  }

  /** Queries Flyway schema history and PostgreSQL metadata for V5 and V6 tables. */
  @When("the Flyway migration history and V5 and V6 studio table metadata are inspected")
  public void flywayHistoryAndV5AndV6MetadataAreInspected() {
    var fixture = ServingStackFixture.acquire();
    appliedFlywayVersions = ComposeStudioDatabaseInspector.queryAppliedFlywayVersions(fixture);
    schemaMetadataAudit = ComposeStudioDatabaseInspector.queryV5SchemaMetadata(fixture);
    v6SchemaMetadataAudit = ComposeStudioInviteDatabaseInspector.queryV6SchemaMetadata(fixture);
  }

  /** Executes valid and invalid V5 CHECK constraint probes directly as role tayt_admin. */
  @When("PostgreSQL V5 studio schema constraints are probed directly as role tayt_admin")
  public void v5StudioSchemaConstraintsAreProbed() {
    constraintProbeBatch =
        ComposeStudioConstraintProbes.probeV5ConstraintsAsAdmin(ServingStackFixture.acquire());
  }

  /**
   * Audits tayt_user DML denials, unset/non-UUID fail-closed RLS, directory reads, and own-row
   * visibility.
   */
  @When(
      "PostgreSQL V5 privileges and forced Row-Level Security policies are audited as role"
          + " tayt_user")
  public void v5PrivilegesAndForcedRlsAreAudited() {
    var fixture = ServingStackFixture.acquire();
    var ids = requireRecorded(rlsFixtureIds, "V5 RLS fixture IDs");
    rlsAuditOutcome =
        new V5RlsAuditOutcome(
            ComposeStudioDatabaseInspector.probeV5UserWriteDenials(fixture, ids),
            ComposeStudioDatabaseInspector.probeV5NonUuidRlsRejections(fixture),
            ComposeStudioDatabaseInspector.queryV5RlsVisibility(fixture, null),
            ComposeStudioDatabaseInspector.queryV5RlsVisibility(fixture, ids.adminUserId()),
            ComposeStudioDatabaseInspector.queryV5RlsVisibility(fixture, ids.regularUserId()));
  }

  /** Executes valid and invalid V6 CHECK and UNIQUE probes directly as role tayt_admin. */
  @When("PostgreSQL V6 studio invite schema constraints are probed directly as role tayt_admin")
  public void v6StudioInviteSchemaConstraintsAreProbed() {
    v6ConstraintProbeBatch =
        ComposeStudioInviteConstraintProbes.probeV6ConstraintsAsAdmin(
            ServingStackFixture.acquire());
  }

  /** Audits tayt_user SELECT, INSERT, UPDATE, and DELETE denials across all five V6 tables. */
  @When("PostgreSQL V6 studio invite privileges are audited as role tayt_user")
  public void v6StudioInvitePrivilegesAreAudited() {
    var fixture = ServingStackFixture.acquire();
    var ids = requireRecorded(v6AclFixtureIds, "V6 ACL fixture IDs");
    v6UserAccessDenials =
        ComposeStudioInviteDatabaseInspector.probeV6UserAccessDenials(fixture, ids);
  }

  /** Asserts Flyway recorded successful ordered migrations 1 through 7. */
  @Then(
      "Flyway schema history contains successful versioned migrations {string}, {string}, {string},"
          + " {string}, {string}, {string}, and {string} in order")
  public void flywayHistoryContainsOrderedVersions(
      String v1, String v2, String v3, String v4, String v5, String v6, String v7) {
    assertThat(requireRecorded(appliedFlywayVersions, "applied Flyway versions"))
        .as("tayt.flyway_schema_history versions")
        .containsExactly(v1, v2, v3, v4, v5, v6, v7);
  }

  /** Asserts all four V5 tables exist with zero nullable columns and zero sequential columns. */
  @Then(
      "the four V5 studio and instance admin tables have zero nullable columns and zero sequential"
          + " columns")
  public void v5TablesHaveZeroNullableAndZeroSequentialColumns() {
    var audit = requireRecorded(schemaMetadataAudit, "V5 schema metadata audit");
    assertThat(audit.discoveredTableCount())
        .as("discovered V5 table count")
        .isEqualTo(EXPECTED_V5_TABLE_COUNT);
    assertThat(audit.nullableColumnCount()).as("nullable columns across V5 tables").isZero();
    assertThat(audit.sequentialColumnCount()).as("sequential columns across V5 tables").isZero();
  }

  /** Asserts all five V6 tables have zero nullable/sequential columns, forced RLS, and index. */
  @Then(
      "the five V6 studio invite tables have zero nullable columns, zero sequential columns, and"
          + " forced admin Row-Level Security")
  public void v6TablesHaveZeroNullableSequentialColumnsAndForcedAdminRls() {
    var audit = requireRecorded(v6SchemaMetadataAudit, "V6 schema metadata audit");
    assertThat(audit.discoveredTableCount())
        .as("discovered V6 table count")
        .isEqualTo(EXPECTED_V6_TABLE_COUNT);
    assertThat(audit.nullableColumnCount()).as("nullable columns across V6 tables").isZero();
    assertThat(audit.sequentialColumnCount()).as("sequential columns across V6 tables").isZero();
    assertThat(audit.forcedRlsTableCount())
        .as("V6 tables with ENABLE + FORCE ROW LEVEL SECURITY")
        .isEqualTo(EXPECTED_V6_TABLE_COUNT);
    assertThat(audit.adminAllPolicyTableCount())
        .as("V6 tables with FOR ALL TO tayt, tayt_admin policy")
        .isEqualTo(EXPECTED_V6_TABLE_COUNT);
    assertThat(audit.userPolicyCount()).as("V6 RLS policies granting tayt_user").isZero();
    assertThat(audit.createdAtDescIndexCount())
        .as("studio_invites (created_at DESC, id DESC) keyset index")
        .isGreaterThanOrEqualTo(1);
    assertThat(audit.uniqueKeyConstraintCount())
        .as("unique constraints on studio_invites(token_sha256) and redemptions(studio_id)")
        .isEqualTo(EXPECTED_V6_UNIQUE_KEY_COUNT);
  }

  /**
   * Asserts valid V6 lifecycle rows succeed while all 23 invalid CHECK constraints are rejected.
   */
  @Then(
      "valid V6 studio invite and child lifecycle rows succeed while invalid UUIDv7, token_sha256,"
          + " expiry, label, and email constraints are rejected")
  public void validV6RowsSucceedAndInvalidCheckConstraintsRejected() {
    var batch = requireRecorded(v6ConstraintProbeBatch, "V6 constraint probe batch");
    assertThat(batch.validProbe().exitCode())
        .as("valid V6 insert stderr: %s", batch.validProbe().stderr())
        .isZero();
    assertThat(batch.checkInvalidProbes()).hasSize(EXPECTED_V6_CHECK_INVALID_COUNT);
    for (var probe : batch.checkInvalidProbes()) {
      assertThat(probe.exitCode())
          .as("V6 CHECK constraint exit code for %s", probe.label())
          .isNotZero();
      assertThat(probe.stderr().toLowerCase(Locale.ROOT))
          .as("V6 CHECK constraint violation stderr for %s", probe.label())
          .contains("violates check constraint")
          .contains("\"" + probe.expectedTable() + "\"");
    }
  }

  /** Asserts PostgreSQL rejects duplicate token_sha256 and duplicate redeemed studio_id rows. */
  @Then(
      "PostgreSQL rejects duplicate studio_invites token_sha256 and duplicate"
          + " studio_invite_redemptions studio_id rows")
  public void postgresRejectsDuplicateV6UniqueRows() {
    var batch = requireRecorded(v6ConstraintProbeBatch, "V6 constraint probe batch");
    assertThat(batch.uniqueInvalidProbes()).hasSize(EXPECTED_V6_UNIQUE_INVALID_COUNT);
    for (var probe : batch.uniqueInvalidProbes()) {
      assertThat(probe.exitCode())
          .as("V6 UNIQUE constraint exit code for %s", probe.label())
          .isNotZero();
      assertThat(probe.stderr().toLowerCase(Locale.ROOT))
          .as("V6 UNIQUE constraint violation stderr for %s", probe.label())
          .contains("duplicate key value violates unique constraint");
    }
  }

  /**
   * Asserts PostgreSQL rejects deleting referenced invite creators, redeemed studios, redeemers,
   * and revokers with ON DELETE RESTRICT SQLSTATE 23001 (restrict_violation).
   */
  @Then(
      "PostgreSQL rejects deleting referenced studio invite creators, redeemed studios, redeemers,"
          + " and revokers with ON DELETE RESTRICT SQLSTATE 23001")
  public void postgresRejectsDeletingReferencedV6ActorsAndStudiosWithFkViolation() {
    var batch = requireRecorded(v6ConstraintProbeBatch, "V6 constraint probe batch");
    assertThat(batch.fkRestrictProbes()).hasSize(EXPECTED_V6_FK_RESTRICT_COUNT);
    for (var probe : batch.fkRestrictProbes()) {
      assertThat(probe.exitCode())
          .as("V6 ON DELETE RESTRICT exit code for %s", probe.label())
          .isNotZero();
      assertThat(probe.stderr())
          .as("V6 ON DELETE RESTRICT SQLSTATE 23001 for %s", probe.label())
          .contains("23001");
      assertThat(probe.stderr().toLowerCase(Locale.ROOT))
          .as("V6 ON DELETE RESTRICT foreign key violation stderr for %s", probe.label())
          .contains("violates restrict setting of foreign key constraint")
          .contains("\"" + probe.expectedConstraint() + "\"")
          .contains("\"" + probe.expectedTable() + "\"");
    }
  }

  /** Asserts tayt_user is denied SELECT, INSERT, UPDATE, and DELETE on all five V6 tables. */
  @Then(
      "role tayt_user is denied SELECT, INSERT, UPDATE, and DELETE across all five V6 studio"
          + " invite tables with and without tayt.current_user_id set")
  public void roleTaytUserDeniedAllAccessToV6Tables() {
    var denials = requireRecorded(v6UserAccessDenials, "V6 tayt_user access denials");
    assertThat(denials).hasSize(EXPECTED_V6_USER_DENIAL_COUNT);
    for (var denial : denials) {
      assertThat(denial.exitCode())
          .as("tayt_user V6 denial exit code for %s", denial.tableName())
          .isNotZero();
      assertThat(denial.stderr().toLowerCase(Locale.ROOT))
          .as("tayt_user V6 permission denied stderr for %s", denial.tableName())
          .contains("permission denied");
    }
  }

  /** Asserts valid V5 studio/description rows succeed while invalid core CHECK constraints fail. */
  @Then(
      "valid V5 studio and description rows succeed while invalid UUID versions, timestamps,"
          + " display names, and descriptions are rejected")
  public void validV5RowsSucceedAndCoreInvalidConstraintsRejected() {
    var batch = requireRecorded(constraintProbeBatch, "V5 constraint probe batch");
    assertThat(batch.validProbe().exitCode())
        .as("valid V5 insert stderr: %s", batch.validProbe().stderr())
        .isZero();
    assertThat(batch.coreInvalidProbes()).hasSize(EXPECTED_CORE_INVALID_CONSTRAINT_COUNT);
    assertAllConstraintViolations(batch.coreInvalidProbes());
  }

  /** Asserts invalid, reserved, hyphenated UUID, and 32-hex UUID studio aliases are rejected. */
  @Then(
      "PostgreSQL rejects leading-digit, malformed, reserved-token, hyphenated UUID, and 32-hex"
          + " UUID studio aliases")
  public void postgresRejectsInvalidAndUuidShapedAliases() {
    var batch = requireRecorded(constraintProbeBatch, "V5 constraint probe batch");
    assertThat(batch.aliasInvalidProbes()).hasSize(EXPECTED_ALIAS_INVALID_CONSTRAINT_COUNT);
    assertAllConstraintViolations(batch.aliasInvalidProbes());
  }

  /** Asserts role tayt_user is denied INSERT, UPDATE, and DELETE on all four V5 tables. */
  @Then(
      "role tayt_user is denied INSERT, UPDATE, and DELETE across all four V5 studio and instance"
          + " admin tables")
  public void roleTaytUserDeniedV5Writes() {
    var denials = requireRecorded(rlsAuditOutcome, "V5 RLS audit outcome").writeDenials();
    assertThat(denials).hasSize(EXPECTED_V5_WRITE_DENIAL_COUNT);
    for (var denial : denials) {
      assertThat(denial.exitCode())
          .as("tayt_user exit code for %s", denial.tableName())
          .isNotZero();
      assertThat(denial.stderr().toLowerCase(Locale.ROOT))
          .as("tayt_user permission denied stderr for %s", denial.tableName())
          .contains("permission denied");
    }
  }

  /**
   * Asserts role tayt_user sees zero rows across all four V5 tables when current_user_id is unset.
   */
  @Then(
      "role tayt_user sees zero rows across all four V5 tables when tayt.current_user_id is unset")
  public void roleTaytUserSeesZeroV5RowsWhenUnset() {
    var unset = requireRecorded(rlsAuditOutcome, "V5 RLS audit outcome").unsetView();
    assertThat(unset.instanceAdminsCount()).as("unset instance_admins count").isZero();
    assertThat(unset.studiosCount()).as("unset studios count").isZero();
    assertThat(unset.studioDescriptionsCount()).as("unset studio_descriptions count").isZero();
    assertThat(unset.studioAdminsCount()).as("unset studio_admins count").isZero();
  }

  /**
   * Asserts role tayt_user fails closed with a UUID syntax error across all four V5 tables when
   * {@code tayt.current_user_id} is non-UUID.
   */
  @Then(
      "role tayt_user fails closed with a UUID syntax error across all four V5 tables when"
          + " tayt.current_user_id is non-UUID")
  public void roleTaytUserFailsClosedWithUuidSyntaxErrorWhenNonUuid() {
    var rejections = requireRecorded(rlsAuditOutcome, "V5 RLS audit outcome").nonUuidRejections();
    assertThat(rejections).hasSize(EXPECTED_V5_TABLE_COUNT);
    for (var rejection : rejections) {
      assertThat(rejection.exitCode())
          .as("non-UUID RLS exit code for %s", rejection.tableName())
          .isNotZero();
      assertThat(rejection.stderr().toLowerCase(Locale.ROOT))
          .as("non-UUID RLS stderr for %s", rejection.tableName())
          .contains("invalid input syntax for type uuid");
    }
  }

  /** Asserts directory-readable studios/descriptions and non-recursive own-row admin visibility. */
  @Then(
      "role tayt_user reads all directory studios and descriptions while seeing only own-row"
          + " instance_admins and studio_admins without policy recursion")
  public void roleTaytUserReadsDirectoryAndOwnRowAdminsWithoutRecursion() {
    var ids = requireRecorded(rlsFixtureIds, "V5 RLS fixture IDs");
    var audit = requireRecorded(rlsAuditOutcome, "V5 RLS audit outcome");

    var adminView = audit.adminUserView();
    assertThat(adminView.studiosCount()).isEqualTo(2);
    assertThat(adminView.visibleStudioIds())
        .containsExactlyInAnyOrder(ids.firstStudioId(), ids.secondStudioId());
    assertThat(adminView.studioDescriptionsCount()).isEqualTo(2);
    assertThat(adminView.visibleDescriptionStudioIds())
        .containsExactlyInAnyOrder(ids.firstStudioId(), ids.secondStudioId());
    assertThat(adminView.instanceAdminsCount()).isEqualTo(1);
    assertThat(adminView.visibleInstanceAdminUserIds()).containsExactly(ids.adminUserId());
    assertThat(adminView.studioAdminsCount()).isEqualTo(1);
    assertThat(adminView.visibleStudioAdminStudioIds()).containsExactly(ids.firstStudioId());

    var regularView = audit.regularUserView();
    assertThat(regularView.studiosCount()).isEqualTo(2);
    assertThat(regularView.visibleStudioIds())
        .containsExactlyInAnyOrder(ids.firstStudioId(), ids.secondStudioId());
    assertThat(regularView.studioDescriptionsCount()).isEqualTo(2);
    assertThat(regularView.visibleDescriptionStudioIds())
        .containsExactlyInAnyOrder(ids.firstStudioId(), ids.secondStudioId());
    assertThat(regularView.instanceAdminsCount()).isZero();
    assertThat(regularView.visibleInstanceAdminUserIds()).isEmpty();
    assertThat(regularView.studioAdminsCount()).isEqualTo(1);
    assertThat(regularView.visibleStudioAdminStudioIds()).containsExactly(ids.secondStudioId());
  }

  private static void assertAllConstraintViolations(
      ImmutableList<ComposeStudioConstraintProbes.ConstraintProbeResult> results) {
    for (var probe : results) {
      assertThat(probe.exitCode())
          .as("constraint failure exit code for %s", probe.label())
          .isNotZero();
      assertThat(probe.stderr().toLowerCase(Locale.ROOT))
          .as("CHECK constraint violation stderr for %s", probe.label())
          .contains("check constraint")
          .contains(probe.expectedConstraint());
    }
  }

  private record V5RlsAuditOutcome(
      ImmutableList<ComposeAuthDatabaseInspector.AdminTableAccessResult> writeDenials,
      ImmutableList<ComposeAuthDatabaseInspector.AdminTableAccessResult> nonUuidRejections,
      ComposeStudioDatabaseInspector.V5RlsVisibilitySnapshot unsetView,
      ComposeStudioDatabaseInspector.V5RlsVisibilitySnapshot adminUserView,
      ComposeStudioDatabaseInspector.V5RlsVisibilitySnapshot regularUserView) {}
}
