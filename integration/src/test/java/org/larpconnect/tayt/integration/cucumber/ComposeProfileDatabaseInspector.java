package org.larpconnect.tayt.integration.cucumber;

import com.google.common.base.Splitter;
import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

final class ComposeProfileDatabaseInspector {

  static final ImmutableList<String> EXPECTED_PRONOUN_PRESET_LABELS =
      ImmutableList.of(
          "he/him", "she/her", "they/them", "she/they", "he/they", "xe/xem/xyr", "ask", "any");

  private static final int PROFILE_JOIN_FIELD_COUNT = 9;
  private static final char UNIT_SEPARATOR = 0x001F;

  private ComposeProfileDatabaseInspector() {}

  static ImmutableList<String> queryPronounPresetsAsUser(ServingStackFixture fixture) {
    var raw =
        ComposeAuthDatabaseInspector.queryAsUser(
            fixture,
            "SELECT coalesce(string_agg(label, chr(31) ORDER BY sort_order), '') "
                + "FROM tayt_admin.pronoun_presets;");
    if (raw.isBlank()) {
      return ImmutableList.of();
    }
    return ImmutableList.copyOf(Splitter.on(UNIT_SEPARATOR).omitEmptyStrings().split(raw));
  }

  static ImmutableList<ComposeAuthDatabaseInspector.AdminTableAccessResult>
      probeV3AdminWriteDenials(ServingStackFixture fixture, UUID currentUserId) {
    var userIdLiteral = currentUserId.toString();
    var writeProbes =
        ImmutableList.of(
            new WriteProbe(
                "INSERT tayt_admin.pronoun_presets",
                "INSERT INTO tayt_admin.pronoun_presets (id, label, sort_order, created_at) "
                    + "VALUES ('01a2afa5-ac00-7000-8000-000000000099'::uuid, 'custom/test', 99,"
                    + " now());"),
            new WriteProbe(
                "UPDATE tayt_admin.pronoun_presets",
                "UPDATE tayt_admin.pronoun_presets SET label = 'mutated' WHERE sort_order = 1;"),
            new WriteProbe(
                "DELETE tayt_admin.pronoun_presets",
                "DELETE FROM tayt_admin.pronoun_presets WHERE sort_order = 1;"),
            new WriteProbe(
                "INSERT tayt_admin.user_onboarding_completions",
                "INSERT INTO tayt_admin.user_onboarding_completions (user_id, completed_at) "
                    + "VALUES ('"
                    + userIdLiteral
                    + "'::uuid, now());"),
            new WriteProbe(
                "UPDATE tayt_admin.user_onboarding_completions",
                "UPDATE tayt_admin.user_onboarding_completions SET completed_at = now() "
                    + "WHERE user_id = '"
                    + userIdLiteral
                    + "'::uuid;"),
            new WriteProbe(
                "DELETE tayt_admin.user_onboarding_completions",
                "DELETE FROM tayt_admin.user_onboarding_completions WHERE user_id = '"
                    + userIdLiteral
                    + "'::uuid;"));
    var results = ImmutableList.<ComposeAuthDatabaseInspector.AdminTableAccessResult>builder();
    for (var probe : writeProbes) {
      var outcome =
          ComposeAuthDatabaseInspector.execAsUserWithRlsSubject(
              fixture, currentUserId, probe.sql());
      results.add(
          new ComposeAuthDatabaseInspector.AdminTableAccessResult(
              probe.operation(), outcome.exitCode(), outcome.stderr()));
    }
    return results.build();
  }

  static ImmutableList<ComposeAuthDatabaseInspector.AdminTableAccessResult>
      probeOwnProfileWritesAllowed(ServingStackFixture fixture, UUID currentUserId) {
    var userIdLiteral = currentUserId.toString();
    var writeProbes =
        ImmutableList.of(
            new WriteProbe(
                "UPDATE tayt_user.user_profile_pronouns",
                "UPDATE tayt_user.user_profile_pronouns SET pronouns = 'they/them', "
                    + "updated_at = now() WHERE user_id = '"
                    + userIdLiteral
                    + "'::uuid;"),
            new WriteProbe(
                "UPDATE tayt_user.user_profile_backgrounds",
                "UPDATE tayt_user.user_profile_backgrounds SET background = 'Updated bio', "
                    + "updated_at = now() WHERE user_id = '"
                    + userIdLiteral
                    + "'::uuid;"));
    var results = ImmutableList.<ComposeAuthDatabaseInspector.AdminTableAccessResult>builder();
    for (var probe : writeProbes) {
      var outcome =
          ComposeAuthDatabaseInspector.execAsUserWithRlsSubject(
              fixture, currentUserId, probe.sql());
      results.add(
          new ComposeAuthDatabaseInspector.AdminTableAccessResult(
              probe.operation(), outcome.exitCode(), outcome.stderr()));
    }
    return results.build();
  }

