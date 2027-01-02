package org.larpconnect.tayt.integration.cucumber;

import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;

final class ComposeStudioInviteConstraintProbes {

  private static final String USER_V7 = "0195a000-0000-7000-8000-000000000601";
  private static final String USER_V4 = "550e8400-e29b-41d4-a716-446655440601";
  private static final String SECOND_USER_V7 = "0195a000-0000-7000-8000-000000000602";
  private static final String SECOND_USER_V4 = "550e8400-e29b-41d4-a716-446655440602";
  private static final String STUDIO_V7 = "0195a000-0000-7000-8000-000000000611";
  private static final String STUDIO_V4 = "550e8400-e29b-41d4-a716-446655440611";
  private static final String INVITE_ONE_V7 = "0195a000-0000-7000-8000-000000000621";
  private static final String INVITE_TWO_V7 = "0195a000-0000-7000-8000-000000000622";
  private static final String NON_V7_INVITE_ID = "550e8400-e29b-41d4-a716-446655440621";
  private static final String HASH_ONE_HEX = "11".repeat(32);
  private static final String HASH_TWO_HEX = "22".repeat(32);
  private static final String INVITES_TABLE = "studio_invites";
  private static final String LABELS_TABLE = "studio_invite_labels";
  private static final String EMAIL_RESTRICTIONS_TABLE = "studio_invite_email_restrictions";
  private static final String REDEMPTIONS_TABLE = "studio_invite_redemptions";
  private static final String REVOCATIONS_TABLE = "studio_invite_revocations";
  private static final String VERBOSE_PSQL_PREFIX = "\\set VERBOSITY verbose\n";
  private static final int MAX_VALID_LABEL_LENGTH = 255;
  private static final int OVER_MAX_LABEL_LENGTH = 256;
  private static final int OVER_MAX_EMAIL_LOCAL_LENGTH = 309;

  private ComposeStudioInviteConstraintProbes() {}

  static V6ConstraintProbeBatch probeV6ConstraintsAsAdmin(ServingStackFixture fixture) {
    var validOutcome =
        ComposeStudioInviteDatabaseInspector.runAdminRolledBack(
            fixture, buildValidLifecycleInsertSql());
    var validProbe =
        new ComposeAuthDatabaseInspector.AdminTableAccessResult(
            "valid V6 studio invite lifecycle insert",
            validOutcome.exitCode(),
            validOutcome.stderr());
    var checkInvalidResults = runCheckProbes(fixture, buildCheckInvalidProbes());
    var uniqueInvalidResults = runUniqueProbes(fixture, buildUniqueInvalidProbes());
    var fkRestrictResults = runFkRestrictProbes(fixture, buildFkRestrictProbes());
    return new V6ConstraintProbeBatch(
        validProbe, checkInvalidResults, uniqueInvalidResults, fkRestrictResults);
  }

  private static String buildSeedUserSql() {
    return seedUserRowSql(USER_V7, USER_V4);
  }

  private static String seedUserRowSql(String id, String publicId) {
    return "INSERT INTO tayt_user.users (id, public_id, created_at) VALUES ('"
        + id
        + "'::uuid, '"
        + publicId
        + "'::uuid, now());";
  }

  private static String buildSeedUserAndStudioSql() {
    return buildSeedUserSql()
        + "\nINSERT INTO tayt_admin.reserved_studio_aliases (alias) VALUES ('ivory-spire');"
        + "\nINSERT INTO tayt_user.studios "
        + "(id, public_id, display_name, alias, created_at, updated_at) VALUES ('"
        + STUDIO_V7
        + "'::uuid, '"
        + STUDIO_V4
        + "'::uuid, 'Ivory Spire', 'ivory-spire', now(), now());";
  }

  private static String inviteInsertSql(
      String id, String tokenByteaExpr, String createdAtExpr, String expiresAtExpr) {
    return "INSERT INTO tayt_admin.studio_invites "
        + "(id, token_sha256, created_by_user_id, created_at, expires_at) VALUES ('"
        + id
        + "'::uuid, "
        + tokenByteaExpr
        + ", '"
        + USER_V7
        + "'::uuid, "
        + createdAtExpr
        + ", "
        + expiresAtExpr
        + ");";
  }

