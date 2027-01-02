package org.larpconnect.tayt.integration.cucumber;

import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;
import java.io.IOException;
import org.larpconnect.tayt.common.id.StudioAlias;

final class ComposeStudioConstraintProbes {

  static final String VALID_STUDIO_V7 = "0195a000-0000-7000-8000-000000000010";
  static final String VALID_STUDIO_V4 = "550e8400-e29b-41d4-a716-446655440010";

  private static final String DISPLAY_NAME_CONSTRAINT = "studios_display_name_check";
  private static final String DESCRIPTION_CONSTRAINT = "studio_descriptions_description_check";
  private static final String ALIAS_CONSTRAINT = "studios_alias_check";
  private static final int OVER_MAX_ALIAS_LENGTH = 64;
  private static final int OVER_MAX_DISPLAY_NAME_LENGTH = 121;
  private static final int OVER_MAX_DESCRIPTION_LENGTH = 2001;

  private ComposeStudioConstraintProbes() {}

  static V5ConstraintProbeBatch probeV5ConstraintsAsAdmin(ServingStackFixture fixture) {
    var validOutcome = runAdminRolledBack(fixture, buildValidStudioAndDescriptionSql());
    var validProbe =
        new ComposeAuthDatabaseInspector.AdminTableAccessResult(
            "valid V5 studio and description insert",
            validOutcome.exitCode(),
            validOutcome.stderr());
    var coreInvalidOutcomes = runAdminProbeList(fixture, buildCoreInvalidConstraintProbes());
    var aliasInvalidOutcomes = runAdminProbeList(fixture, buildInvalidAliasConstraintProbes());
    return new V5ConstraintProbeBatch(validProbe, coreInvalidOutcomes, aliasInvalidOutcomes);
  }

  static String studioInsertSql(
      String id, String publicId, String displayName, String alias, String updatedAtExpr) {
    return studioInsertSqlWithExpr(
        id, publicId, "'" + displayName + "'", "'" + alias + "'", updatedAtExpr);
  }

  private static String studioInsertSqlWithExpr(
      String id, String publicId, String displayNameExpr, String aliasExpr, String updatedAtExpr) {
    return "INSERT INTO tayt_user.studios "
        + "(id, public_id, display_name, alias, created_at, updated_at) VALUES ('"
        + id
        + "'::uuid, '"
        + publicId
        + "'::uuid, "
        + displayNameExpr
        + ", "
        + aliasExpr
        + ", now(), "
        + updatedAtExpr
        + ");";
  }

  private static String buildValidStudioAndDescriptionSql() {
    return "INSERT INTO tayt_admin.reserved_studio_aliases (alias) VALUES ('emerald-troupe');\n"
        + studioInsertSql(
            VALID_STUDIO_V7, VALID_STUDIO_V4, "Emerald Troupe", "emerald-troupe", "now()")
        + "\nINSERT INTO tayt_user.studio_descriptions (studio_id, description, updated_at) "
        + "VALUES ('"
        + VALID_STUDIO_V7
        + "'::uuid, 'First line\nSecond line', now());";
  }

  private static ImmutableList<SqlProbe> buildCoreInvalidConstraintProbes() {
    return ImmutableList.<SqlProbe>builder()
        .addAll(buildIdentityAndTimestampProbes())
        .addAll(buildDisplayNameProbes())
        .addAll(buildDescriptionProbes())
        .build();
  }

  private static ImmutableList<SqlProbe> buildIdentityAndTimestampProbes() {
    return ImmutableList.of(
        new SqlProbe(
            "non-UUIDv7 studios.id",
            "studios_id_uuidv7_check",
            studioInsertSql(VALID_STUDIO_V4, VALID_STUDIO_V4, "Bad Id", "bad-id-v4", "now()")),
        new SqlProbe(
            "non-UUIDv4 studios.public_id",
            "studios_public_id_uuidv4_check",
            studioInsertSql(VALID_STUDIO_V7, VALID_STUDIO_V7, "Bad Pub", "bad-pub-v7", "now()")),
        new SqlProbe(
            "updated_at before created_at",
            "studios_updated_at_after_created_check",
            studioInsertSql(
                VALID_STUDIO_V7,
                VALID_STUDIO_V4,
                "Bad Time",
                "bad-time",
                "now() - interval '1 minute'")));
  }