  static ComposeAuthDatabaseInspector.AdminTableAccessResult probeCrossUserProfileWriteDenied(
      ServingStackFixture fixture, UUID currentUserId, UUID otherUserId) {
    var sql =
        "INSERT INTO tayt_user.user_profile_pronouns (user_id, pronouns, updated_at) "
            + "VALUES ('"
            + otherUserId
            + "'::uuid, 'spoofed', now());";
    var outcome =
        ComposeAuthDatabaseInspector.execAsUserWithRlsSubject(fixture, currentUserId, sql);
    return new ComposeAuthDatabaseInspector.AdminTableAccessResult(
        "CROSS-USER INSERT tayt_user.user_profile_pronouns", outcome.exitCode(), outcome.stderr());
  }

  static PersistedProfileSnapshot inspectProfileByEmail(
      ServingStackFixture fixture, String normalizedEmail) {
    if (!ComposeAuthDatabaseInspector.SAFE_EMAIL_PATTERN.matcher(normalizedEmail).matches()) {
      throw new IllegalArgumentException("Unexpected normalized email: " + normalizedEmail);
    }
    var raw =
        ComposeAuthDatabaseInspector.queryAsAdmin(fixture, buildProfileQuery(normalizedEmail));
    return parseProfileSnapshot(raw, normalizedEmail);
  }

  private static String buildProfileQuery(String normalizedEmail) {
    return "SELECT "
        + "u.id::text || '|' || u.public_id::text || '|' "
        + "|| replace(encode(convert_to(p.display_name, 'UTF8'), 'base64'), E'\\n', '') || '|' "
        + "|| (SELECT count(*) FROM tayt_admin.user_onboarding_completions c "
        + "    WHERE c.user_id = u.id)::text || '|' "
        + "|| coalesce((SELECT c.completed_at::text FROM tayt_admin.user_onboarding_completions c "
        + "    WHERE c.user_id = u.id), '') || '|' "
        + "|| (SELECT count(*) FROM tayt_user.user_profile_pronouns pr "
        + "    WHERE pr.user_id = u.id)::text || '|' "
        + "|| coalesce((SELECT replace(encode(convert_to(pr.pronouns, 'UTF8'), 'base64'), "
        + "    E'\\n', '') FROM tayt_user.user_profile_pronouns pr "
        + "    WHERE pr.user_id = u.id), '') || '|' "
        + "|| (SELECT count(*) FROM tayt_user.user_profile_backgrounds bg "
        + "    WHERE bg.user_id = u.id)::text || '|' "
        + "|| coalesce((SELECT replace(encode(convert_to(bg.background, 'UTF8'), 'base64'), "
        + "    E'\\n', '') FROM tayt_user.user_profile_backgrounds bg "
        + "    WHERE bg.user_id = u.id), '') "
        + "FROM tayt_user.users u "
        + "JOIN tayt_user.user_profiles p ON p.user_id = u.id "
        + "JOIN tayt_user.user_emails e ON e.user_id = u.id "
        + "WHERE e.email = '"
        + normalizedEmail
        + "';";
  }

  private static PersistedProfileSnapshot parseProfileSnapshot(String raw, String normalizedEmail) {
    var fields = Splitter.on('|').splitToList(raw);
    if (fields.size() != PROFILE_JOIN_FIELD_COUNT) {
      throw new IllegalStateException(
          String.format(
              "Expected %d profile fields for %s but got '%s'",
              PROFILE_JOIN_FIELD_COUNT, normalizedEmail, raw));
    }
    return new PersistedProfileSnapshot(
        UUID.fromString(fields.get(0)),
        UUID.fromString(fields.get(1)),
        decodeBase64Utf8(fields.get(2)),
        Integer.parseInt(fields.get(3)),
        blankToNull(fields.get(4)),
        Integer.parseInt(fields.get(5)),
        decodeOptionalBase64Utf8(fields.get(6)),
        Integer.parseInt(fields.get(7)),
        decodeOptionalBase64Utf8(fields.get(8)));
  }

  private static String decodeBase64Utf8(String encoded) {
    return new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8);
  }

  private static @Nullable String decodeOptionalBase64Utf8(String encoded) {
    return encoded.isEmpty() ? null : decodeBase64Utf8(encoded);
  }

  private static @Nullable String blankToNull(String value) {
    return value.isBlank() ? null : value;
  }

  @Immutable
  private record WriteProbe(String operation, String sql) {}

  @Immutable
  record PersistedProfileSnapshot(
      UUID internalUserId,
      UUID publicUserId,
      String displayName,
      int onboardingCompletionRowCount,
      @Nullable String completedAt,
      int pronounsRowCount,
      @Nullable String pronouns,
      int backgroundRowCount,
      @Nullable String background) {}
}