  private static String buildValidLifecycleInsertSql() {
    var maxValidLabel = "L".repeat(MAX_VALID_LABEL_LENGTH);
    return buildSeedUserAndStudioSql()
        + "\n"
        + inviteInsertSql(
            INVITE_ONE_V7,
            "decode('" + HASH_ONE_HEX + "', 'hex')",
            "now()",
            "now() + interval '7 days'")
        + "\nINSERT INTO tayt_admin.studio_invite_email_restrictions (invite_id, email) "
        + "VALUES ('"
        + INVITE_ONE_V7
        + "'::uuid, 'alice@example.org');"
        + "\nINSERT INTO tayt_admin.studio_invite_labels (invite_id, label) VALUES ('"
        + INVITE_ONE_V7
        + "'::uuid, '"
        + maxValidLabel
        + "');"
        + "\nINSERT INTO tayt_admin.studio_invite_redemptions "
        + "(invite_id, studio_id, redeemed_by_user_id, redeemed_at) VALUES ('"
        + INVITE_ONE_V7
        + "'::uuid, '"
        + STUDIO_V7
        + "'::uuid, '"
        + USER_V7
        + "'::uuid, now());"
        + "\n"
        + inviteInsertSql(
            INVITE_TWO_V7,
            "decode('" + HASH_TWO_HEX + "', 'hex')",
            "now()",
            "now() + interval '7 days'")
        + "\nINSERT INTO tayt_admin.studio_invite_revocations "
        + "(invite_id, revoked_by_user_id, revoked_at) VALUES ('"
        + INVITE_TWO_V7
        + "'::uuid, '"
        + USER_V7
        + "'::uuid, now());";
  }

  private static ImmutableList<CheckSqlProbe> buildCheckInvalidProbes() {
    return ImmutableList.<CheckSqlProbe>builder()
        .addAll(buildCoreInviteCheckProbes())
        .addAll(buildLabelCheckProbes())
        .addAll(buildEmailRestrictionCheckProbes())
        .build();
  }

  private static ImmutableList<CheckSqlProbe> buildCoreInviteCheckProbes() {
    var validHashExpr = "decode('" + HASH_ONE_HEX + "', 'hex')";
    var validExpiry = "now() + interval '7 days'";
    return ImmutableList.of(
        new CheckSqlProbe(
            "non-UUIDv7 studio_invites.id",
            INVITES_TABLE,
            seedUserAndInviteSql(NON_V7_INVITE_ID, validHashExpr, "now()", validExpiry)),
        new CheckSqlProbe(
            "31-byte token_sha256",
            INVITES_TABLE,
            seedUserAndInviteSql(
                INVITE_ONE_V7, "decode(repeat('ab', 31), 'hex')", "now()", validExpiry)),
        new CheckSqlProbe(
            "33-byte token_sha256",
            INVITES_TABLE,
            seedUserAndInviteSql(
                INVITE_ONE_V7, "decode(repeat('ab', 33), 'hex')", "now()", validExpiry)),
        new CheckSqlProbe(
            "expires_at equal to created_at",
            INVITES_TABLE,
            seedUserAndInviteSql(
                INVITE_ONE_V7,
                validHashExpr,
                "TIMESTAMPTZ '2026-12-29T00:00:00Z'",
                "TIMESTAMPTZ '2026-12-29T00:00:00Z'")),
        new CheckSqlProbe(
            "expires_at before created_at",
            INVITES_TABLE,
            seedUserAndInviteSql(
                INVITE_ONE_V7, validHashExpr, "now()", "now() - interval '1 minute'")));
  }

