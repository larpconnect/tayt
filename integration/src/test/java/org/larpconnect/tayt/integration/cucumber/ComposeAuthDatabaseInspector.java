package org.larpconnect.tayt.integration.cucumber;

import static com.google.common.base.Preconditions.checkArgument;
import static com.google.common.base.Preconditions.checkState;

import com.google.common.base.Splitter;
import com.google.common.collect.ImmutableList;
import com.google.common.collect.ImmutableSet;
import com.google.errorprone.annotations.Immutable;
import java.io.IOException;
import java.util.HexFormat;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import org.larpconnect.tayt.common.crypto.TokenDigests;

final class ComposeAuthDatabaseInspector {

  static final String MISMATCHED_ISSUER_URI = "https://mismatched.issuer.example";

  static final Pattern SAFE_EMAIL_PATTERN =
      Pattern.compile("^[a-z0-9._%+-]+@[a-z0-9.-]+\\.[a-z]{2,}$");
  private static final ImmutableSet<String> ALLOWED_COUNT_TABLES =
      ImmutableSet.of(
          "tayt_user.users",
          "tayt_user.user_profiles",
          "tayt_user.user_profile_pronouns",
          "tayt_user.user_profile_backgrounds",
          "tayt_user.user_emails",
          "tayt_user.user_email_verifications",
          "tayt_user.user_primary_emails",
          "tayt_admin.oauth_providers",
          "tayt_admin.oauth_identities",
          "tayt_admin.oauth_authorization_requests",
          "tayt_admin.user_sessions",
          "tayt_admin.user_session_factors",
          "tayt_admin.user_onboarding_completions",
          "tayt_admin.pronoun_presets",
          "tayt_admin.instance_admins",
          "tayt_user.studios",
          "tayt_user.studio_descriptions",
          "tayt_user.studio_admins",
          "tayt_admin.studio_invites",
          "tayt_admin.studio_invite_email_restrictions",
          "tayt_admin.studio_invite_labels",
          "tayt_admin.studio_invite_redemptions",
          "tayt_admin.studio_invite_revocations",
          "tayt_admin.reserved_studio_aliases",
          "tayt_admin.studio_requests",
          "tayt_admin.studio_request_descriptions",
          "tayt_admin.studio_request_notes",
          "tayt_admin.studio_request_open_aliases",
          "tayt_admin.studio_request_approvals",
          "tayt_admin.studio_request_approval_actors",
          "tayt_admin.studio_request_rejections",
          "tayt_admin.studio_request_rejection_actors",
          "tayt_admin.studio_request_shared_rejection_reasons",
          "tayt_admin.studio_request_private_rejection_reasons",
          "tayt_admin.studio_request_cancellations");
  private static final ImmutableList<String> ADMIN_TABLES =
      ImmutableList.of(
          "tayt_admin.oauth_providers",
          "tayt_admin.oauth_identities",
          "tayt_admin.oauth_authorization_requests",
          "tayt_admin.user_sessions",
          "tayt_admin.user_session_factors");
  private static final String SET_MISMATCHED_GOOGLE_ISSUER_SQL =
      "UPDATE tayt_admin.oauth_providers SET issuer_uri = '"
          + MISMATCHED_ISSUER_URI
          + "' WHERE provider_key = 'google';";
  private static final String RESTORE_GOOGLE_ISSUER_SQL =
      "UPDATE tayt_admin.oauth_providers SET issuer_uri = '"
          + ComposeOidcStubSupport.OIDC_STUB_ISSUER_URI
          + "' WHERE provider_key = 'google';";
  private static final String READ_GOOGLE_ISSUER_SQL =
      "SELECT issuer_uri FROM tayt_admin.oauth_providers WHERE provider_key = 'google';";
  private static final int USER_JOIN_FIELD_COUNT = 13;
  private static final int RLS_VIEW_FIELD_COUNT = 12;

  private ComposeAuthDatabaseInspector() {}

  static void resetAuthTables(ServingStackFixture fixture) {
    queryAsAdmin(
        fixture,
        "DELETE FROM tayt_admin.studio_requests; "
            + "DELETE FROM tayt_admin.studio_invites; "
            + "DELETE FROM tayt_user.studios; "
            + "DELETE FROM tayt_admin.reserved_studio_aliases; "
            + "DELETE FROM tayt_admin.user_onboarding_completions; "
            + "DELETE FROM tayt_user.user_profile_pronouns; "
            + "DELETE FROM tayt_user.user_profile_backgrounds; "
            + "DELETE FROM tayt_user.users; "
            + "DELETE FROM tayt_admin.oauth_authorization_requests;");
  }

