package org.larpconnect.tayt.integration.cucumber;

import com.google.common.collect.ImmutableList;
import com.google.errorprone.annotations.Immutable;

final class ComposeStudioInviteAclProbes {

  private static final String PROBE_INVITE_C_ID = "0195a000-0000-7000-8000-000000000503";
  private static final String PROBE_HASH_C_HEX = "cc".repeat(32);

  private ComposeStudioInviteAclProbes() {}

  static ImmutableList<SqlProbe> buildV6UserDmlProbes(
      ComposeStudioInviteDatabaseInspector.V6AclFixtureIds ids) {
    var inviteA = ids.firstInviteId().toString();
    var inviteB = ids.secondInviteId().toString();
    var adminId = ids.adminUserId().toString();
    var studioId = ids.studioId().toString();
    return ImmutableList.<SqlProbe>builder()
        .addAll(buildInvitesAndEmailDmlProbes(inviteA, inviteB, adminId))
        .addAll(buildLabelsAndRedemptionsDmlProbes(inviteA, inviteB, adminId, studioId))
        .addAll(buildRevocationsDmlProbes(inviteA, inviteB, adminId))
        .build();
  }

  private static ImmutableList<SqlProbe> buildInvitesAndEmailDmlProbes(
      String inviteA, String inviteB, String adminId) {
    return ImmutableList.of(
        new SqlProbe("SELECT studio_invites", "SELECT count(*) FROM tayt_admin.studio_invites;"),
        new SqlProbe(
            "INSERT studio_invites",
            "INSERT INTO tayt_admin.studio_invites "
                + "(id, token_sha256, created_by_user_id, created_at, expires_at) VALUES ('"
                + PROBE_INVITE_C_ID
                + "'::uuid, decode('"
                + PROBE_HASH_C_HEX
                + "', 'hex'), '"
                + adminId
                + "'::uuid, now(), now() + interval '1 day');"),
        new SqlProbe(
            "UPDATE studio_invites",
            "UPDATE tayt_admin.studio_invites SET expires_at = now() + interval '14 days' "
                + "WHERE id = '"
                + inviteA
                + "'::uuid;"),
        new SqlProbe(
            "DELETE studio_invites",
            "DELETE FROM tayt_admin.studio_invites WHERE id = '" + inviteB + "'::uuid;"),
        new SqlProbe(
            "SELECT studio_invite_email_restrictions",
            "SELECT count(*) FROM tayt_admin.studio_invite_email_restrictions;"),
        new SqlProbe(
            "INSERT studio_invite_email_restrictions",
            "INSERT INTO tayt_admin.studio_invite_email_restrictions (invite_id, email) "
                + "VALUES ('"
                + inviteB
                + "'::uuid, 'extra@example.org');"),
        new SqlProbe(
            "UPDATE studio_invite_email_restrictions",
            "UPDATE tayt_admin.studio_invite_email_restrictions "
                + "SET email = 'spoof@example.org' WHERE invite_id = '"
                + inviteA
                + "'::uuid;"),
        new SqlProbe(
            "DELETE studio_invite_email_restrictions",
            "DELETE FROM tayt_admin.studio_invite_email_restrictions WHERE invite_id = '"
                + inviteA
                + "'::uuid;"));
  }

  private static ImmutableList<SqlProbe> buildLabelsAndRedemptionsDmlProbes(
      String inviteA, String inviteB, String adminId, String studioId) {
    return ImmutableList.of(
        new SqlProbe(
            "SELECT studio_invite_labels", "SELECT count(*) FROM tayt_admin.studio_invite_labels;"),
        new SqlProbe(
            "INSERT studio_invite_labels",
            "INSERT INTO tayt_admin.studio_invite_labels (invite_id, label) VALUES ('"
                + inviteB
                + "'::uuid, 'Injected');"),
        new SqlProbe(
            "UPDATE studio_invite_labels",
            "UPDATE tayt_admin.studio_invite_labels SET label = 'Mutated' WHERE invite_id = '"
                + inviteA
                + "'::uuid;"),
        new SqlProbe(
            "DELETE studio_invite_labels",
            "DELETE FROM tayt_admin.studio_invite_labels WHERE invite_id = '"
                + inviteA
                + "'::uuid;"),
        new SqlProbe(
            "SELECT studio_invite_redemptions",
            "SELECT count(*) FROM tayt_admin.studio_invite_redemptions;"),
        new SqlProbe(
            "INSERT studio_invite_redemptions",
            "INSERT INTO tayt_admin.studio_invite_redemptions "
                + "(invite_id, studio_id, redeemed_by_user_id, redeemed_at) VALUES ('"
                + inviteB
                + "'::uuid, '"
                + studioId
                + "'::uuid, '"
                + adminId
                + "'::uuid, now());"),
        new SqlProbe(
            "UPDATE studio_invite_redemptions",
            "UPDATE tayt_admin.studio_invite_redemptions SET redeemed_at = now() "
                + "WHERE invite_id = '"
                + inviteA
                + "'::uuid;"),
        new SqlProbe(
            "DELETE studio_invite_redemptions",
            "DELETE FROM tayt_admin.studio_invite_redemptions WHERE invite_id = '"
                + inviteA
                + "'::uuid;"));
  }

  private static ImmutableList<SqlProbe> buildRevocationsDmlProbes(
      String inviteA, String inviteB, String adminId) {
    return ImmutableList.of(
        new SqlProbe(
            "SELECT studio_invite_revocations",
            "SELECT count(*) FROM tayt_admin.studio_invite_revocations;"),
        new SqlProbe(
            "INSERT studio_invite_revocations",
            "INSERT INTO tayt_admin.studio_invite_revocations "
                + "(invite_id, revoked_by_user_id, revoked_at) VALUES ('"
                + inviteA
                + "'::uuid, '"
                + adminId
                + "'::uuid, now());"),
        new SqlProbe(
            "UPDATE studio_invite_revocations",
            "UPDATE tayt_admin.studio_invite_revocations SET revoked_at = now() "
                + "WHERE invite_id = '"
                + inviteB
                + "'::uuid;"),
        new SqlProbe(
            "DELETE studio_invite_revocations",
            "DELETE FROM tayt_admin.studio_invite_revocations WHERE invite_id = '"
                + inviteB
                + "'::uuid;"));
  }

  @Immutable
  record SqlProbe(String label, String sql) {}
}