  private static ImmutableList<CheckSqlProbe> buildLabelCheckProbes() {
    var overMaxLabel = "'" + "L".repeat(OVER_MAX_LABEL_LENGTH) + "'";
    return ImmutableList.of(
        new CheckSqlProbe("empty label", LABELS_TABLE, labelProbeSql("''")),
        new CheckSqlProbe("blank label", LABELS_TABLE, labelProbeSql("'   '")),
        new CheckSqlProbe("untrimmed label", LABELS_TABLE, labelProbeSql("' padded '")),
        new CheckSqlProbe("label length 256", LABELS_TABLE, labelProbeSql(overMaxLabel)),
        new CheckSqlProbe(
            "LF newline label", LABELS_TABLE, labelProbeSql("'Line1' || chr(10) || 'Line2'")),
        new CheckSqlProbe(
            "CR control-char label", LABELS_TABLE, labelProbeSql("'Line1' || chr(13) || 'Line2'")),
        new CheckSqlProbe(
            "tab control-char label", LABELS_TABLE, labelProbeSql("'Tab' || chr(9) || 'Label'")),
        new CheckSqlProbe(
            "C1 control-char label", LABELS_TABLE, labelProbeSql("'C1' || chr(133) || 'Label'")),
        new CheckSqlProbe(
            "bidi override label", LABELS_TABLE, labelProbeSql("'Bidi' || chr(8238) || 'Label'")),
        new CheckSqlProbe(
            "line-separator label", LABELS_TABLE, labelProbeSql("'Sep' || chr(8232) || 'Label'")));
  }

  private static ImmutableList<CheckSqlProbe> buildEmailRestrictionCheckProbes() {
    var overMaxEmail = "'" + "a".repeat(OVER_MAX_EMAIL_LOCAL_LENGTH) + "@example.org'";
    return ImmutableList.of(
        new CheckSqlProbe(
            "uppercase email restriction",
            EMAIL_RESTRICTIONS_TABLE,
            emailProbeSql("'Alice@Example.org'")),
        new CheckSqlProbe(
            "untrimmed email restriction",
            EMAIL_RESTRICTIONS_TABLE,
            emailProbeSql("' alice@example.org '")),
        new CheckSqlProbe(
            "missing at-sign email restriction",
            EMAIL_RESTRICTIONS_TABLE,
            emailProbeSql("'not-an-email'")),
        new CheckSqlProbe(
            "leading at-sign email restriction",
            EMAIL_RESTRICTIONS_TABLE,
            emailProbeSql("'@example.org'")),
        new CheckSqlProbe(
            "length-2 email restriction", EMAIL_RESTRICTIONS_TABLE, emailProbeSql("'a@'")),
        new CheckSqlProbe(
            "length-321 email restriction", EMAIL_RESTRICTIONS_TABLE, emailProbeSql(overMaxEmail)),
        new CheckSqlProbe(
            "whitespace email restriction",
            EMAIL_RESTRICTIONS_TABLE,
            emailProbeSql("'al ice@example.org'")),
        new CheckSqlProbe(
            "control-char email restriction",
            EMAIL_RESTRICTIONS_TABLE,
            emailProbeSql("'alice' || chr(10) || '@example.org'")));
  }

  private static ImmutableList<UniqueSqlProbe> buildUniqueInvalidProbes() {
    var hashOne = "decode('" + HASH_ONE_HEX + "', 'hex')";
    var hashTwo = "decode('" + HASH_TWO_HEX + "', 'hex')";
    var validExpiry = "now() + interval '7 days'";
    return ImmutableList.of(
        new UniqueSqlProbe(
            "duplicate studio_invites.token_sha256",
            seedUserAndInviteSql(INVITE_ONE_V7, hashOne, "now()", validExpiry)
                + "\n"
                + inviteInsertSql(INVITE_TWO_V7, hashOne, "now()", validExpiry)),
        new UniqueSqlProbe(
            "duplicate studio_invite_redemptions.studio_id",
            buildSeedUserAndStudioSql()
                + "\n"
                + inviteInsertSql(INVITE_ONE_V7, hashOne, "now()", validExpiry)
                + "\n"
                + inviteInsertSql(INVITE_TWO_V7, hashTwo, "now()", validExpiry)
                + "\n"
                + redemptionInsertSql(INVITE_ONE_V7)
                + "\n"
                + redemptionInsertSql(INVITE_TWO_V7)));
  }