  static void setMismatchedGoogleProviderIssuerUri(ServingStackFixture fixture) {
    queryAsAdmin(fixture, SET_MISMATCHED_GOOGLE_ISSUER_SQL);
    var actual = readGoogleProviderIssuerUri(fixture);
    checkState(
        MISMATCHED_ISSUER_URI.equals(actual),
        "Expected updated google issuer_uri '%s' but got '%s'",
        MISMATCHED_ISSUER_URI,
        actual);
  }

  static void restoreGoogleProviderIssuerUri(ServingStackFixture fixture) {
    queryAsAdmin(fixture, RESTORE_GOOGLE_ISSUER_SQL);
    var actual = readGoogleProviderIssuerUri(fixture);
    checkState(
        ComposeOidcStubSupport.OIDC_STUB_ISSUER_URI.equals(actual),
        "Expected restored google issuer_uri '%s' but got '%s'",
        ComposeOidcStubSupport.OIDC_STUB_ISSUER_URI,
        actual);
  }

  static String readGoogleProviderIssuerUri(ServingStackFixture fixture) {
    return queryAsAdmin(fixture, READ_GOOGLE_ISSUER_SQL);
  }

  static PersistedUserSnapshot inspectPersistedUserByEmail(
      ServingStackFixture fixture, String normalizedEmail) {
    checkArgument(
        SAFE_EMAIL_PATTERN.matcher(normalizedEmail).matches(),
        "Unexpected normalized email: %s",
        normalizedEmail);
    var raw = queryAsAdmin(fixture, buildPersistedUserQuery(normalizedEmail));
    return parsePersistedUserSnapshot(raw, normalizedEmail);
  }

  private static String buildPersistedUserQuery(String normalizedEmail) {
    return "SELECT "
        + "u.id::text || '|' || u.public_id::text || '|' || p.display_name || '|' "
        + "|| e.id::text || '|' || e.email || '|' || v.verified_at::text || '|' "
        + "|| pe.user_email_id::text || '|' || op.provider_key || '|' || op.issuer_uri || '|' "
        + "|| op.enabled::text || '|' || oi.subject || '|' "
        + "|| (SELECT count(*) FROM tayt_admin.user_sessions s WHERE s.user_id = u.id)::text "
        + "|| '|' "
        + "|| (SELECT count(*) FROM tayt_admin.oauth_authorization_requests)::text "
        + "FROM tayt_user.users u "
        + "JOIN tayt_user.user_profiles p ON p.user_id = u.id "
        + "JOIN tayt_user.user_emails e ON e.user_id = u.id "
        + "JOIN tayt_user.user_email_verifications v ON v.user_email_id = e.id "
        + "JOIN tayt_user.user_primary_emails pe "
        + "  ON pe.user_id = u.id AND pe.user_email_id = e.id "
        + "JOIN tayt_admin.oauth_identities oi ON oi.user_id = u.id "
        + "JOIN tayt_admin.oauth_providers op ON op.id = oi.provider_id "
        + "WHERE e.email = '"
        + normalizedEmail
        + "';";
  }

  private static PersistedUserSnapshot parsePersistedUserSnapshot(
      String raw, String normalizedEmail) {
    var fields = Splitter.on('|').splitToList(raw);
    checkState(
        fields.size() == USER_JOIN_FIELD_COUNT,
        "Expected %s joined 3NF-5NF user fields for %s but got '%s'",
        USER_JOIN_FIELD_COUNT,
        normalizedEmail,
        raw);
    return new PersistedUserSnapshot(
        UUID.fromString(fields.get(0)),
        UUID.fromString(fields.get(1)),
        fields.get(2),
        UUID.fromString(fields.get(3)),
        fields.get(4),
        fields.get(5),
        UUID.fromString(fields.get(6)),
        fields.get(7),
        fields.get(8),
        Boolean.parseBoolean(fields.get(9)),
        fields.get(10),
        Integer.parseInt(fields.get(11)),
        Integer.parseInt(fields.get(12)));
  }