  private static ImmutableList<SqlProbe> buildDisplayNameProbes() {
    var overMaxDisplayName = "A".repeat(OVER_MAX_DISPLAY_NAME_LENGTH);
    return ImmutableList.of(
        new SqlProbe(
            "untrimmed display_name",
            DISPLAY_NAME_CONSTRAINT,
            studioInsertSql(VALID_STUDIO_V7, VALID_STUDIO_V4, " Padded ", "bad-name", "now()")),
        new SqlProbe(
            "display_name length 121",
            DISPLAY_NAME_CONSTRAINT,
            studioInsertSql(
                VALID_STUDIO_V7, VALID_STUDIO_V4, overMaxDisplayName, "long-name", "now()")),
        new SqlProbe(
            "LF control-char display_name",
            DISPLAY_NAME_CONSTRAINT,
            displayNameExprProbeSql("'Line1' || chr(10) || 'Line2'", "lf-name")),
        new SqlProbe(
            "tab control-char display_name",
            DISPLAY_NAME_CONSTRAINT,
            displayNameExprProbeSql("'Tab' || chr(9) || 'Name'", "tab-name")),
        new SqlProbe(
            "C1 control-char display_name",
            DISPLAY_NAME_CONSTRAINT,
            displayNameExprProbeSql("'C1' || chr(133) || 'Name'", "c1-name")),
        new SqlProbe(
            "bidi control-char display_name",
            DISPLAY_NAME_CONSTRAINT,
            displayNameExprProbeSql("'Bidi' || chr(8238) || 'Name'", "bidi-name")),
        new SqlProbe(
            "line-separator control-char display_name",
            DISPLAY_NAME_CONSTRAINT,
            displayNameExprProbeSql("'Sep' || chr(8232) || 'Name'", "sep-name")));
  }

  private static ImmutableList<SqlProbe> buildDescriptionProbes() {
    var overMaxDescription = "'" + "D".repeat(OVER_MAX_DESCRIPTION_LENGTH) + "'";
    return ImmutableList.of(
        new SqlProbe(
            "carriage-return description",
            DESCRIPTION_CONSTRAINT,
            descriptionInsertProbeSql("'Line1' || chr(13) || chr(10) || 'Line2'")),
        new SqlProbe(
            "blank description", DESCRIPTION_CONSTRAINT, descriptionInsertProbeSql("'   '")),
        new SqlProbe(
            "untrimmed description", DESCRIPTION_CONSTRAINT, descriptionInsertProbeSql("' hi '")),
        new SqlProbe(
            "newline-only description",
            DESCRIPTION_CONSTRAINT,
            descriptionInsertProbeSql("chr(10) || chr(10)")),
        new SqlProbe(
            "description length 2001",
            DESCRIPTION_CONSTRAINT,
            descriptionInsertProbeSql(overMaxDescription)),
        new SqlProbe(
            "BEL control-char description",
            DESCRIPTION_CONSTRAINT,
            descriptionInsertProbeSql("'Bell' || chr(7) || 'Text'")),
        new SqlProbe(
            "tab control-char description",
            DESCRIPTION_CONSTRAINT,
            descriptionInsertProbeSql("'Tab' || chr(9) || 'Text'")),
        new SqlProbe(
            "C1 control-char description",
            DESCRIPTION_CONSTRAINT,
            descriptionInsertProbeSql("'C1' || chr(133) || 'Text'")),
        new SqlProbe(
            "bidi control-char description",
            DESCRIPTION_CONSTRAINT,
            descriptionInsertProbeSql("'Bidi' || chr(8238) || 'Text'")),
        new SqlProbe(
            "line-separator control-char description",
            DESCRIPTION_CONSTRAINT,
            descriptionInsertProbeSql("'Sep' || chr(8232) || 'Text'")));
  }