  private static ImmutableList<FkRestrictSqlProbe> buildFkRestrictProbes() {
    return ImmutableList.of(
        new FkRestrictSqlProbe(
            "delete invite creator user",
            INVITES_TABLE,
            "studio_invites_created_by_user_id_fkey",
            deleteCreatorRestrictSql()),
        new FkRestrictSqlProbe(
            "delete redeemed studio",
            REDEMPTIONS_TABLE,
            "studio_invite_redemptions_studio_id_fkey",
            deleteRedeemedStudioRestrictSql()),
        new FkRestrictSqlProbe(
            "delete invite redeemer user",
            REDEMPTIONS_TABLE,
            "studio_invite_redemptions_redeemed_by_user_id_fkey",
            deleteRedeemerRestrictSql()),
        new FkRestrictSqlProbe(
            "delete invite revoker user",
            REVOCATIONS_TABLE,
            "studio_invite_revocations_revoked_by_user_id_fkey",
            deleteRevokerRestrictSql()));
  }

  private static String deleteCreatorRestrictSql() {
    return VERBOSE_PSQL_PREFIX
        + seedUserAndInviteSql(
            INVITE_ONE_V7,
            "decode('" + HASH_ONE_HEX + "', 'hex')",
            "now()",
            "now() + interval '7 days'")
        + "\nDELETE FROM tayt_user.users WHERE id = '"
        + USER_V7
        + "'::uuid;";
  }

  private static String deleteRedeemedStudioRestrictSql() {
    return VERBOSE_PSQL_PREFIX
        + buildSeedUserAndStudioSql()
        + "\n"
        + inviteInsertSql(
            INVITE_ONE_V7,
            "decode('" + HASH_ONE_HEX + "', 'hex')",
            "now()",
            "now() + interval '7 days'")
        + "\n"
        + redemptionInsertSql(INVITE_ONE_V7, USER_V7)
        + "\nDELETE FROM tayt_user.studios WHERE id = '"
        + STUDIO_V7
        + "'::uuid;";
  }

  private static String deleteRedeemerRestrictSql() {
    return VERBOSE_PSQL_PREFIX
        + buildSeedUserAndStudioSql()
        + "\n"
        + seedUserRowSql(SECOND_USER_V7, SECOND_USER_V4)
        + "\n"
        + inviteInsertSql(
            INVITE_ONE_V7,
            "decode('" + HASH_ONE_HEX + "', 'hex')",
            "now()",
            "now() + interval '7 days'")
        + "\n"
        + redemptionInsertSql(INVITE_ONE_V7, SECOND_USER_V7)
        + "\nDELETE FROM tayt_user.users WHERE id = '"
        + SECOND_USER_V7
        + "'::uuid;";
  }

  private static String deleteRevokerRestrictSql() {
    return VERBOSE_PSQL_PREFIX
        + buildSeedUserSql()
        + "\n"
        + seedUserRowSql(SECOND_USER_V7, SECOND_USER_V4)
        + "\n"
        + inviteInsertSql(
            INVITE_ONE_V7,
            "decode('" + HASH_ONE_HEX + "', 'hex')",
            "now()",
            "now() + interval '7 days'")
        + "\nINSERT INTO tayt_admin.studio_invite_revocations "
        + "(invite_id, revoked_by_user_id, revoked_at) VALUES ('"
        + INVITE_ONE_V7
        + "'::uuid, '"
        + SECOND_USER_V7
        + "'::uuid, now());"
        + "\nDELETE FROM tayt_user.users WHERE id = '"
        + SECOND_USER_V7
        + "'::uuid;";
  }

  private static String seedUserAndInviteSql(
      String id, String tokenByteaExpr, String createdAtExpr, String expiresAtExpr) {
    return buildSeedUserSql()
        + "\n"
        + inviteInsertSql(id, tokenByteaExpr, createdAtExpr, expiresAtExpr);
  }

  private static String redemptionInsertSql(String inviteId) {
    return redemptionInsertSql(inviteId, USER_V7);
  }