  static int countSessionsMatchingRawToken(ServingStackFixture fixture, String rawSessionToken) {
    var digestHex = HexFormat.of().formatHex(TokenDigests.sha256(rawSessionToken));
    var sql =
        "SELECT count(*) FROM tayt_admin.user_sessions WHERE token_hash = decode('"
            + digestHex
            + "', 'hex');";
    return Integer.parseInt(queryAsAdmin(fixture, sql));
  }

  static ImmutableList<String> findSessionFactorsForRawToken(
      ServingStackFixture fixture, String rawSessionToken) {
    var digestHex = HexFormat.of().formatHex(TokenDigests.sha256(rawSessionToken));
    var sql =
        "SELECT coalesce(string_agg(factor, ',' ORDER BY factor), '') "
            + "FROM tayt_admin.user_session_factors "
            + "WHERE token_hash = decode('"
            + digestHex
            + "', 'hex') AND issued_at IS NOT NULL;";
    var raw = queryAsAdmin(fixture, sql);
    if (raw.isBlank()) {
      return ImmutableList.of();
    }
    return ImmutableList.copyOf(Splitter.on(',').omitEmptyStrings().trimResults().split(raw));
  }

  static int countTableRowsAsAdmin(ServingStackFixture fixture, String qualifiedTable) {
    checkArgument(
        ALLOWED_COUNT_TABLES.contains(qualifiedTable), "Disallowed table name: %s", qualifiedTable);
    return Integer.parseInt(queryAsAdmin(fixture, "SELECT count(*) FROM " + qualifiedTable + ";"));
  }

  static ImmutableList<AdminTableAccessResult> probeUserRoleOnAdminTables(
      ServingStackFixture fixture) {
    var results = ImmutableList.<AdminTableAccessResult>builder();
    for (var table : ADMIN_TABLES) {
      var outcome =
          ComposeDatabaseSupport.execPsql(
              fixture.databaseContainer(),
              ServingStackFixture.DATABASE_USER,
              ServingStackFixture.DATABASE_NAME,
              fixture.databaseCredentials().userPassword(),
              "SELECT count(*) FROM " + table + ";");
      results.add(new AdminTableAccessResult(table, outcome.exitCode(), outcome.stderr()));
    }
    return results.build();
  }

  static ImmutableList<AdminTableAccessResult> probeUserRoleWriteDenials(
      ServingStackFixture fixture, UUID currentUserId) {
    var userIdLiteral = currentUserId.toString();
    var writeStatements =
        ImmutableList.of(
            new WriteProbe(
                "UPDATE tayt_user.user_emails",
                "UPDATE tayt_user.user_emails SET email = 'spoofed@example.org' "
                    + "WHERE user_id = '"
                    + userIdLiteral
                    + "'::uuid;"),
            new WriteProbe(
                "INSERT tayt_user.user_emails",
                "INSERT INTO tayt_user.user_emails (id, user_id, email, created_at) "
                    + "VALUES ('01a2aa7f-5000-7000-8000-000000000099'::uuid, '"
                    + userIdLiteral
                    + "'::uuid, 'extra@example.org', now());"),
            new WriteProbe(
                "DELETE tayt_user.user_emails",
                "DELETE FROM tayt_user.user_emails WHERE user_id = '" + userIdLiteral + "'::uuid;"),
            new WriteProbe(
                "UPDATE tayt_user.users",
                "UPDATE tayt_user.users "
                    + "SET public_id = '550e8400-e29b-41d4-a716-446655440099'::uuid "
                    + "WHERE id = '"
                    + userIdLiteral
                    + "'::uuid;"),
            new WriteProbe(
                "DELETE tayt_user.user_email_verifications",
                "DELETE FROM tayt_user.user_email_verifications;"));
    var results = ImmutableList.<AdminTableAccessResult>builder();
    for (var probe : writeStatements) {
      var outcome = execAsUserWithRlsSubject(fixture, currentUserId, probe.sql());
      results.add(
          new AdminTableAccessResult(probe.operation(), outcome.exitCode(), outcome.stderr()));
    }
    return results.build();
  }