  private static ImmutableList<SqlProbe> buildInvalidAliasConstraintProbes() {
    var probes = ImmutableList.<SqlProbe>builder();
    var invalidExamples =
        ImmutableList.of(
            "1st-guild",
            "ab",
            "a".repeat(OVER_MAX_ALIAS_LENGTH),
            "Bad_Slug",
            "bad--slug",
            "bad-",
            "a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d",
            "abcdef0123456789abcdef0123456789");
    for (var badAlias : invalidExamples) {
      probes.add(
          new SqlProbe(
              "invalid alias " + badAlias,
              ALIAS_CONSTRAINT,
              studioInsertSql(VALID_STUDIO_V7, VALID_STUDIO_V4, "Valid", badAlias, "now()")));
    }
    for (var reserved : StudioAlias.RESERVED_TOKENS) {
      probes.add(
          new SqlProbe(
              "reserved alias " + reserved,
              ALIAS_CONSTRAINT,
              studioInsertSql(VALID_STUDIO_V7, VALID_STUDIO_V4, "Valid", reserved, "now()")));
    }
    return probes.build();
  }

  private static String displayNameExprProbeSql(String displayNameExpr, String alias) {
    return studioInsertSqlWithExpr(
        VALID_STUDIO_V7, VALID_STUDIO_V4, displayNameExpr, "'" + alias + "'", "now()");
  }

  private static String descriptionInsertProbeSql(String descriptionSqlExpr) {
    return "INSERT INTO tayt_admin.reserved_studio_aliases (alias) VALUES ('emerald');\n"
        + studioInsertSql(VALID_STUDIO_V7, VALID_STUDIO_V4, "Emerald Troupe", "emerald", "now()")
        + "\nINSERT INTO tayt_user.studio_descriptions (studio_id, description, updated_at) "
        + "VALUES ('"
        + VALID_STUDIO_V7
        + "'::uuid, "
        + descriptionSqlExpr
        + ", now());";
  }

  private static ImmutableList<ConstraintProbeResult> runAdminProbeList(
      ServingStackFixture fixture, ImmutableList<SqlProbe> probes) {
    var results = ImmutableList.<ConstraintProbeResult>builder();
    for (var probe : probes) {
      var outcome = runAdminRolledBack(fixture, probe.sql());
      results.add(
          new ConstraintProbeResult(
              probe.label(), probe.expectedConstraint(), outcome.exitCode(), outcome.stderr()));
    }
    return results.build();
  }

  private static ComposeDatabaseSupport.CommandOutcome runAdminRolledBack(
      ServingStackFixture fixture, String statementsSql) {
    var script = "BEGIN;\n" + statementsSql + "\nROLLBACK;\n";
    try {
      var result =
          fixture
              .databaseContainer()
              .execInContainer(
                  "env",
                  "PGPASSWORD=" + fixture.databaseCredentials().adminPassword(),
                  "PGOPTIONS=" + ComposeDatabaseSupport.PSQL_TIMEOUT_OPTIONS,
                  "/bin/sh",
                  "-c",
                  "printf '%s' \"$1\" | psql -v ON_ERROR_STOP=1 -q -h 127.0.0.1 -U "
                      + ServingStackFixture.DATABASE_ADMIN
                      + " -d "
                      + ServingStackFixture.DATABASE_NAME
                      + " -tA",
                  "sh",
                  script);
      return new ComposeDatabaseSupport.CommandOutcome(result.getExitCode(), result.getStderr());
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted executing admin constraint probe", ex);
    } catch (IOException ex) {
      throw new IllegalStateException("Failed executing admin constraint probe", ex);
    }
  }

  @Immutable
  private record SqlProbe(String label, String expectedConstraint, String sql) {}

  @Immutable
  record ConstraintProbeResult(
      String label, String expectedConstraint, int exitCode, String stderr) {}

  @Immutable
  record V5ConstraintProbeBatch(
      ComposeAuthDatabaseInspector.AdminTableAccessResult validProbe,
      ImmutableList<ConstraintProbeResult> coreInvalidProbes,
      ImmutableList<ConstraintProbeResult> aliasInvalidProbes) {}
}
