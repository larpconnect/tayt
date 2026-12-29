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
 * Cucumber step definitions verifying V5 Flyway migration history, 3NF-5NF Studio and Instance
 * Admin constraints, non-UUID alias checks, {@code tayt_user} DML revocations, and forced RLS.
 */
public final class StudioDatabaseStepDefinitions {

  private static final int EXPECTED_V5_TABLE_COUNT = 4;
  private static final int EXPECTED_V5_WRITE_DENIAL_COUNT = 12;
  private static final int EXPECTED_CORE_INVALID_CONSTRAINT_COUNT = 20;
  private static final int EXPECTED_ALIAS_INVALID_CONSTRAINT_COUNT = 24;

  private @Nullable ImmutableList<String> appliedFlywayVersions;
  private ComposeStudioDatabaseInspector.@Nullable V5SchemaMetadataAudit schemaMetadataAudit;
  private ComposeStudioConstraintProbes.@Nullable V5ConstraintProbeBatch constraintProbeBatch;
  private ComposeStudioDatabaseInspector.@Nullable V5RlsFixtureIds rlsFixtureIds;
  private @Nullable V5RlsAuditOutcome rlsAuditOutcome;

  /**
   * Seeds two users (one Instance Admin, one regular) and two studios with descriptions for V5 RLS.
   */
  @Given("authentication state is clean and V5 RLS fixture users and studios are seeded")
  public void v5RlsFixtureUsersAndStudiosAreSeeded() {
    rlsFixtureIds =
        ComposeStudioDatabaseInspector.seedV5RlsFixtureData(ServingStackFixture.acquire());
  }

  /** Queries Flyway schema history and PostgreSQL information_schema metadata for V5 tables. */
  @When("the Flyway migration history and V5 studio table metadata are inspected")
  public void flywayHistoryAndV5MetadataAreInspected() {
    var fixture = ServingStackFixture.acquire();
    appliedFlywayVersions = ComposeStudioDatabaseInspector.queryAppliedFlywayVersions(fixture);
    schemaMetadataAudit = ComposeStudioDatabaseInspector.queryV5SchemaMetadata(fixture);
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

  /** Asserts Flyway recorded successful ordered migrations 1 through 5. */
  @Then(
      "Flyway schema history contains successful versioned migrations {string}, {string}, {string},"
          + " {string}, and {string} in order")
  public void flywayHistoryContainsOrderedVersions(
      String v1, String v2, String v3, String v4, String v5) {
    assertThat(requireRecorded(appliedFlywayVersions, "applied Flyway versions"))
        .as("tayt.flyway_schema_history versions")
        .containsExactly(v1, v2, v3, v4, v5);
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