  static ImmutableSet<String> findOauthSubjectsForUser(
      ServingStackFixture fixture, UUID internalUserId) {
    var sql =
        "SELECT coalesce(string_agg(subject, ',' ORDER BY subject), '') "
            + "FROM tayt_admin.oauth_identities "
            + "WHERE user_id = '"
            + internalUserId
            + "'::uuid;";
    var raw = queryAsAdmin(fixture, sql);
    if (raw.isBlank()) {
      return ImmutableSet.of();
    }
    return ImmutableSet.copyOf(Splitter.on(',').omitEmptyStrings().trimResults().split(raw));
  }

  static UserlandRlsView queryUserlandRlsView(
      ServingStackFixture fixture, @Nullable UUID currentUserId) {
    var selectSql = buildUserlandRlsQuery();
    var raw =
        currentUserId == null
            ? queryAsUser(fixture, selectSql)
            : queryAsUserWithRlsSubject(fixture, currentUserId, selectSql);
    var fields = Splitter.on('|').splitToList(raw);
    checkState(
        fields.size() == RLS_VIEW_FIELD_COUNT,
        "Expected %s RLS fields but got '%s'",
        RLS_VIEW_FIELD_COUNT,
        raw);
    return new UserlandRlsView(
        Integer.parseInt(fields.get(0)),
        Integer.parseInt(fields.get(1)),
        Integer.parseInt(fields.get(2)),
        Integer.parseInt(fields.get(3)),
        Integer.parseInt(fields.get(4)),
        Integer.parseInt(fields.get(5)),
        Integer.parseInt(fields.get(6)),
        Integer.parseInt(fields.get(7)),
        parseVisibleUserIds(fields.get(8)),
        parseVisibleUserIds(fields.get(9)),
        parseVisibleUserIds(fields.get(10)),
        parseVisibleUserIds(fields.get(11)));
  }

  private static String buildUserlandRlsQuery() {
    return "SELECT "
        + "(SELECT count(*) FROM tayt_user.users)::text || '|' || "
        + "(SELECT count(*) FROM tayt_user.user_profiles)::text || '|' || "
        + "(SELECT count(*) FROM tayt_user.user_emails)::text || '|' || "
        + "(SELECT count(*) FROM tayt_user.user_email_verifications)::text || '|' || "
        + "(SELECT count(*) FROM tayt_user.user_primary_emails)::text || '|' || "
        + "(SELECT count(*) FROM tayt_admin.user_onboarding_completions)::text || '|' || "
        + "(SELECT count(*) FROM tayt_user.user_profile_pronouns)::text || '|' || "
        + "(SELECT count(*) FROM tayt_user.user_profile_backgrounds)::text || '|' || "
        + "coalesce((SELECT string_agg(id::text, ',' ORDER BY id) FROM tayt_user.users), '') "
        + "|| '|' || "
        + "coalesce((SELECT string_agg(user_id::text, ',' ORDER BY user_id) "
        + "FROM tayt_admin.user_onboarding_completions), '') || '|' || "
        + "coalesce((SELECT string_agg(user_id::text, ',' ORDER BY user_id) "
        + "FROM tayt_user.user_profile_pronouns), '') || '|' || "
        + "coalesce((SELECT string_agg(user_id::text, ',' ORDER BY user_id) "
        + "FROM tayt_user.user_profile_backgrounds), '');";
  }

  private static ImmutableSet<UUID> parseVisibleUserIds(String csv) {
    if (csv.isBlank()) {
      return ImmutableSet.of();
    }
    var builder = ImmutableSet.<UUID>builder();
    for (var token : Splitter.on(',').omitEmptyStrings().trimResults().split(csv)) {
      builder.add(UUID.fromString(token));
    }
    return builder.build();
  }

  static String queryAsAdmin(ServingStackFixture fixture, String sql) {
    return ComposeDatabaseSupport.queryDatabaseScalar(
        fixture.databaseContainer(),
        ServingStackFixture.DATABASE_ADMIN,
        ServingStackFixture.DATABASE_NAME,
        fixture.databaseCredentials().adminPassword(),
        sql);
  }

  static String queryAsUser(ServingStackFixture fixture, String sql) {
    return ComposeDatabaseSupport.queryDatabaseScalar(
        fixture.databaseContainer(),
        ServingStackFixture.DATABASE_USER,
        ServingStackFixture.DATABASE_NAME,
        fixture.databaseCredentials().userPassword(),
        sql);
  }