  private static String redemptionInsertSql(String inviteId, String redeemedByUserId) {
    return "INSERT INTO tayt_admin.studio_invite_redemptions "
        + "(invite_id, studio_id, redeemed_by_user_id, redeemed_at) VALUES ('"
        + inviteId
        + "'::uuid, '"
        + STUDIO_V7
        + "'::uuid, '"
        + redeemedByUserId
        + "'::uuid, now());";
  }

  private static String labelProbeSql(String labelSqlExpr) {
    return buildSeedUserSql()
        + "\n"
        + inviteInsertSql(
            INVITE_ONE_V7,
            "decode('" + HASH_ONE_HEX + "', 'hex')",
            "now()",
            "now() + interval '7 days'")
        + "\nINSERT INTO tayt_admin.studio_invite_labels (invite_id, label) VALUES ('"
        + INVITE_ONE_V7
        + "'::uuid, "
        + labelSqlExpr
        + ");";
  }

  private static String emailProbeSql(String emailSqlExpr) {
    return buildSeedUserSql()
        + "\n"
        + inviteInsertSql(
            INVITE_ONE_V7,
            "decode('" + HASH_ONE_HEX + "', 'hex')",
            "now()",
            "now() + interval '7 days'")
        + "\nINSERT INTO tayt_admin.studio_invite_email_restrictions (invite_id, email) VALUES ('"
        + INVITE_ONE_V7
        + "'::uuid, "
        + emailSqlExpr
        + ");";
  }

  private static ImmutableList<V6CheckProbeResult> runCheckProbes(
      ServingStackFixture fixture, ImmutableList<CheckSqlProbe> probes) {
    var results = ImmutableList.<V6CheckProbeResult>builder();
    for (var probe : probes) {
      var outcome = ComposeStudioInviteDatabaseInspector.runAdminRolledBack(fixture, probe.sql());
      results.add(
          new V6CheckProbeResult(
              probe.label(), probe.expectedTable(), outcome.exitCode(), outcome.stderr()));
    }
    return results.build();
  }

  private static ImmutableList<V6UniqueProbeResult> runUniqueProbes(
      ServingStackFixture fixture, ImmutableList<UniqueSqlProbe> probes) {
    var results = ImmutableList.<V6UniqueProbeResult>builder();
    for (var probe : probes) {
      var outcome = ComposeStudioInviteDatabaseInspector.runAdminRolledBack(fixture, probe.sql());
      results.add(new V6UniqueProbeResult(probe.label(), outcome.exitCode(), outcome.stderr()));
    }
    return results.build();
  }

  private static ImmutableList<V6FkRestrictProbeResult> runFkRestrictProbes(
      ServingStackFixture fixture, ImmutableList<FkRestrictSqlProbe> probes) {
    var results = ImmutableList.<V6FkRestrictProbeResult>builder();
    for (var probe : probes) {
      var outcome = ComposeStudioInviteDatabaseInspector.runAdminRolledBack(fixture, probe.sql());
      results.add(
          new V6FkRestrictProbeResult(
              probe.label(),
              probe.expectedTable(),
              probe.expectedConstraint(),
              outcome.exitCode(),
              outcome.stderr()));
    }
    return results.build();
  }

  @Immutable
  private record CheckSqlProbe(String label, String expectedTable, String sql) {}

  @Immutable
  private record UniqueSqlProbe(String label, String sql) {}

  @Immutable
  private record FkRestrictSqlProbe(
      String label, String expectedTable, String expectedConstraint, String sql) {}

  @Immutable
  record V6CheckProbeResult(String label, String expectedTable, int exitCode, String stderr) {}

  @Immutable
  record V6UniqueProbeResult(String label, int exitCode, String stderr) {}

  @Immutable
  record V6FkRestrictProbeResult(
      String label, String expectedTable, String expectedConstraint, int exitCode, String stderr) {}

  @Immutable
  record V6ConstraintProbeBatch(
      ComposeAuthDatabaseInspector.AdminTableAccessResult validProbe,
      ImmutableList<V6CheckProbeResult> checkInvalidProbes,
      ImmutableList<V6UniqueProbeResult> uniqueInvalidProbes,
      ImmutableList<V6FkRestrictProbeResult> fkRestrictProbes) {}
}