  static String queryAsUserWithRlsSubject(
      ServingStackFixture fixture, UUID currentUserId, String selectSql) {
    var script =
        "BEGIN;\n"
            + "\\o /dev/null\n"
            + "SELECT set_config('tayt.current_user_id', '"
            + currentUserId
            + "', true);\n"
            + "\\o\n"
            + selectSql
            + "\n"
            + "COMMIT;\n";
    var result = runUserPsqlScript(fixture, script);
    checkState(
        result.exitCode() == 0,
        "RLS transaction query failed (exit=%s, stdout='%s', stderr='%s')",
        result.exitCode(),
        result.stdout(),
        result.stderr());
    return result.stdout().trim();
  }

  static ComposeDatabaseSupport.CommandOutcome execAsUserUnset(
      ServingStackFixture fixture, String statementSql) {
    var script = "BEGIN;\n" + statementSql + "\nROLLBACK;\n";
    var result = runUserPsqlScript(fixture, script);
    return new ComposeDatabaseSupport.CommandOutcome(result.exitCode(), result.stderr());
  }

  static ComposeDatabaseSupport.CommandOutcome execAsUserWithRlsSubject(
      ServingStackFixture fixture, UUID currentUserId, String statementSql) {
    return execAsUserWithRawRlsSubject(fixture, currentUserId.toString(), statementSql);
  }

  static ComposeDatabaseSupport.CommandOutcome execAsUserWithRawRlsSubject(
      ServingStackFixture fixture, String rawCurrentUserId, String statementSql) {
    var escapedSubject = rawCurrentUserId.replace("'", "''");
    var script =
        "BEGIN;\n"
            + "SET LOCAL tayt.current_user_id = '"
            + escapedSubject
            + "';\n"
            + statementSql
            + "\n"
            + "ROLLBACK;\n";
    var result = runUserPsqlScript(fixture, script);
    return new ComposeDatabaseSupport.CommandOutcome(result.exitCode(), result.stderr());
  }

  private static PsqlScriptResult runUserPsqlScript(ServingStackFixture fixture, String script) {
    try {
      var result =
          fixture
              .databaseContainer()
              .execInContainer(
                  "env",
                  "PGPASSWORD=" + fixture.databaseCredentials().userPassword(),
                  "PGOPTIONS=" + ComposeDatabaseSupport.PSQL_TIMEOUT_OPTIONS,
                  "/bin/sh",
                  "-c",
                  "printf '%s' \"$1\" | psql -v ON_ERROR_STOP=1 -q -h 127.0.0.1 -U "
                      + ServingStackFixture.DATABASE_USER
                      + " -d "
                      + ServingStackFixture.DATABASE_NAME
                      + " -tA",
                  "sh",
                  script);
      return new PsqlScriptResult(result.getExitCode(), result.getStdout(), result.getStderr());
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("Interrupted running RLS psql transaction", ex);
    } catch (IOException ex) {
      throw new IllegalStateException("Failed running RLS psql transaction", ex);
    }
  }

  @Immutable
  private record WriteProbe(String operation, String sql) {}

  @Immutable
  private record PsqlScriptResult(int exitCode, String stdout, String stderr) {}

  @Immutable
  record PersistedUserSnapshot(
      UUID internalUserId,
      UUID publicUserId,
      String displayName,
      UUID emailId,
      String email,
      String verifiedAt,
      UUID primaryEmailId,
      String providerKey,
      String providerIssuerUri,
      boolean providerEnabled,
      String oauthSubject,
      int userSessionCount,
      int remainingAuthorizationRequestCount) {}

  @Immutable
  record AdminTableAccessResult(String tableName, int exitCode, String stderr) {}

  @Immutable
  record UserlandRlsView(
      int usersCount,
      int profilesCount,
      int emailsCount,
      int verificationsCount,
      int primaryEmailsCount,
      int onboardingCompletionsCount,
      int profilePronounsCount,
      int profileBackgroundsCount,
      ImmutableSet<UUID> visibleUserIds,
      ImmutableSet<UUID> visibleOnboardingUserIds,
      ImmutableSet<UUID> visiblePronounUserIds,
      ImmutableSet<UUID> visibleBackgroundUserIds) {}
}
